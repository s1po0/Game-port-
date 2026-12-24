package com.s1po0.modly.net

import com.s1po0.modly.mesh.MiniJson
import com.s1po0.modly.mesh.jsonArr
import com.s1po0.modly.mesh.jsonBool
import com.s1po0.modly.mesh.jsonDouble
import com.s1po0.modly.mesh.jsonInt
import com.s1po0.modly.mesh.jsonObj
import com.s1po0.modly.mesh.jsonString
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Cloud generation via a Hugging Face Space running the official Hunyuan3D
 * Gradio app (default: Tencent Hunyuan3D‑2.1 Space). This is the same
 * protocol any browser client uses:
 *   GET  /config                → find fn_index by api_name
 *   POST /upload                → returns the uploaded file path
 *   POST /queue/join            → {event_id}
 *   GET  /queue/data (SSE)      → estimation / process_starts / log /
 *                                 process_completed (output.data) / unexpected_error
 *   GET  /file=<path> | url     → the resulting .glb
 *
 * GPU time is charged by Hugging Face ZeroGPU to the calling account.
 * A free Hugging Face account + token gives a small daily quota; anonymous
 * calls are heavily limited (geometry-only attempts may still work).
 * Auth is sent as both Authorization and X-HF-Authorization headers.
 */
class HfSpaceApi(
    spaceUrlRaw: String,
    private val token: String?,
    private val model: CloudModel = CloudModel.HUNYUAN21,
) {
    enum class CloudModel { HUNYUAN21, TRELLIS2, TRELLIS1, SF3D, TRIPOSG }
    val root: String = spaceUrlRaw.trim().trimEnd('/')

    class CancelledByUser : IOException("Cancelled by user")

    class CloudException(message: String, val kind: Kind) : IOException(message) {
        enum class Kind { QUOTA, AUTH, SERVER, NETWORK, INPUT }
    }

    data class CloudSettings(
        val textured: Boolean = true,
        val steps: Int = 30,
        val guidanceScale: Double = 5.0,
        val seed: Double = 1234.0,
        val octreeResolution: Int = 256,
        val removeBackground: Boolean = true,
        val numChunks: Int = 8000,
        val randomizeSeed: Boolean = true,
    )

    private fun authHeaders(conn: HttpURLConnection) {
        val tok = token?.trim().orEmpty()
        if (tok.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $tok")
            conn.setRequestProperty("X-HF-Authorization", "Bearer $tok")
        }
        conn.setRequestProperty("User-Agent", "Modly-Android/0.1.2")
    }

    private fun open(path: String, method: String, readTimeoutMs: Int = 60_000): HttpURLConnection {
        val conn = URL(root + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20_000
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = true
        authHeaders(conn)
        return conn
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
        if (conn.responseCode !in 200..299) {
            throw CloudException("HTTP ${conn.responseCode}: ${text.take(400)}", classifyKind("HTTP ${conn.responseCode}"))
        }
        return text
    }

    private fun classifyKind(text: String): CloudException.Kind {
        val t = text.lowercase()
        return when {
            t.contains("quota") || t.contains("gpu duration") || t.contains("maximum allowed") ||
                t.contains("exceeded") || t.contains("zerogpu") -> CloudException.Kind.QUOTA
            t.contains("401") || t.contains("403") || t.contains("unauthorized") ||
                t.contains("invalid token") || t.contains("token") && t.contains("invalid") -> CloudException.Kind.AUTH
            else -> CloudException.Kind.SERVER
        }
    }

    private fun classify(text: String): CloudException =
        CloudException(text.ifBlank { "The GPU server returned an error without a message." }, classifyKind(text))

    /** Reachability + endpoint discovery. Returns the api_names the Space exposes. */
    fun probe(): List<String> {
        val (deps, _) = loadConfig()
        return deps.mapNotNull { it["api_name"].jsonString() }
    }

    private fun loadConfig(): Pair<List<Map<String, Any?>>, Map<Int, String>> {
        val conn = open("/config", "GET", readTimeoutMs = 30_000)
        try {
            val rootObj = MiniJson.parse(readBody(conn)).jsonObj()
                ?: throw CloudException("Space /config did not return JSON", CloudException.Kind.SERVER)
            val deps = rootObj["dependencies"].jsonArr().orEmpty().mapNotNull { it.jsonObj() }
            val types = HashMap<Int, String>()
            rootObj["components"].jsonArr().orEmpty().forEach { comp ->
                val o = comp.jsonObj() ?: return@forEach
                val id = o["id"].jsonInt() ?: return@forEach
                types[id] = o["type"].jsonString() ?: ""
            }
            if (deps.isEmpty()) throw CloudException("Space /config has no dependencies", CloudException.Kind.SERVER)
            return deps to types
        } catch (e: CloudException) {
            throw e
        } catch (e: Exception) {
            throw CloudException("Could not reach the Hugging Face Space: ${e.message}", CloudException.Kind.NETWORK)
        } finally {
            conn.disconnect()
        }
    }

    private fun upload(image: File): String {
        val boundary = "----ModlyAndroid" + UUID.randomUUID().toString().replace("-", "")
        val conn = open("/upload", "POST", readTimeoutMs = 120_000)
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            val out = conn.outputStream
            val ext = when (image.extension.lowercase()) { "png" -> "png"; "webp" -> "webp"; else -> "jpg" }
            val mime = when (ext) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
            out.write("--$boundary\r\n".toByteArray())
            out.write("Content-Disposition: form-data; name=\"files\"; filename=\"input.$ext\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
            image.inputStream().use { it.copyTo(out, 32 * 1024) }
            out.write("\r\n--$boundary--\r\n".toByteArray())
            out.flush()
            val body = readBody(conn)
            val arr = MiniJson.parse(body).jsonArr()
            val path = arr?.firstOrNull().jsonString()
                ?: throw CloudException("Upload failed: $body", CloudException.Kind.SERVER)
            return path
        } catch (e: CloudException) {
            throw e
        } catch (e: Exception) {
            throw CloudException("Image upload failed: ${e.message}", CloudException.Kind.NETWORK)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Generate and download the mesh.
     * [isCancelled] is polled during the queue wait; [onProgress] receives
     * (human text, 0..95 percent-ish). Returns the textured (or only) GLB file.
     * When textured, the untextured white mesh is also saved next to it.
     */
    fun generate(
        image: File,
        settings: CloudSettings,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
        destGlb: File,
        destWhiteGlb: File?,
    ): File {
        onProgress("Contacting Hugging Face GPU Space…", 3)
        val (deps, compTypes) = loadConfig()
        if (model == CloudModel.TRELLIS2) {
            val fnIndex = findTrellisFn(deps, compTypes)
            return generateWithFn(image, settings.copy(textured = false), fnIndex, deps[fnIndex], compTypes, isCancelled, onProgress, destGlb, destWhiteGlb)
        }
        if (model == CloudModel.TRELLIS1) {
            return generateTrellis1(image, settings, deps, compTypes, isCancelled, onProgress, destGlb)
        }
        if (model == CloudModel.SF3D) {
            return generateSf3d(image, settings, deps, compTypes, isCancelled, onProgress, destGlb)
        }
        if (model == CloudModel.TRIPOSG) {
            return generateTripoSg(image, deps, compTypes, isCancelled, onProgress, destGlb)
        }
        val apiName = if (settings.textured) "generation_all" else "shape_generation"
        val fnIndex = deps.indexOfFirst { it["api_name"].jsonString() == apiName }
        if (fnIndex < 0) {
            // Fall back to shape-only if this Space has no textured endpoint.
            val shapeIdx = deps.indexOfFirst { it["api_name"].jsonString() == "shape_generation" }
            if (shapeIdx < 0) throw CloudException("This Space has no \"$apiName\" endpoint. Its API may have changed.", CloudException.Kind.SERVER)
            return generateWithFn(image, settings.copy(textured = false), shapeIdx, deps[shapeIdx], compTypes, isCancelled, onProgress, destGlb, destWhiteGlb)
        }
        return generateWithFn(image, settings, fnIndex, deps[fnIndex], compTypes, isCancelled, onProgress, destGlb, destWhiteGlb)
    }

    /**
     * The official TRELLIS.2 Space (microsoft/TRELLIS.2) exposes its generate
     * event without an api_name, so find it by shape: the dependency with the
     * most inputs whose first input is an image component.
     */
    private fun findTrellisFn(deps: List<Map<String, Any?>>, compTypes: Map<Int, String>): Int {
        fun inputIds(dep: Map<String, Any?>): List<Int> =
            dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        val best = deps.indices.maxByOrNull { i ->
            val ids = inputIds(deps[i])
            val firstIsImage = ids.firstOrNull()?.let { compTypes[it] == "image" } == true
            ids.size + if (firstIsImage) 1000 else 0
        } ?: -1
        if (best < 0 || inputIds(deps[best]).size < 10) {
            throw CloudException("This Space has no TRELLIS.2 generation endpoint. Its API may have changed.", CloudException.Kind.SERVER)
        }
        return best
    }

    /** Named queue inputs for TRELLIS.2's generate_glb, in UI order with the Space's own advanced defaults. One step: textured PBR GLB out. */
    private fun trellisNamedInputs(fileJson: String, settings: CloudSettings): List<String> = listOf(
        fileJson,
        trimNumber(settings.seed),
        if (settings.steps >= 50) "\"1536\"" else "\"1024\"",
        "7.5", "0.7", "12", "5.0",
        "7.5", "0.5", "12", "3.0",
        "1.0", "0.0", "12", "3.0",
        "500000",
        "4096",
    )

    private fun fileJsonFor(uploadedPath: String): String = buildString {
        append("{\"path\":\"").append(ModlyApi.escapeJson(uploadedPath)).append("\"")
        append(",\"meta\":{\"_type\":\"gradio.FileData\"}")
        append(",\"orig_name\":\"input.jpg\"}")
    }

    private fun triggerIdOf(dep: Map<String, Any?>): Any? =
        dep["targets"].jsonArr()?.firstOrNull()?.jsonArr()?.firstOrNull()

    /** Join the queue for one event and stream until its result. Reuses the session. */
    private fun queueAndWait(
        fnIndex: Int,
        dep: Map<String, Any?>,
        dataJson: String,
        session: String,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
    ): List<Any?> {
        val joinBody = buildString {
            append("{\"data\":").append(dataJson)
            append(",\"fn_index\":").append(fnIndex)
            append(",\"trigger_id\":").append(triggerIdOf(dep)?.let { trimNumber((it as? Number)?.toDouble() ?: 0.0) } ?: "null")
            append(",\"session_hash\":\"").append(session).append("\"")
            append(",\"event_data\":null}")
        }
        onProgress("Joining the GPU queue…", 12)
        val eventId = joinQueue(joinBody)
        onProgress("Queued — waiting for a GPU slot…", 15)
        return streamQueue(session, eventId, isCancelled) { text, pct -> onProgress(text, pct) }
    }

    /**
     * SF3D's official Space has no ZeroGPU gate (it runs on its own hardware),
     * so anonymous calls work. Its Run button is a two-step flow: first
     * "Remove Background" stores the processed image in session state, then
     * "Run" generates the textured GLB from that state.
     */
    private fun findSf3dFn(deps: List<Map<String, Any?>>, compTypes: Map<Int, String>): Int {
        fun inputIds(dep: Map<String, Any?>): List<Int> =
            dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        val best = deps.indices.maxByOrNull { i ->
            val ids = inputIds(deps[i])
            var score = ids.size
            if (ids.getOrNull(0)?.let { compTypes[it] == "button" } == true) score += 1000
            if (ids.getOrNull(1)?.let { compTypes[it] == "image" } == true) score += 1000
            score
        } ?: -1
        if (best < 0 || inputIds(deps[best]).size < 6) {
            throw CloudException("This Space has no SF3D generation endpoint. Its API may have changed.", CloudException.Kind.SERVER)
        }
        return best
    }

    private fun generateSf3d(
        image: File,
        settings: CloudSettings,
        deps: List<Map<String, Any?>>,
        compTypes: Map<Int, String>,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
        destGlb: File,
    ): File {
        val fnIndex = findSf3dFn(deps, compTypes)
        val dep = deps[fnIndex]
        val inputIds = dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        onProgress("Uploading photo…", 8)
        val uploadedPath = upload(image)
        val fileJson = fileJsonFor(uploadedPath)
        val session = UUID.randomUUID().toString().replace("-", "").substring(0, 11)
        // Step 1: remove background (stores the processed image in session state).
        onProgress("SF3D: removing background…", 15)
        val textureSize = if (settings.steps >= 50) "2048" else "1024"
        val step1 = buildJoinData(
            listOf("\"Remove Background\"", fileJson, "0.85", "\"None\"", "-1", textureSize),
            inputIds, compTypes,
        )
        queueAndWait(fnIndex, dep, step1, session, isCancelled, onProgress)
        // Step 2: generate the textured mesh from the session state image.
        onProgress("SF3D: generating your colored 3D model…", 30)
        val step2 = buildJoinData(
            listOf("\"Run\"", fileJson, "0.85", "\"None\"", "-1", textureSize),
            inputIds, compTypes,
        )
        val output = queueAndWait(fnIndex, dep, step2, session, isCancelled, onProgress)
        val ref = pickFile(output.getOrNull(4))
            ?: output.firstNotNullOfOrNull { pickFile(it) }
            ?: throw CloudException("SF3D finished but returned no mesh.", CloudException.Kind.SERVER)
        onProgress("Downloading the 3D model…", 90)
        downloadFile(ref, destGlb)
        return destGlb
    }

    /**
     * TripoSG's official Space runs its full shape+texture pipeline through
     * the Examples event (run_full): one image input, three outputs
     * (segmentation preview, shape GLB, textured GLB).
     */
    private fun findTripoSgFn(deps: List<Map<String, Any?>>, compTypes: Map<Int, String>): Int {
        fun inputIds(dep: Map<String, Any?>): List<Int> =
            dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        fun outputCount(dep: Map<String, Any?>): Int =
            dep["outputs"].jsonArr()?.size ?: 0
        val best = deps.indices.firstOrNull { i ->
            val ids = inputIds(deps[i])
            outputCount(deps[i]) >= 3 && ids.firstOrNull()?.let { compTypes[it] == "image" } == true
        } ?: -1
        if (best < 0) {
            throw CloudException("This Space has no TripoSG generation endpoint. Its API may have changed.", CloudException.Kind.SERVER)
        }
        return best
    }

    private fun generateTripoSg(
        image: File,
        deps: List<Map<String, Any?>>,
        compTypes: Map<Int, String>,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
        destGlb: File,
    ): File {
        val fnIndex = findTripoSgFn(deps, compTypes)
        val dep = deps[fnIndex]
        val inputIds = dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        onProgress("Uploading photo…", 8)
        val uploadedPath = upload(image)
        val fileJson = fileJsonFor(uploadedPath)
        val session = UUID.randomUUID().toString().replace("-", "").substring(0, 11)
        onProgress("TripoSG: generating detailed shape + texture (can take a few minutes)…", 15)
        val dataJson = buildJoinData(listOf(fileJson), inputIds, compTypes)
        val output = queueAndWait(fnIndex, dep, dataJson, session, isCancelled, onProgress)
        // Outputs: [segmentation preview, shape GLB, textured GLB]
        val ref = pickFile(output.getOrNull(2))
            ?: pickFile(output.getOrNull(1))
            ?: output.lastOrNull()?.let { pickFile(it) }
            ?: throw CloudException("TripoSG finished but returned no mesh.", CloudException.Kind.SERVER)
        onProgress("Downloading the 3D model…", 90)
        downloadFile(ref, destGlb)
        return destGlb
    }

    /**
     * Community TRELLIS Space (trellis-community/TRELLIS, TRELLIS.1 weights).
     * Its generate event reserves 120s of ZeroGPU, which fits the anonymous
     * free allowance (about one model/day), so it works with no token at
     * all. Two steps in one session: preprocess (background removal, like
     * the UI upload handler), then generate_and_extract_glb.
     * Outputs: [state, video, GLB model, GLB download].
     */
    private fun findTrellis1Fn(deps: List<Map<String, Any?>>, compTypes: Map<Int, String>): Int {
        fun inputIds(dep: Map<String, Any?>): List<Int> =
            dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        fun outputCount(dep: Map<String, Any?>): Int = dep["outputs"].jsonArr()?.size ?: 0
        val best = deps.indices.firstOrNull { i ->
            val ids = inputIds(deps[i])
            outputCount(deps[i]) == 4 && ids.size >= 10 &&
                ids.firstOrNull()?.let { compTypes[it] == "image" } == true
        } ?: -1
        if (best < 0) {
            throw CloudException("This Space has no TRELLIS generation endpoint. Its API may have changed.", CloudException.Kind.SERVER)
        }
        return best
    }

    private fun generateTrellis1(
        image: File,
        settings: CloudSettings,
        deps: List<Map<String, Any?>>,
        compTypes: Map<Int, String>,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
        destGlb: File,
    ): File {
        val fnIndex = findTrellis1Fn(deps, compTypes)
        val dep = deps[fnIndex]
        val inputIds = dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        onProgress("Uploading photo...", 8)
        val uploadedPath = upload(image)
        var imageJson = fileJsonFor(uploadedPath)
        val session = UUID.randomUUID().toString().replace("-", "").substring(0, 11)
        // Step 1 (best effort): the Space's own preprocess event (rembg),
        // exactly what its upload handler runs in the web UI.
        try {
            val preIndex = deps.indices.firstOrNull { i ->
                val ids = deps[i]["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
                val outs = deps[i]["outputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
                ids.size == 1 && outs.size == 1 &&
                    compTypes[ids[0]] == "image" && compTypes[outs[0]] == "image"
            } ?: -1
            if (preIndex >= 0) {
                onProgress("TRELLIS: preparing photo (background removal)...", 14)
                val preIds = deps[preIndex]["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
                val preOut = queueAndWait(preIndex, deps[preIndex], buildJoinData(listOf(imageJson), preIds, compTypes), session, isCancelled, onProgress)
                val processed = pickFile(preOut.getOrNull(0))
                if (processed != null) imageJson = fileJsonFor(processed.path)
            }
        } catch (e: CancelledByUser) {
            throw e
        } catch (_: Exception) {
            // Preprocess is best-effort: fall through with the raw photo.
        }
        // Step 2: generate. Named tokens (the is_multiimage State input is
        // auto-filled with null by buildJoinData).
        onProgress("TRELLIS: generating detailed textured model (can take 1-2 minutes)...", 25)
        val trellisSteps = if (settings.steps >= 50) "20" else "12"
        val trellisTexture = if (settings.steps >= 50) "2048" else "1024"
        val named = listOf(
            imageJson,
            "[]",
            trimNumber(settings.seed),
            "7.5", trellisSteps,
            "3.0", trellisSteps,
            "\"stochastic\"",
            "0.95",
            trellisTexture,
        )
        val dataJson = buildJoinData(named, inputIds, compTypes)
        val output = queueAndWait(fnIndex, dep, dataJson, session, isCancelled, onProgress)
        val ref = pickFile(output.getOrNull(2))
            ?: pickFile(output.getOrNull(3))
            ?: output.firstNotNullOfOrNull { pickFile(it) }
            ?: throw CloudException("TRELLIS finished but returned no mesh.", CloudException.Kind.SERVER)
        onProgress("Downloading the 3D model...", 90)
        downloadFile(ref, destGlb)
        return destGlb
    }

    private fun generateWithFn(
        image: File,
        settings: CloudSettings,
        fnIndex: Int,
        dep: Map<String, Any?>,
        compTypes: Map<Int, String>,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
        destGlb: File,
        destWhiteGlb: File?,
    ): File {
        if (isCancelled()) throw CancelledByUser()
        onProgress("Uploading photo to the GPU…", 8)
        val uploadedPath = upload(image)
        val fileJson = fileJsonFor(uploadedPath)
        // Named inputs in the order the official app declares them.
        val named = if (model == CloudModel.TRELLIS2) trellisNamedInputs(fileJson, settings) else listOf(
            fileJson, "null", "null", "null", "null",
            settings.steps.toString(),
            trimNumber(settings.guidanceScale),
            trimNumber(settings.seed),
            settings.octreeResolution.toString(),
            settings.removeBackground.toString(),
            settings.numChunks.toString(),
            settings.randomizeSeed.toString(),
        )
        val inputIds = dep["inputs"].jsonArr().orEmpty().mapNotNull { it.jsonInt() }
        val dataJson = buildJoinData(named, inputIds, compTypes)
        val session = UUID.randomUUID().toString().replace("-", "").substring(0, 11)
        val output = queueAndWait(fnIndex, dep, dataJson, session, isCancelled, onProgress)
        val data = output
        val textured = settings.textured
        val whiteRef = pickFile(data.getOrNull(0)) ?: throw CloudException("The Space finished but returned no mesh.", CloudException.Kind.SERVER)
        val texRef = if (textured) pickFile(data.getOrNull(1)) else null
        if (textured && texRef == null) throw CloudException("Shape finished, but texture generation returned no file.", CloudException.Kind.SERVER)

        onProgress("Downloading the 3D model…", 90)
        val whiteFile = destWhiteGlb ?: File(destGlb.parentFile, destGlb.nameWithoutExtension + "_white.glb")
        downloadFile(whiteRef, whiteFile)
        if (texRef != null) {
            downloadFile(texRef, destGlb)
            return destGlb
        }
        if (whiteFile.absolutePath != destGlb.absolutePath) whiteFile.copyTo(destGlb, overwrite = true)
        return destGlb
    }

    private fun joinQueue(body: String): String {
        val conn = open("/queue/join", "POST", readTimeoutMs = 60_000)
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val text = readBody(conn)
            val obj = MiniJson.parse(text).jsonObj()
            return obj?.get("event_id").jsonString()
                ?: throw CloudException("Queue join failed: $text", CloudException.Kind.SERVER)
        } catch (e: CloudException) {
            throw e
        } catch (e: CancelledByUser) {
            throw e
        } catch (e: Exception) {
            throw CloudException("Could not join the GPU queue: ${e.message}", CloudException.Kind.NETWORK)
        } finally {
            conn.disconnect()
        }
    }

    private fun resetEvent(eventId: String) {
        try {
            val conn = open("/reset", "POST", readTimeoutMs = 10_000)
            try {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write("{\"event_id\":\"$eventId\"}".toByteArray()) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
        }
    }

    private fun streamQueue(
        session: String,
        eventId: String,
        isCancelled: () -> Boolean,
        onProgress: (String, Int) -> Unit,
    ): List<Any?> {
        val conn = open("/queue/data?session_hash=${URLEncoder.encode(session, "UTF-8")}", "GET", readTimeoutMs = 30_000)
        try {
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
                throw CloudException("Lost the GPU queue stream (HTTP ${conn.responseCode}). $err", CloudException.Kind.NETWORK)
            }
            val reader = conn.inputStream.bufferedReader(Charsets.UTF_8)
            val sb = StringBuilder()
            while (true) {
                if (isCancelled()) {
                    resetEvent(eventId)
                    throw CancelledByUser()
                }
                val line: String = try {
                    reader.readLine() ?: break
                } catch (e: SocketTimeoutException) {
                    if (isCancelled()) {
                        resetEvent(eventId)
                        throw CancelledByUser()
                    }
                    continue
                }
                if (line.isBlank()) continue
                if (!line.startsWith("data:")) continue
                val payload = line.substring(5).trim()
                if (payload.isBlank()) continue
                val msg = try {
                    MiniJson.parse(payload).jsonObj()
                } catch (_: Exception) {
                    null
                } ?: continue
                val msgEvent = msg["event_id"].jsonString()
                if (msgEvent != null && msgEvent != eventId) continue
                when (msg["msg"].jsonString()) {
                    "estimation" -> {
                        val rank = msg["rank"].jsonInt()
                        val size = msg["queue_size"].jsonInt()
                        val eta = msg["rank_eta"].jsonDouble()
                        val text = buildString {
                            append("In GPU queue")
                            if (rank != null) append(" — position ${rank + 1}")
                            if (size != null) append(" of $size")
                            if (eta != null && eta > 0) append(String.format(" · ~%.0fs", eta))
                            append("…")
                        }
                        onProgress(text, 20)
                    }
                    "process_starts" -> onProgress("Generating your 3D model on the GPU… (can take 1–3 min)", 40)
                    "log" -> {
                        val log = msg["log"].jsonString()
                        if (!log.isNullOrBlank()) onProgress(log.take(140), 55)
                    }
                    "unexpected_error" -> throw classify(msg["message"].jsonString() ?: "GPU server error")
                    "process_completed" -> {
                        val output = msg["output"].jsonObj()
                        val success = msg["success"].jsonBool(true)
                        val outError = output?.get("error").jsonString() ?: output?.get("title").jsonString()
                        if (!success || outError != null) {
                            throw classify(outError ?: "Generation failed on the server")
                        }
                        return output?.get("data").jsonArr()
                            ?: throw CloudException("Server finished without data", CloudException.Kind.SERVER)
                    }
                    else -> {
                        // heartbeat / progress / others: keep waiting
                    }
                }
            }
            throw CloudException("The GPU queue stream closed before the job finished.", CloudException.Kind.NETWORK)
        } catch (e: CloudException) {
            throw e
        } catch (e: CancelledByUser) {
            throw e
        } catch (e: Exception) {
            if (isCancelled()) {
                resetEvent(eventId)
                throw CancelledByUser()
            }
            throw CloudException("GPU queue connection lost: ${e.message}", CloudException.Kind.NETWORK)
        } finally {
            conn.disconnect()
        }
    }

    private data class FileRef(val path: String, val url: String?)

    private fun pickFile(value: Any?): FileRef? {
        if (value is String && value.isNotBlank()) return FileRef(value, null)
        val obj = value.jsonObj() ?: return null
        val inner = obj["value"].jsonObj() ?: obj
        val path = inner["path"].jsonString() ?: return null
        return FileRef(path, inner["url"].jsonString())
    }

    private fun downloadFile(ref: FileRef, dest: File) {
        val url = ref.url ?: (root + "/file=" + ref.path)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 600_000
        conn.instanceFollowRedirects = true
        authHeaders(conn)
        try {
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
                throw CloudException("Model download failed (HTTP ${conn.responseCode}). $err", CloudException.Kind.NETWORK)
            }
            dest.parentFile?.mkdirs()
            conn.inputStream.use { input ->
                dest.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            if (!dest.exists() || dest.length() == 0L) {
                throw CloudException("Downloaded model is empty", CloudException.Kind.NETWORK)
            }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val DEFAULT_SPACE_URL = "https://tencent-hunyuan3d-2-1.hf.space"

        fun trimNumber(v: Double): String =
            if (v == v.toLong().toDouble() && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()

        /**
         * Build the Gradio queue `data` JSON array: state-typed inputs are
         * filled with null, the rest consume [namedJsonTokens] in order.
         * Pure function — unit tested.
         */
        fun buildJoinData(
            namedJsonTokens: List<String>,
            inputComponentIds: List<Int>,
            componentTypes: Map<Int, String>,
        ): String {
            val out = ArrayList<String>(inputComponentIds.size)
            var k = 0
            for (id in inputComponentIds) {
                if (componentTypes[id] == "state") {
                    out.add("null")
                } else {
                    if (k >= namedJsonTokens.size) {
                        throw CloudException("The Space API shape does not match this app version.", CloudException.Kind.SERVER)
                    }
                    out.add(namedJsonTokens[k++])
                }
            }
            if (k != namedJsonTokens.size) {
                throw CloudException("The Space API shape does not match this app version.", CloudException.Kind.SERVER)
            }
            return out.joinToString(prefix = "[", postfix = "]", separator = ",")
        }
    }
}
