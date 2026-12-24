package com.s1po0.modly.mesh

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Load / save / edit triangle meshes: GLB, glTF, OBJ, STL, PLY.
 * Pure Kotlin/JVM (no Android types) so it is unit-testable.
 *
 * GLB base-colour textures are carried through (uvs + image bytes) and rendered by the viewer.
 */
object MeshIO {

    val supportedExtensions = setOf("glb", "gltf", "obj", "stl", "ply")

    fun extensionOf(file: File): String = file.extension.lowercase()

    fun load(file: File): MeshData {
        require(file.exists()) { "File not found: ${file.name}" }
        return when (extensionOf(file)) {
            "obj" -> loadObj(file.readText())
            "stl" -> loadStl(file.readBytes())
            "ply" -> loadPly(file.readBytes())
            "glb" -> loadGlb(file.readBytes())
            "gltf" -> loadGltfFile(file)
            else -> throw IOException("Unsupported mesh format '.${extensionOf(file)}' (use glb, gltf, obj, stl or ply)")
        }
    }

    // ---------------------------------------------------------------- OBJ

    fun loadObj(text: String): MeshData {
        val pos = ArrayList<Float>()
        val idx = ArrayList<Int>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("v ") -> {
                    val p = line.split(Regex("\\s+"))
                    if (p.size >= 4) {
                        pos.add(p[1].toFloat()); pos.add(p[2].toFloat()); pos.add(p[3].toFloat())
                    }
                }
                line.startsWith("f ") -> {
                    val verts = line.substring(2).trim().split(Regex("\\s+"))
                        .filter { it.isNotEmpty() }
                        .map { tok ->
                            val head = tok.substringBefore('/')
                            var v = head.toInt()
                            if (v < 0) v = pos.size / 3 + v + 1
                            v - 1
                        }
                        .filter { it >= 0 }
                    // Fan-triangulate polygons.
                    var i = 1
                    while (i + 1 < verts.size) {
                        idx.add(verts[0]); idx.add(verts[i]); idx.add(verts[i + 1])
                        i++
                    }
                }
            }
        }
        if (pos.isEmpty()) throw IOException("OBJ file contains no vertices")
        return MeshData(pos.toFloatArray(), idx.toIntArray())
    }

    fun writeObj(mesh: MeshData): ByteArray {
        val sb = StringBuilder()
        sb.append("# Written by Modly Android\n")
        var i = 0
        while (i < mesh.positions.size) {
            sb.append("v ")
                .append(mesh.positions[i]).append(' ')
                .append(mesh.positions[i + 1]).append(' ')
                .append(mesh.positions[i + 2]).append('\n')
            i += 3
        }
        var t = 0
        while (t < mesh.indices.size) {
            sb.append("f ")
                .append(mesh.indices[t] + 1).append(' ')
                .append(mesh.indices[t + 1] + 1).append(' ')
                .append(mesh.indices[t + 2] + 1).append('\n')
            t += 3
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    // ---------------------------------------------------------------- STL

    fun loadStl(bytes: ByteArray): MeshData {
        if (bytes.size >= 84) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val count = bb.getInt(80)
            if (count >= 0 && 84L + count * 50L == bytes.size.toLong()) {
                return loadStlBinary(bytes, count)
            }
        }
        val text = String(bytes, Charsets.UTF_8)
        if (text.contains("facet")) return loadStlAscii(text)
        if (bytes.size >= 84) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val count = bb.getInt(80)
            if (count > 0) return loadStlBinary(bytes, count)
        }
        throw IOException("Could not parse STL file")
    }

    private fun loadStlBinary(bytes: ByteArray, count: Int): MeshData {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val pos = FloatArray(count * 9)
        val idx = IntArray(count * 3)
        var off = 84
        for (tri in 0 until count) {
            off += 12 // skip face normal (3 floats)
            var p = tri * 9
            repeat(3) {
                pos[p++] = bb.getFloat(off); pos[p++] = bb.getFloat(off + 4); pos[p++] = bb.getFloat(off + 8)
                off += 12
            }
            idx[tri * 3] = tri * 3; idx[tri * 3 + 1] = tri * 3 + 1; idx[tri * 3 + 2] = tri * 3 + 2
            off += 2 // attribute byte count
        }
        return MeshData(pos, idx)
    }

    private fun loadStlAscii(text: String): MeshData {
        val pos = ArrayList<Float>()
        val idx = ArrayList<Int>()
        var triStart = -1
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("vertex ")) {
                val p = line.split(Regex("\\s+"))
                if (triStart < 0) triStart = pos.size / 3
                pos.add(p[1].toFloat()); pos.add(p[2].toFloat()); pos.add(p[3].toFloat())
                if (pos.size / 3 - triStart == 3) {
                    idx.add(triStart); idx.add(triStart + 1); idx.add(triStart + 2)
                    triStart = -1
                }
            }
        }
        if (pos.isEmpty()) throw IOException("STL file contains no vertices")
        return MeshData(pos.toFloatArray(), idx.toIntArray())
    }

    fun writeStl(mesh: MeshData): ByteArray {
        val tris = mesh.triangleCount
        val out = ByteArray(84 + tris * 50)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        "Written by Modly Android".toByteArray(Charsets.US_ASCII).copyInto(out, 0, 0, min(22, "Written by Modly Android".length))
        bb.putInt(80, tris)
        val normals = mesh.normals
        var off = 84
        var t = 0
        while (t < mesh.indices.size) {
            val ai = mesh.indices[t] * 3; val bi = mesh.indices[t + 1] * 3; val ci = mesh.indices[t + 2] * 3
            // face normal = average vertex normal, normalised by caller data
            var nx = (normals[ai] + normals[bi] + normals[ci]) / 3f
            var ny = (normals[ai + 1] + normals[bi + 1] + normals[ci + 1]) / 3f
            var nz = (normals[ai + 2] + normals[bi + 2] + normals[ci + 2]) / 3f
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-9f) { nx /= len; ny /= len; nz /= len }
            bb.putFloat(off, nx); bb.putFloat(off + 4, ny); bb.putFloat(off + 8, nz); off += 12
            for (v in intArrayOf(ai, bi, ci)) {
                bb.putFloat(off, mesh.positions[v]); bb.putFloat(off + 4, mesh.positions[v + 1]); bb.putFloat(off + 8, mesh.positions[v + 2])
                off += 12
            }
            off += 2
            t += 3
        }
        return out
    }

    // ---------------------------------------------------------------- PLY

    fun loadPly(bytes: ByteArray): MeshData {
        val headerEnd = findPlyHeaderEnd(bytes)
        val header = String(bytes, 0, headerEnd, Charsets.US_ASCII)
        var format = "ascii"
        val vertexProps = ArrayList<String>()
        var vertexCount = 0
        var faceCount = 0
        var inVertex = false
        var inFace = false
        var faceIndexProp: String? = null
        for (line in header.lineSequence()) {
            val p = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (p.isEmpty()) continue
            when (p[0]) {
                "format" -> format = p.getOrElse(1) { "ascii" }
                "element" -> {
                    inVertex = p.getOrNull(1) == "vertex"
                    inFace = p.getOrNull(1) == "face"
                    if (inVertex) vertexCount = p.getOrNull(2)?.toIntOrNull() ?: 0
                    if (inFace) faceCount = p.getOrNull(2)?.toIntOrNull() ?: 0
                }
                "property" -> {
                    if (inVertex && p.size >= 3) vertexProps.add(p[2])
                    if (inFace && p.size >= 4) faceIndexProp = p[3]
                }
                "end_header" -> break
            }
        }
        require(vertexCount > 0) { "PLY has no vertices" }
        val xi = vertexProps.indexOf("x"); val yi = vertexProps.indexOf("y"); val zi = vertexProps.indexOf("z")
        require(xi >= 0 && yi >= 0 && zi >= 0) { "PLY vertices need x/y/z properties" }

        val body = headerEnd + 1
        val pos = ArrayList<Float>(vertexCount * 3)
        val idx = ArrayList<Int>()
        if (format.startsWith("ascii")) {
            val lines = String(bytes, body, bytes.size - body, Charsets.UTF_8).lineSequence().iterator()
            var read = 0
            while (read < vertexCount && lines.hasNext()) {
                val p = lines.next().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (p.size <= max(xi, max(yi, zi))) continue
                pos.add(p[xi].toFloat()); pos.add(p[yi].toFloat()); pos.add(p[zi].toFloat())
                read++
            }
            var facesRead = 0
            while (facesRead < faceCount && lines.hasNext()) {
                val p = lines.next().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (p.isEmpty()) continue
                val n = p[0].toIntOrNull() ?: 0
                val verts = (1..min(n, p.size - 1)).map { p[it].toInt() }
                var i = 1
                while (i + 1 < verts.size) { idx.add(verts[0]); idx.add(verts[i]); idx.add(verts[i + 1]); i++ }
                facesRead++
            }
        } else {
            val order = if (format.contains("big")) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
            val bb = ByteBuffer.wrap(bytes, body, bytes.size - body).order(order)
            // Vertex property types are needed for binary stride; re-read header types.
            val types = plyVertexTypes(header)
            fun readNum(type: String): Double = when (type) {
                "char", "int8" -> bb.get().toDouble()
                "uchar", "uint8" -> bb.get().toInt().toDouble()
                "short", "int16" -> bb.getShort().toDouble()
                "ushort", "uint16" -> (bb.getShort().toInt() and 0xFFFF).toDouble()
                "int", "int32" -> bb.getInt().toDouble()
                "uint", "uint32" -> bb.getInt().toLong().toDouble()
                "float", "float32" -> bb.getFloat().toDouble()
                "double", "float64" -> bb.getDouble()
                else -> throw IOException("Unsupported PLY type $type")
            }
            repeat(vertexCount) {
                var x = 0.0; var y = 0.0; var z = 0.0
                vertexProps.forEachIndexed { pi, _ ->
                    val v = readNum(types[pi])
                    when (pi) { xi -> x = v; yi -> y = v; zi -> z = v }
                }
                pos.add(x.toFloat()); pos.add(y.toFloat()); pos.add(z.toFloat())
            }
            // Faces: list property. Its count/index types come from the header line.
            val faceTypes = plyFaceTypes(header)
            val (countType, indexType) = faceTypes
            repeat(faceCount) {
                val n = readNum(countType).toInt()
                val verts = IntArray(n) { readNum(indexType).toInt() }
                var i = 1
                while (i + 1 < n) { idx.add(verts[0]); idx.add(verts[i]); idx.add(verts[i + 1]); i++ }
            }
            // faceIndexProp is resolved by plyFaceTypes() above.
        }
        if (pos.isEmpty()) throw IOException("PLY file contains no vertices")
        return MeshData(pos.toFloatArray(), idx.toIntArray())
    }

    private fun findPlyHeaderEnd(bytes: ByteArray): Int {
        val marker = "end_header".toByteArray(Charsets.US_ASCII)
        var i = 0
        while (i + marker.size <= bytes.size) {
            var ok = true
            for (j in marker.indices) if (bytes[i + j] != marker[j]) { ok = false; break }
            if (ok) {
                var end = i + marker.size
                while (end < bytes.size && (bytes[end] == 10.toByte() || bytes[end] == 13.toByte())) end++
                return end - 1
            }
            i++
        }
        throw IOException("PLY header not found")
    }

    private fun plyVertexTypes(header: String): List<String> {
        val out = ArrayList<String>()
        var inVertex = false
        for (line in header.lineSequence()) {
            val p = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (p.getOrNull(0) == "element") inVertex = p.getOrNull(1) == "vertex"
            else if (inVertex && p.getOrNull(0) == "property" && p.size >= 3) out.add(p[1])
        }
        return out
    }

    private fun plyFaceTypes(header: String): Pair<String, String> {
        var inFace = false
        for (line in header.lineSequence()) {
            val p = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (p.getOrNull(0) == "element") inFace = p.getOrNull(1) == "face"
            else if (inFace && p.getOrNull(0) == "property" && p.size >= 4 && p[1] == "list") return p[2] to p[3]
        }
        return "uchar" to "int"
    }

    fun writePly(mesh: MeshData): ByteArray {
        val sb = StringBuilder()
        sb.append("ply\nformat ascii 1.0\n")
        sb.append("element vertex ").append(mesh.vertexCount).append('\n')
        sb.append("property float x\nproperty float y\nproperty float z\n")
        sb.append("element face ").append(mesh.triangleCount).append('\n')
        sb.append("property list uchar int vertex_indices\nend_header\n")
        var i = 0
        while (i < mesh.positions.size) {
            sb.append(mesh.positions[i]).append(' ').append(mesh.positions[i + 1]).append(' ').append(mesh.positions[i + 2]).append('\n')
            i += 3
        }
        var t = 0
        while (t < mesh.indices.size) {
            sb.append("3 ").append(mesh.indices[t]).append(' ').append(mesh.indices[t + 1]).append(' ').append(mesh.indices[t + 2]).append('\n')
            t += 3
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    // ---------------------------------------------------------------- glTF / GLB

    fun loadGlb(bytes: ByteArray): MeshData {
        require(bytes.size >= 20) { "GLB file too small" }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.getInt(0)
        require(magic == 0x46546C67) { "Not a GLB file (bad magic)" }
        val version = bb.getInt(4)
        require(version == 2) { "Unsupported GLB version $version" }
        var off = 12
        var jsonText: String? = null
        var bin: ByteArray? = null
        while (off + 8 <= bytes.size) {
            val len = bb.getInt(off)
            val type = bb.getInt(off + 4)
            val start = off + 8
            val end = min(start + len, bytes.size)
            when (type) {
                0x4E4F534A -> jsonText = String(bytes, start, end - start, Charsets.UTF_8) // JSON
                0x004E4942 -> bin = bytes.copyOfRange(start, end) // BIN\0
            }
            off = start + len
        }
        val json = jsonText ?: throw IOException("GLB has no JSON chunk")
        val root = MiniJson.parse(json).jsonObj() ?: throw IOException("Invalid glTF JSON")
        val buffers = listOf(bin ?: ByteArray(0))
        @Suppress("UNUSED_EXPRESSION") bb
        return parseGltfRoot(root, buffers)
    }

    fun loadGltfFile(file: File): MeshData {
        val root = MiniJson.parse(file.readText()).jsonObj() ?: throw IOException("Invalid glTF JSON")
        val bufferDefs = root["buffers"].jsonArr().orEmpty()
        val buffers = bufferDefs.map { def ->
            val uri = def.jsonObj()?.get("uri").jsonString()
            when {
                uri == null -> ByteArray(0)
                uri.startsWith("data:") -> {
                    val comma = uri.indexOf(',')
                    val b64 = if (comma >= 0) uri.substring(comma + 1) else ""
                    java.util.Base64.getDecoder().decode(b64)
                }
                else -> {
                    val sibling = File(file.parentFile, uri)
                    if (sibling.exists()) sibling.readBytes()
                    else throw IOException("glTF buffer not found next to file: $uri")
                }
            }
        }
        // GLB-in-gltf is not a thing; a bare .gltf with one BIN buffer is handled above.
        return parseGltfRoot(root, buffers)
    }

    private fun parseGltfRoot(root: Map<String, Any?>, buffers: List<ByteArray>): MeshData {
        val accessors = root["accessors"].jsonArr().orEmpty()
        val bufferViews = root["bufferViews"].jsonArr().orEmpty()
        val meshes = root["meshes"].jsonArr().orEmpty()
        val materials = root["materials"].jsonArr().orEmpty()
        val textures = root["textures"].jsonArr().orEmpty()
        val images = root["images"].jsonArr().orEmpty()

        fun readAccessorNumbers(index: Int): DoubleArray {
            val acc = accessors.getOrNull(index).jsonObj() ?: throw IOException("Missing accessor $index")
            val bvIdx = acc["bufferView"].jsonInt() ?: throw IOException("Accessor $index has no bufferView")
            val bv = bufferViews.getOrNull(bvIdx).jsonObj() ?: throw IOException("Missing bufferView $bvIdx")
            val bufferIdx = bv["buffer"].jsonInt() ?: 0
            val data = buffers.getOrNull(bufferIdx) ?: throw IOException("Missing glTF buffer $bufferIdx")
            val compType = acc["componentType"].jsonInt() ?: 5126
            val count = acc["count"].jsonInt() ?: 0
            val typeStr = acc["type"].jsonString() ?: "SCALAR"
            val components = when (typeStr) {
                "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; "MAT2" -> 4; "MAT3" -> 9; "MAT4" -> 16
                else -> 1
            }
            val compSize = when (compType) {
                5120, 5121 -> 1; 5122, 5123 -> 2; 5125, 5126 -> 4
                else -> 4
            }
            val elemSize = compSize * components
            val stride = bv["byteStride"].jsonInt() ?: elemSize
            val base = (bv["byteOffset"].jsonInt() ?: 0) + (acc["byteOffset"].jsonInt() ?: 0)
            val normalized = acc["normalized"].jsonBool()
            val out = DoubleArray(count * components)
            val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                val elemOff = base + i * stride
                for (c in 0 until components) {
                    val o = elemOff + c * compSize
                    val v: Double = when (compType) {
                        5120 -> {
                            val x = data[o].toDouble()
                            if (normalized) max(-1.0, x / 127.0) else x
                        }
                        5121 -> {
                            val x = (data[o].toInt() and 0xFF).toDouble()
                            if (normalized) x / 255.0 else x
                        }
                        5122 -> {
                            val x = bb.getShort(o).toDouble()
                            if (normalized) max(-1.0, x / 32767.0) else x
                        }
                        5123 -> {
                            val x = bb.getShort(o).toInt().toDouble() // unsigned below
                            val xu = (bb.getShort(o).toInt() and 0xFFFF).toDouble()
                            @Suppress("UNUSED_EXPRESSION") x
                            if (normalized) xu / 65535.0 else xu
                        }
                        5125 -> bb.getInt(o).toLong().toDouble()
                        5126 -> bb.getFloat(o).toDouble()
                        else -> 0.0
                    }
                    out[i * components + c] = v
                }
            }
            return out
        }

        val positions = ArrayList<Float>()
        val indices = ArrayList<Int>()
        val colors = ArrayList<Float>()
        var hasColors = false
        val uvs = ArrayList<Float>()
        var hasUvs = false
        var capturedTexture: ByteArray? = null

        fun materialColor(matIndex: Int?): FloatArray? {
            if (matIndex == null) return null
            val mat = materials.getOrNull(matIndex).jsonObj() ?: return null
            val pbr = mat["pbrMetallicRoughness"].jsonObj() ?: return null
            val factor = pbr["baseColorFactor"].jsonArr() ?: return null
            if (factor.size < 3) return null
            return floatArrayOf(
                factor[0].jsonFloat() ?: 1f,
                factor[1].jsonFloat() ?: 1f,
                factor[2].jsonFloat() ?: 1f,
            )
        }

        /** Embedded base-colour image bytes for a material, if any. First texture wins. */
        fun materialTexture(matIndex: Int?): ByteArray? {
            if (matIndex == null) return null
            val mat = materials.getOrNull(matIndex).jsonObj() ?: return null
            val pbr = mat["pbrMetallicRoughness"].jsonObj() ?: return null
            val bct = pbr["baseColorTexture"].jsonObj() ?: return null
            val texIdx = bct["index"].jsonInt() ?: return null
            val tex = textures.getOrNull(texIdx).jsonObj() ?: return null
            val imgIdx = tex["source"].jsonInt() ?: return null
            val img = images.getOrNull(imgIdx).jsonObj() ?: return null
            val bvIdx = img["bufferView"].jsonInt()
            if (bvIdx != null) {
                val bv = bufferViews.getOrNull(bvIdx).jsonObj() ?: return null
                val bufferIdx = bv["buffer"].jsonInt() ?: 0
                val data = buffers.getOrNull(bufferIdx) ?: return null
                val off = bv["byteOffset"].jsonInt() ?: 0
                val len = bv["byteLength"].jsonInt() ?: return null
                if (off < 0 || len < 0 || off + len > data.size) return null
                return data.copyOfRange(off, off + len)
            }
            val uri = img["uri"].jsonString() ?: return null
            if (uri.startsWith("data:")) {
                val comma = uri.indexOf(',')
                if (comma < 0) return null
                return try { java.util.Base64.getDecoder().decode(uri.substring(comma + 1)) } catch (e: Exception) { null }
            }
            return null // external image files are not loaded
        }

        fun addPrimitive(prim: Map<String, Any?>, world: FloatArray) {
            val attrs = prim["attributes"].jsonObj() ?: return
            val posIdx = attrs["POSITION"].jsonInt() ?: return
            val posNums = readAccessorNumbers(posIdx)
            val vertCount = posNums.size / 3
            val baseVertex = positions.size / 3
            val color = materialColor(prim["material"].jsonInt())
            if (capturedTexture == null) capturedTexture = materialTexture(prim["material"].jsonInt())
            val uvIdx = attrs["TEXCOORD_0"].jsonInt()
            val uvNums: DoubleArray? = if (uvIdx != null) {
                try { readAccessorNumbers(uvIdx) } catch (e: Exception) { null }
            } else null
            if (uvNums != null && !hasUvs) {
                // Backfill previous vertices with (0,0).
                val existingVerts = positions.size / 3
                repeat(existingVerts * 2) { uvs.add(0f) }
                hasUvs = true
            }
            if (color != null && !hasColors) {
                // Backfill previous vertices with a neutral clay grey.
                val existing = positions.size // 3 floats per vertex already
                repeat(existing) { colors.add(0.72f) }
                hasColors = true
            }
            var i = 0
            while (i < vertCount) {
                val x = posNums[i * 3].toFloat(); val y = posNums[i * 3 + 1].toFloat(); val z = posNums[i * 3 + 2].toFloat()
                val tp = transformPoint(world, x, y, z)
                positions.add(tp[0]); positions.add(tp[1]); positions.add(tp[2])
                if (hasColors) {
                    val c = color ?: floatArrayOf(0.72f, 0.72f, 0.75f)
                    colors.add(c[0]); colors.add(c[1]); colors.add(c[2])
                }
                if (hasUvs) {
                    if (uvNums != null && i * 2 + 1 < uvNums.size) {
                        uvs.add(uvNums[i * 2].toFloat()); uvs.add(uvNums[i * 2 + 1].toFloat())
                    } else {
                        uvs.add(0f); uvs.add(0f)
                    }
                }
                i++
            }
            val indexNums: DoubleArray = prim["indices"].jsonInt()?.let { readAccessorNumbers(it) }
                ?: DoubleArray(vertCount) { it.toDouble() }
            val mode = prim["mode"].jsonInt() ?: 4
            if (mode == 4) {
                var t = 0
                while (t + 2 < indexNums.size) {
                    indices.add(baseVertex + indexNums[t].toInt())
                    indices.add(baseVertex + indexNums[t + 1].toInt())
                    indices.add(baseVertex + indexNums[t + 2].toInt())
                    t += 3
                }
            }
        }

        val nodes = root["nodes"].jsonArr().orEmpty()
        fun nodeLocalMatrix(node: Map<String, Any?>): FloatArray {
            node["matrix"].jsonArr()?.let { m ->
                if (m.size == 16) {
                    // glTF matrices are column-major; convert to row-major.
                    val out = FloatArray(16)
                    for (r in 0..3) for (c in 0..3) out[r * 4 + c] = m[c * 4 + r].jsonFloat() ?: 0f
                    return out
                }
            }
            val t = node["translation"].jsonArr()
            val r = node["rotation"].jsonArr()
            val s = node["scale"].jsonArr()
            var mat = identity4()
            val rot = if (r != null && r.size == 4) quat4(
                r[0].jsonFloat() ?: 0f, r[1].jsonFloat() ?: 0f, r[2].jsonFloat() ?: 0f, r[3].jsonFloat() ?: 1f,
            ) else identity4()
            val scl = scale4(
                s?.getOrNull(0).jsonFloat() ?: 1f,
                s?.getOrNull(1).jsonFloat() ?: 1f,
                s?.getOrNull(2).jsonFloat() ?: 1f,
            )
            mat = multiply4(mat, rot)
            mat = multiply4(mat, scl)
            val trans = translation4(
                t?.getOrNull(0).jsonFloat() ?: 0f,
                t?.getOrNull(1).jsonFloat() ?: 0f,
                t?.getOrNull(2).jsonFloat() ?: 0f,
            )
            mat = multiply4(trans, mat)
            return mat
        }

        fun visitNode(nodeIndex: Int, parent: FloatArray, depth: Int) {
            if (depth > 64) return
            val node = nodes.getOrNull(nodeIndex).jsonObj() ?: return
            val world = multiply4(parent, nodeLocalMatrix(node))
            node["mesh"].jsonInt()?.let { meshIdx ->
                val meshDef = meshes.getOrNull(meshIdx).jsonObj()
                meshDef?.get("primitives").jsonArr()?.forEach { prim ->
                    prim.jsonObj()?.let { addPrimitive(it, world) }
                }
            }
            node["children"].jsonArr()?.forEach { child ->
                child.jsonInt()?.let { visitNode(it, world, depth + 1) }
            }
        }

        val scenes = root["scenes"].jsonArr()
        val sceneIndex = root["scene"].jsonInt() ?: 0
        val sceneNodes = scenes?.getOrNull(sceneIndex).jsonObj()?.get("nodes").jsonArr()
        if (!sceneNodes.isNullOrEmpty()) {
            sceneNodes.forEach { n -> n.jsonInt()?.let { visitNode(it, identity4(), 0) } }
        } else {
            meshes.forEach { meshDef ->
                meshDef.jsonObj()?.get("primitives").jsonArr()?.forEach { prim ->
                    prim.jsonObj()?.let { addPrimitive(it, identity4()) }
                }
            }
        }

        if (positions.isEmpty()) throw IOException("glTF contains no triangle vertices")
        return MeshData(
            positions.toFloatArray(),
            indices.toIntArray(),
            if (hasColors) colors.toFloatArray() else null,
            if (hasUvs) uvs.toFloatArray() else null,
            capturedTexture,
        )
    }

    fun writeGlb(mesh: MeshData): ByteArray {
        val posBytes = FloatArray(mesh.positions.size).let { arr ->
            mesh.positions.copyInto(arr)
            val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asFloatBuffer().put(arr)
            bb.array()
        }
        val norm = mesh.normals
        val normBytes = ByteBuffer.allocate(norm.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            asFloatBuffer().put(norm)
        }.array()

        val use32 = mesh.vertexCount > 65535
        val idxBytes: ByteArray
        val idxComp = if (use32) 5125 else 5123
        if (use32) {
            val bb = ByteBuffer.allocate(mesh.indices.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asIntBuffer().put(mesh.indices)
            idxBytes = bb.array()
        } else {
            val bb = ByteBuffer.allocate(mesh.indices.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            val shorts = ShortArray(mesh.indices.size) { mesh.indices[it].toShort() }
            bb.asShortBuffer().put(shorts)
            idxBytes = bb.array()
        }

        val srcUvs = mesh.uvs
        val srcTex = mesh.textureImage
        val withTex = srcUvs != null && srcTex != null
        val uvBytes: ByteArray = if (withTex) {
            val bb = ByteBuffer.allocate(srcUvs!!.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asFloatBuffer().put(srcUvs)
            bb.array()
        } else ByteArray(0)
        val texBytes: ByteArray = if (withTex) srcTex!! else ByteArray(0)
        val mime = if (texBytes.size >= 2 && texBytes[0] == 0x89.toByte() && texBytes[1] == 0x50.toByte()) "image/png" else "image/jpeg"
        val uvOffset = posBytes.size + normBytes.size + idxBytes.size
        val texOffset = uvOffset + uvBytes.size
        val binLen = texOffset + texBytes.size

        val b = mesh.bounds
        fun f(v: Float): String = v.toString()
        val json = buildString {
            append("{\"asset\":{\"version\":\"2.0\",\"generator\":\"Modly Android\"},")
            append("\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],")
            append("\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1}")
            if (withTex) append(",\"TEXCOORD_0\":3")
            append("},\"indices\":2,\"material\":0}]}]")
            if (withTex) {
                append(",\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0},\"metallicFactor\":0.0,\"roughnessFactor\":0.85}}]")
            } else {
                append(",\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorFactor\":[0.72,0.62,0.95,1.0],\"metallicFactor\":0.0,\"roughnessFactor\":0.85}}]")
            }
            append(",\"bufferViews\":[")
            append("{\"buffer\":0,\"byteOffset\":0,\"byteLength\":").append(posBytes.size).append(",\"target\":34962},")
            append("{\"buffer\":0,\"byteOffset\":").append(posBytes.size).append(",\"byteLength\":").append(normBytes.size).append(",\"target\":34962},")
            append("{\"buffer\":0,\"byteOffset\":").append(posBytes.size + normBytes.size).append(",\"byteLength\":").append(idxBytes.size).append(",\"target\":34963}")
            if (withTex) {
                append(",{\"buffer\":0,\"byteOffset\":").append(uvOffset).append(",\"byteLength\":").append(uvBytes.size).append(",\"target\":34962}")
                append(",{\"buffer\":0,\"byteOffset\":").append(texOffset).append(",\"byteLength\":").append(texBytes.size).append("}")
            }
            append("],\"accessors\":[")
            append("{\"bufferView\":0,\"componentType\":5126,\"count\":").append(mesh.vertexCount)
            append(",\"type\":\"VEC3\",\"min\":[").append(f(b.minX)).append(',').append(f(b.minY)).append(',').append(f(b.minZ))
            append("],\"max\":[").append(f(b.maxX)).append(',').append(f(b.maxY)).append(',').append(f(b.maxZ)).append("]},")
            append("{\"bufferView\":1,\"componentType\":5126,\"count\":").append(mesh.vertexCount).append(",\"type\":\"VEC3\"},")
            append("{\"bufferView\":2,\"componentType\":").append(idxComp).append(",\"count\":").append(mesh.indices.size).append(",\"type\":\"SCALAR\"}")
            if (withTex) {
                append(",{\"bufferView\":3,\"componentType\":5126,\"count\":").append(mesh.vertexCount).append(",\"type\":\"VEC2\"}")
            }
            append("],\"buffers\":[{\"byteLength\":").append(binLen).append("}]")
            if (withTex) {
                append(",\"images\":[{\"bufferView\":4,\"mimeType\":\"").append(mime).append("\"}],\"textures\":[{\"source\":0}]")
            }
            append("}")
        }
        var jsonBytes = json.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - jsonBytes.size % 4) % 4
        if (jsonPad > 0) jsonBytes = jsonBytes + ByteArray(jsonPad) { 0x20 }
        val binPad = (4 - binLen % 4) % 4
        val binBytes = ByteArray(binLen + binPad)
        posBytes.copyInto(binBytes, 0)
        normBytes.copyInto(binBytes, posBytes.size)
        idxBytes.copyInto(binBytes, posBytes.size + normBytes.size)
        if (withTex) {
            uvBytes.copyInto(binBytes, uvOffset)
            texBytes.copyInto(binBytes, texOffset)
        }

        val total = 12 + 8 + jsonBytes.size + 8 + binBytes.size
        val out = ByteArray(total)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0x46546C67); bb.putInt(4, 2); bb.putInt(8, total)
        var off = 12
        bb.putInt(off, jsonBytes.size); bb.putInt(off + 4, 0x4E4F534A); off += 8
        jsonBytes.copyInto(out, off); off += jsonBytes.size
        bb.putInt(off, binBytes.size); bb.putInt(off + 4, 0x004E4942); off += 8
        binBytes.copyInto(out, off)
        return out
    }

    // ---------------------------------------------------------------- Edits

    /** Laplacian smoothing. Returns a new mesh; [mesh] is unchanged. */
    fun smooth(mesh: MeshData, iterations: Int = 2, lambda: Float = 0.5f): MeshData {
        val n = mesh.vertexCount
        if (n == 0 || iterations <= 0) return mesh.copy()
        val neighbors = Array(n) { HashSet<Int>() }
        var t = 0
        while (t < mesh.indices.size) {
            val a = mesh.indices[t]; val b = mesh.indices[t + 1]; val c = mesh.indices[t + 2]
            neighbors[a].add(b); neighbors[a].add(c)
            neighbors[b].add(a); neighbors[b].add(c)
            neighbors[c].add(a); neighbors[c].add(b)
            t += 3
        }
        var positions = mesh.positions.copyOf()
        repeat(iterations) {
            val next = positions.copyOf()
            for (v in 0 until n) {
                val nb = neighbors[v]
                if (nb.isEmpty()) continue
                var sx = 0.0; var sy = 0.0; var sz = 0.0
                for (u in nb) { sx += positions[u * 3]; sy += positions[u * 3 + 1]; sz += positions[u * 3 + 2] }
                val inv = 1.0 / nb.size
                val vi = v * 3
                next[vi] = (positions[vi] + lambda * (sx * inv - positions[vi])).toFloat()
                next[vi + 1] = (positions[vi + 1] + lambda * (sy * inv - positions[vi + 1])).toFloat()
                next[vi + 2] = (positions[vi + 2] + lambda * (sz * inv - positions[vi + 2])).toFloat()
            }
            positions = next
        }
        return MeshData(positions, mesh.indices.copyOf(), mesh.colors?.copyOf(), mesh.uvs?.copyOf(), mesh.textureImage?.copyOf())
    }

    /**
     * Vertex-clustering decimation: merge vertices that fall into the same
     * 3D grid cell, binary-searching the cell size for [targetFaces].
     * Fast and predictable; not as pretty as QEM, plenty for phone use.
     */
    fun decimate(mesh: MeshData, targetFaces: Int): MeshData {
        val target = max(16, targetFaces)
        if (mesh.triangleCount <= target || mesh.vertexCount == 0) return mesh.copy()
        val diag = mesh.bounds.diagonal
        if (diag <= 0f) return mesh.copy()

        fun cluster(cell: Float): MeshData {
            val b = mesh.bounds
            val map = HashMap<Long, Int>()
            val sums = ArrayList<FloatArray>()
            val counts = ArrayList<Int>()
            val remap = IntArray(mesh.vertexCount)
            for (v in 0 until mesh.vertexCount) {
                val vi = v * 3
                val cx = floor(((mesh.positions[vi] - b.minX) / cell).toDouble()).toInt()
                val cy = floor(((mesh.positions[vi + 1] - b.minY) / cell).toDouble()).toInt()
                val cz = floor(((mesh.positions[vi + 2] - b.minZ) / cell).toDouble()).toInt()
                val key = ((cx + 8192L) shl 42) or ((cy + 8192L) shl 21) or (cz + 8192L)
                val idx = map.getOrPut(key) {
                    sums.add(FloatArray(3)); counts.add(0); sums.size - 1
                }
                remap[v] = idx
                val s = sums[idx]
                s[0] += mesh.positions[vi]; s[1] += mesh.positions[vi + 1]; s[2] += mesh.positions[vi + 2]
                counts[idx]++
            }
            val newPos = FloatArray(sums.size * 3)
            for (i in sums.indices) {
                val c = counts[i].toFloat()
                newPos[i * 3] = sums[i][0] / c; newPos[i * 3 + 1] = sums[i][1] / c; newPos[i * 3 + 2] = sums[i][2] / c
            }
            // Colors: average per cluster if present.
            var newColors: FloatArray? = null
            mesh.colors?.let { cols ->
                val csums = Array(sums.size) { FloatArray(3) }
                val ccounts = IntArray(sums.size)
                for (v in 0 until mesh.vertexCount) {
                    val ci = remap[v]; val vi = v * 3
                    csums[ci][0] += cols[vi]; csums[ci][1] += cols[vi + 1]; csums[ci][2] += cols[vi + 2]
                    ccounts[ci]++
                }
                newColors = FloatArray(sums.size * 3)
                for (i in sums.indices) {
                    val c = ccounts[i].toFloat().coerceAtLeast(1f)
                    newColors!![i * 3] = csums[i][0] / c
                    newColors!![i * 3 + 1] = csums[i][1] / c
                    newColors!![i * 3 + 2] = csums[i][2] / c
                }
            }
            val newIdx = ArrayList<Int>(mesh.triangleCount * 3)
            var t = 0
            while (t < mesh.indices.size) {
                val a = remap[mesh.indices[t]]; val b2 = remap[mesh.indices[t + 1]]; val c = remap[mesh.indices[t + 2]]
                if (a != b2 && b2 != c && a != c) { newIdx.add(a); newIdx.add(b2); newIdx.add(c) }
                t += 3
            }
            return MeshData(newPos, newIdx.toIntArray(), newColors)
        }

        var lo = diag / 1024f
        var hi = diag / 4f
        var best: MeshData? = null
        var bestDiff = Int.MAX_VALUE
        repeat(10) {
            val mid = (lo + hi) / 2f
            val candidate = cluster(mid)
            val diff = abs(candidate.triangleCount - target)
            if (candidate.triangleCount in 1..mesh.triangleCount && diff < bestDiff) {
                best = candidate; bestDiff = diff
            }
            if (candidate.triangleCount > target) lo = mid else hi = mid
        }
        return best ?: cluster(diag / 16f)
    }

    // ---------------------------------------------------------------- 4x4 helpers (row-major)

    private fun identity4(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f,
    )

    private fun multiply4(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0..3) for (c in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[r * 4 + k] * b[k * 4 + c]
            out[r * 4 + c] = s
        }
        return out
    }

    private fun translation4(x: Float, y: Float, z: Float): FloatArray {
        val m = identity4(); m[3] = x; m[7] = y; m[11] = z; return m
    }

    private fun scale4(x: Float, y: Float, z: Float): FloatArray {
        val m = identity4(); m[0] = x; m[5] = y; m[10] = z; return m
    }

    private fun quat4(x: Float, y: Float, z: Float, w: Float): FloatArray {
        val len = sqrt(x * x + y * y + z * z + w * w)
        if (len < 1e-9f) return identity4()
        val nx = x / len; val ny = y / len; val nz = z / len; val nw = w / len
        val m = identity4()
        m[0] = 1 - 2 * (ny * ny + nz * nz); m[1] = 2 * (nx * ny - nz * nw); m[2] = 2 * (nx * nz + ny * nw)
        m[4] = 2 * (nx * ny + nz * nw); m[5] = 1 - 2 * (nx * nx + nz * nz); m[6] = 2 * (ny * nz - nx * nw)
        m[8] = 2 * (nx * nz - ny * nw); m[9] = 2 * (ny * nz + nx * nw); m[10] = 1 - 2 * (nx * nx + ny * ny)
        return m
    }

    private fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val w = m[12] * x + m[13] * y + m[14] * z + m[15]
        val invW = if (abs(w) > 1e-9f) 1f / w else 1f
        return floatArrayOf(
            (m[0] * x + m[1] * y + m[2] * z + m[3]) * invW,
            (m[4] * x + m[5] * y + m[6] * z + m[7]) * invW,
            (m[8] * x + m[9] * y + m[10] * z + m[11]) * invW,
        )
    }
}
