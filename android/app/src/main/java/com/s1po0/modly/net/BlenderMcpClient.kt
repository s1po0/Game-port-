package com.s1po0.modly.net

import android.content.Context
import android.content.Intent
import com.s1po0.modly.mesh.MeshData
import com.s1po0.modly.mesh.MiniJson
import com.s1po0.modly.mesh.jsonArr
import com.s1po0.modly.mesh.jsonBool
import com.s1po0.modly.mesh.jsonObj
import com.s1po0.modly.mesh.jsonString
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.Deflater
import kotlin.math.roundToInt

/**
 * Minimal MCP client for Blender Android's built-in MCP add-on
 * (wisdom131-max/blender-android-mobile, unofficial Blender 5.3 port).
 *
 * The add-on listens on 127.0.0.1:9876 speaking newline-delimited JSON-RPC
 * (first byte '{' -> JSONL transport) and, on the same port, HTTP POST /mcp.
 * Modly runs on the same phone, so it can talk to Blender directly over a
 * loopback socket — no Python bridge process needed.
 *
 * Flow: initialize -> notifications/initialized -> tools/call
 * "blender_execute" runs arbitrary bpy Python in the Blender app; we use it
 * to build the photo mesh inside Blender, smooth/subdivide it there, export
 * a GLB, and read the GLB back as base64 text.
 */
object BlenderMcpClient {

    const val BLENDER_PACKAGE = "org.blender.blender"
    const val APK_PAGE_URL =
        "https://github.com/wisdom131-max/blender-android-mobile/releases/tag/apk-latest"
    const val APK_DOWNLOAD_URL =
        "https://github.com/wisdom131-max/blender-android-mobile/releases/download/apk-latest/blender-fullfast-fullfast.apk"

    private const val HOST = "127.0.0.1"
    private const val PORT = 9876
    private const val PROTOCOL_VERSION = "2024-11-05"

    class BlenderMcpException(message: String) : Exception(message)

    fun isBlenderInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(BLENDER_PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    fun launchBlender(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(BLENDER_PACKAGE)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    class Session internal constructor(
        private val socket: Socket,
        private val reader: BufferedReader,
        private val writer: BufferedWriter,
    ) : Closeable {
        private var nextId = 1

        /** One JSON-RPC round trip. Returns the "result" value (MiniJson tree). */
        fun request(method: String, paramsJson: String? = null): Any? {
            val id = nextId++
            val sb = StringBuilder()
            sb.append("{\"jsonrpc\":\"2.0\",\"id\":").append(id)
            sb.append(",\"method\":\"").append(ModlyApi.escapeJson(method)).append('"')
            if (paramsJson != null) {
                sb.append(",\"params\":").append(paramsJson)
            }
            sb.append('}')
            writer.write(sb.toString())
            writer.write("\n")
            writer.flush()

            val line = reader.readLine()
                ?: throw BlenderMcpException("Blender MCP closed the connection")
            val root = MiniJson.parse(line).jsonObj()
                ?: throw BlenderMcpException("Bad reply from Blender MCP")
            root["error"].jsonObj()?.let { err ->
                throw BlenderMcpException(
                    "Blender MCP error: " + (err["message"].jsonString() ?: "unknown error"),
                )
            }
            return root["result"]
        }

        fun notify(method: String) {
            writer.write(
                "{\"jsonrpc\":\"2.0\",\"method\":\"" + ModlyApi.escapeJson(method) + "\"}\n",
            )
            writer.flush()
        }

        fun initialize(): String {
            val params = "{\"protocolVersion\":\"$PROTOCOL_VERSION\",\"capabilities\":{}," +
                "\"clientInfo\":{\"name\":\"Modly\",\"version\":\"0.1.20\"}}"
            val result = request("initialize", params).jsonObj()
            notify("notifications/initialized")
            val info = result?.get("serverInfo").jsonObj()
            return info?.get("name").jsonString() ?: "blender-mcp"
        }

        /**
         * Calls an MCP tool and returns its first text content.
         * Throws with Blender's own error text when the tool fails.
         */
        fun callTool(name: String, argumentsJson: String): String {
            val params = "{\"name\":\"" + ModlyApi.escapeJson(name) +
                "\",\"arguments\":" + argumentsJson + "}"
            val result = request("tools/call", params).jsonObj()
                ?: throw BlenderMcpException("Empty result from tool $name")
            val content = result["content"].jsonArr().orEmpty()
            val text = content.firstOrNull().jsonObj()?.get("text").jsonString() ?: ""
            if (result["isError"].jsonBool()) {
                throw BlenderMcpException("Blender tool $name failed: $text")
            }
            return text
        }

        fun toolNames(): List<String> {
            val result = request("tools/list").jsonObj() ?: return emptyList()
            return result["tools"].jsonArr().orEmpty()
                .mapNotNull { it.jsonObj()?.get("name").jsonString() }
        }

        fun setReadTimeout(ms: Int) {
            socket.soTimeout = ms
        }

        override fun close() {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun connect(connectTimeoutMs: Int, readTimeoutMs: Int): Session {
        val socket = Socket()
        socket.connect(InetSocketAddress(HOST, PORT), connectTimeoutMs)
        socket.soTimeout = readTimeoutMs
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        return Session(socket, reader, writer)
    }

    /**
     * Polls 127.0.0.1:9876 until the Blender add-on answers initialize, or the
     * deadline passes. [onWait] receives elapsed seconds for status updates.
     */
    fun waitReady(deadlineMs: Long = 120_000, onWait: ((Int) -> Unit)? = null): Session {
        val start = System.currentTimeMillis()
        var lastError: Exception? = null
        while (System.currentTimeMillis() - start < deadlineMs) {
            var session: Session? = null
            try {
                session = connect(connectTimeoutMs = 2_500, readTimeoutMs = 6_000)
                session.initialize()
                // From here on, tool calls (mesh build + export) may take a while.
                session.setReadTimeout(300_000)
                return session
            } catch (e: Exception) {
                lastError = e
                session?.close()
            }
            onWait?.invoke(((System.currentTimeMillis() - start) / 1000).toInt())
            try {
                Thread.sleep(1_500)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        throw BlenderMcpException(
            "Blender MCP not running yet (${lastError?.message}). " +
                "Open Blender, then Add-ons > MCP (agent control) > Start, and try again.",
        )
    }

    /**
     * Compact payload for the Blender Python script:
     * header (vertexCount, indexCount) + positions float32 LE + indices
     * int32 LE + vertex colours uint8, zlib-deflated, base64 (no wrapping).
     */
    fun encodeMeshPayload(mesh: MeshData): String {
        val nv = mesh.vertexCount
        val ni = mesh.indices.size
        val buffer = ByteBuffer.allocate(8 + nv * 3 * 4 + ni * 4 + nv * 3)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(nv)
        buffer.putInt(ni)
        buffer.asFloatBuffer().put(mesh.positions)
        buffer.position(8 + nv * 3 * 4)
        buffer.asIntBuffer().put(mesh.indices)
        buffer.position(8 + nv * 3 * 4 + ni * 4)
        val colors = mesh.colors
        for (i in 0 until nv) {
            if (colors != null && i * 3 + 2 < colors.size) {
                buffer.put((colors[i * 3].coerceIn(0f, 1f) * 255f).roundToInt().toByte())
                buffer.put((colors[i * 3 + 1].coerceIn(0f, 1f) * 255f).roundToInt().toByte())
                buffer.put((colors[i * 3 + 2].coerceIn(0f, 1f) * 255f).roundToInt().toByte())
            } else {
                buffer.put(255.toByte())
                buffer.put(255.toByte())
                buffer.put(255.toByte())
            }
        }
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(buffer.array())
        deflater.finish()
        val out = ByteArray(1024)
        val chunks = ArrayList<ByteArray>()
        var total = 0
        while (!deflater.finished()) {
            val n = deflater.deflate(out)
            if (n > 0) {
                chunks.add(out.copyOf(n))
                total += n
            }
        }
        deflater.end()
        val flat = ByteArray(total)
        var at = 0
        for (c in chunks) {
            c.copyInto(flat, at)
            at += c.size
        }
        return Base64.getEncoder().encodeToString(flat)
    }

    /**
     * bpy script: builds the mesh inside Blender (axes remapped z-up:
     * Blender (x, -z, y) so the glTF export matches our coordinates),
     * adds vertex colours + material, smooth shading and subdivision,
     * then exports GLB to a temp file in Blender's own sandbox.
     */
    fun enhanceScript(payloadBase64: String, subdivLevels: Int): String {
        val script = """
import bpy
import base64
import zlib
import struct
import tempfile
import os
raw = zlib.decompress(base64.b64decode("__PAYLOAD__"))
nv, ni = struct.unpack_from("<II", raw, 0)
off = 8
verts = []
for i in range(nv):
    x, y, z = struct.unpack_from("<fff", raw, off)
    off += 12
    verts.append((x, -z, y))
idx = struct.unpack_from("<%di" % ni, raw, off)
off += 4 * ni
faces = [tuple(idx[i:i + 3]) for i in range(0, ni, 3)]
cols = raw[off:off + nv * 3]
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete(use_global=False)
mesh = bpy.data.meshes.new("ModlyPhoto")
mesh.from_pydata(verts, [], faces)
mesh.update()
attr = mesh.color_attributes.new(name="Col", type='BYTE_COLOR', domain='POINT')
for i in range(nv):
    j = 3 * i
    attr.data[i].color = (cols[j] / 255.0, cols[j + 1] / 255.0, cols[j + 2] / 255.0, 1.0)
for p in mesh.polygons:
    p.use_smooth = True
obj = bpy.data.objects.new("ModlyPhoto", mesh)
bpy.context.collection.objects.link(obj)
bpy.context.view_layer.objects.active = obj
obj.select_set(True)
sub = obj.modifiers.new(name="SmoothSubdiv", type='SUBSURF')
sub.levels = __SUBDIV__
sub.render_levels = __SUBDIV__
mat = bpy.data.materials.new(name="PhotoMat")
mat.use_nodes = True
bsdf = None
for n in mat.node_tree.nodes:
    if n.type == 'BSDF_PRINCIPLED':
        bsdf = n
if bsdf is not None:
    vc = mat.node_tree.nodes.new(type='ShaderNodeVertexColor')
    vc.layer_name = "Col"
    mat.node_tree.links.new(vc.outputs["Color"], bsdf.inputs["Base Color"])
mesh.materials.append(mat)
out = os.path.join(tempfile.gettempdir(), "modly_out.glb")
bpy.ops.export_scene.gltf(filepath=out, export_format='GLB', export_apply=True)
""".trimIndent()
        return script
            .replace("__PAYLOAD__", payloadBase64)
            .replace("__SUBDIV__", subdivLevels.coerceIn(0, 3).toString())
    }

    /** blender_execute expression that returns the exported GLB as base64 text. */
    fun downloadExpression(): String =
        "__import__('base64').b64encode(" +
            "open(__import__('tempfile').gettempdir() + '/modly_out.glb', 'rb').read()" +
            ").decode('ascii')"

    /**
     * blender_execute (expression mode) returns {"value": repr(result)} as
     * text; for a string result repr adds surrounding quotes. Strip them.
     */
    fun extractBase64(toolText: String): String {
        val obj = MiniJson.parse(toolText).jsonObj()
        val value = obj?.get("value").jsonString() ?: toolText
        val trimmed = value.trim()
        return if (trimmed.length >= 2 &&
            ((trimmed.first() == '\'' && trimmed.last() == '\'') ||
                (trimmed.first() == '"' && trimmed.last() == '"'))
        ) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
    }
}
