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
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Client for the Modly FastAPI backend — the exact same contract the desktop
 * Electron app uses (see upstream api/routers):
 *   GET  /health
 *   GET  /model/all                      -> [{id,name,...,downloaded,loaded,active}]
 *   GET  /model/params?model_id=...      -> dynamic param schema
 *   POST /model/switch?model_id=...
 *   POST /generate/from-image            (multipart) -> {job_id}
 *   GET  /generate/status/{job_id}       -> {status,progress,step,output_url,error}
 *   POST /generate/cancel/{job_id}
 *   GET  /workflow-runs?limit=...
 *
 * Requests intentionally send no Origin header: the upstream api_guard lets
 * non-browser callers (scripts, CLI, this app) through, while web pages are
 * restricted. The backend must be reachable on the LAN (run uvicorn with
 * --host 0.0.0.0 on the PC; the packaged desktop app binds 127.0.0.1).
 */
class ModlyApi(baseUrlRaw: String) {

    val baseUrl: String = baseUrlRaw.trim().trimEnd('/')

    private fun url(path: String): URL {
        val p = if (path.startsWith("/")) path else "/$path"
        return URL("$baseUrl$p")
    }

    private fun open(path: String, method: String, readTimeoutMs: Int = 30_000): HttpURLConnection {
        val conn = url(path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "Modly-Android/0.1")
        return conn
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
        if (conn.responseCode !in 200..299) {
            throw IOException("HTTP ${conn.responseCode}: ${text.take(500)}")
        }
        return text
    }

    private fun getJson(path: String): Any? {
        val conn = open(path, "GET")
        try {
            return MiniJson.parse(readBody(conn))
        } finally {
            conn.disconnect()
        }
    }

    /** True only when the server really answers as Modly (guards against wrong host/port). */
    fun health(): Boolean {
        val conn = open("/health", "GET", readTimeoutMs = 8_000)
        return try {
            val body = readBody(conn)
            val obj = MiniJson.parse(body).jsonObj()
            obj?.get("service").jsonString() == "modly" && obj?.get("status").jsonString() == "ok"
        } catch (e: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }

    data class BackendModel(
        val id: String,
        val name: String,
        val description: String,
        val version: String,
        val vramGb: Double?,
        val hfRepo: String,
        val downloaded: Boolean,
        val loaded: Boolean,
        val active: Boolean,
    )

    fun allModels(): List<BackendModel> {
        val arr = getJson("/model/all").jsonArr().orEmpty()
        return arr.mapNotNull { item ->
            val o = item.jsonObj() ?: return@mapNotNull null
            val id = o["id"].jsonString() ?: return@mapNotNull null
            BackendModel(
                id = id,
                name = o["name"].jsonString() ?: id,
                description = o["description"].jsonString().orEmpty(),
                version = o["version"].jsonString().orEmpty(),
                vramGb = o["vram_gb"].jsonDouble(),
                hfRepo = o["hf_repo"].jsonString().orEmpty(),
                downloaded = o["downloaded"].jsonBool(),
                loaded = o["loaded"].jsonBool(),
                active = o["active"].jsonBool(),
            )
        }
    }

    fun switchModel(modelId: String) {
        val encoded = URLEncoder.encode(modelId, "UTF-8")
        val conn = open("/model/switch?model_id=$encoded", "POST")
        try {
            readBody(conn)
        } finally {
            conn.disconnect()
        }
    }

    data class ParamSchema(
        val id: String,
        val label: String,
        val type: String,
        val defaultValue: Any?,
        val min: Double?,
        val max: Double?,
        val step: Double?,
        val options: List<Pair<Any, String>>,
        val tooltip: String,
    )

    fun params(modelId: String): List<ParamSchema> {
        val encoded = URLEncoder.encode(modelId, "UTF-8")
        val arr = getJson("/model/params?model_id=$encoded").jsonArr().orEmpty()
        return arr.mapNotNull { item ->
            val o = item.jsonObj() ?: return@mapNotNull null
            val id = o["id"].jsonString() ?: return@mapNotNull null
            val options = o["options"].jsonArr().orEmpty().mapNotNull { opt ->
                val oo = opt.jsonObj() ?: return@mapNotNull null
                val value = oo["value"] ?: return@mapNotNull null
                value to (oo["label"].jsonString() ?: value.toString())
            }
            ParamSchema(
                id = id,
                label = o["label"].jsonString() ?: id,
                type = o["type"].jsonString() ?: "string",
                defaultValue = o["default"],
                min = o["min"].jsonDouble(),
                max = o["max"].jsonDouble(),
                step = o["step"].jsonDouble(),
                options = options,
                tooltip = o["tooltip"].jsonString().orEmpty(),
            )
        }
    }

    data class JobStatus(
        val jobId: String,
        val status: String,
        val progress: Int,
        val step: String?,
        val outputUrl: String?,
        val error: String?,
    )

    fun jobStatus(jobId: String): JobStatus {
        val o = getJson("/generate/status/${URLEncoder.encode(jobId, "UTF-8")}").jsonObj()
            ?: throw IOException("Bad status response")
        return JobStatus(
            jobId = o["job_id"].jsonString() ?: jobId,
            status = o["status"].jsonString() ?: "unknown",
            progress = o["progress"].jsonInt() ?: 0,
            step = o["step"].jsonString(),
            outputUrl = o["output_url"].jsonString(),
            error = o["error"].jsonString(),
        )
    }

    fun cancelJob(jobId: String) {
        val conn = open("/generate/cancel/${URLEncoder.encode(jobId, "UTF-8")}", "POST")
        try {
            readBody(conn)
        } catch (e: Exception) {
            // Best effort: job may already have finished.
        } finally {
            conn.disconnect()
        }
    }

    /**
     * POST /generate/from-image (multipart/form-data), mirroring the desktop.
     * Returns the job id; poll [jobStatus] for completion.
     */
    fun generateFromImage(
        imageFile: File,
        modelId: String,
        collection: String,
        remesh: String,
        enableTexture: Boolean,
        textureResolution: Int,
        paramsJson: String,
        prompt: String?,
    ): String {
        val boundary = "----ModlyAndroid" + UUID.randomUUID().toString().replace("-", "")
        val conn = open("/generate/from-image", "POST", readTimeoutMs = 180_000)
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            val out = conn.outputStream
            fun field(name: String, value: String) {
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                out.write(value.toByteArray(Charsets.UTF_8))
                out.write("\r\n".toByteArray())
            }
            field("model_id", modelId)
            field("collection", collection.ifBlank { "Default" })
            field("remesh", remesh)
            field("enable_texture", enableTexture.toString())
            field("texture_resolution", textureResolution.toString())
            field("params", paramsJson)
            if (!prompt.isNullOrBlank()) field("prompt", prompt)

            val mime = when (imageFile.extension.lowercase()) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            out.write("--$boundary\r\n".toByteArray())
            out.write(
                ("Content-Disposition: form-data; name=\"image\"; filename=\"${imageFile.name}\"\r\n" +
                    "Content-Type: $mime\r\n\r\n").toByteArray(),
            )
            imageFile.inputStream().use { it.copyTo(out, 32 * 1024) }
            out.write("\r\n--$boundary--\r\n".toByteArray())
            out.flush()
            val body = readBody(conn)
            val obj = MiniJson.parse(body).jsonObj() ?: throw IOException("Bad generate response: $body")
            return obj["job_id"].jsonString() ?: throw IOException("No job_id in response: $body")
        } finally {
            conn.disconnect()
        }
    }

    /** Download a workspace file (output_url is usually "/workspace/...") into [dest]. */
    fun downloadFile(urlOrPath: String, dest: File, onProgress: ((Int) -> Unit)? = null): File {
        val full = when {
            urlOrPath.startsWith("http://") || urlOrPath.startsWith("https://") -> urlOrPath
            else -> baseUrl + if (urlOrPath.startsWith("/")) urlOrPath else "/$urlOrPath"
        }
        val conn = URL(full).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 600_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Modly-Android/0.1")
        try {
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
                throw IOException("Download failed HTTP ${conn.responseCode}: ${err.take(300)}")
            }
            val total = conn.contentLengthLong
            dest.parentFile?.mkdirs()
            conn.inputStream.use { input ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var readTotal = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        readTotal += n
                        if (total > 0 && onProgress != null) {
                            onProgress(((readTotal * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            return dest
        } finally {
            conn.disconnect()
        }
    }

    data class BackendRun(
        val id: String,
        val kind: String,
        val status: String,
        val modelId: String?,
        val workflowName: String?,
        val createdAt: Double?,
        val outputPath: String?,
    )

    /** Recent run history from the PC backend (GET /workflow-runs). Best-effort. */
    fun recentRuns(limit: Int = 6): List<BackendRun> {
        val arr = getJson("/workflow-runs?limit=$limit&offset=0").jsonObj()
            ?.get("runs").jsonArr().orEmpty()
        return arr.mapNotNull { item ->
            val o = item.jsonObj() ?: return@mapNotNull null
            val id = o["id"].jsonString() ?: return@mapNotNull null
            BackendRun(
                id = id,
                kind = o["kind"].jsonString().orEmpty(),
                status = o["status"].jsonString().orEmpty(),
                modelId = o["model_id"].jsonString(),
                workflowName = o["workflow_name"].jsonString(),
                createdAt = o["created_at"].jsonDouble() ?: o["createdAt"].jsonDouble(),
                outputPath = o["output_path"].jsonString(),
            )
        }
    }

    companion object {
        /** Build the params JSON sent as the multipart "params" field. */
        fun paramsToJson(values: Map<String, Any?>): String {
            val sb = StringBuilder("{")
            var first = true
            for ((k, v) in values) {
                if (!first) sb.append(',')
                first = false
                sb.append('"').append(escapeJson(k)).append("\":")
                when (v) {
                    null -> sb.append("null")
                    is Boolean -> sb.append(v.toString())
                    is Int -> sb.append(v.toString())
                    is Long -> sb.append(v.toString())
                    is Double -> sb.append(if (v.isFinite()) v.toString() else "null")
                    is Float -> sb.append(if (v.isFinite()) v.toString() else "null")
                    is String -> sb.append('"').append(escapeJson(v)).append('"')
                    else -> sb.append('"').append(escapeJson(v.toString())).append('"')
                }
            }
            sb.append('}')
            return sb.toString()
        }

        fun escapeJson(s: String): String = s
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }
}
