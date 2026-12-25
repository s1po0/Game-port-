package com.s1po0.modly

import com.s1po0.modly.mesh.MeshGenerators
import com.s1po0.modly.net.BlenderMcpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.Inflater

class BlenderMcpPayloadTest {

    private fun inflate(b64: String): ByteArray {
        val compressed = Base64.getDecoder().decode(b64)
        val inflater = Inflater()
        inflater.setInput(compressed)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0) break
            out.write(buf, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }

    @Test
    fun payloadRoundTripMatchesMesh() {
        val w = 12; val h = 10
        val argb = IntArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            (255 shl 24) or ((x * 20) shl 16) or ((y * 25) shl 8) or 128
        }
        val mask = BooleanArray(w * h) { idx ->
            val x = idx % w; val y = idx / w
            x in 3..8 && y in 2..7
        }
        val mesh = MeshGenerators.proceduralPhotoMesh(argb, w, h, mask, 100f, 30f)
        val raw = inflate(BlenderMcpClient.encodeMeshPayload(mesh))
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(mesh.vertexCount, bb.getInt(0))
        assertEquals(mesh.indices.size, bb.getInt(4))
        assertEquals(8 + mesh.vertexCount * 3 * 4 + mesh.indices.size * 4 + mesh.vertexCount * 3, raw.size)
        val fb = bb.asFloatBuffer()
        // floats start after the 8-byte header => float index 2
        assertEquals(mesh.positions[0], fb.get(2), 0.0001f)
        assertEquals(mesh.positions[1], fb.get(3), 0.0001f)
    }

    @Test
    fun enhanceScriptHasPayloadAndSubdiv() {
        val script = BlenderMcpClient.enhanceScript("QUJD", 1)
        assertTrue(script.contains("QUJD"))
        assertTrue(script.contains("sub.levels = 1"))
        assertTrue(script.contains("modly_out.glb"))
        assertFalse(script.contains("__PAYLOAD__"))
        assertFalse(script.contains("__SUBDIV__"))
    }

    @Test
    fun extractBase64StripsReprQuotes() {
        val text = "{\"value\": \"'QUJDRA=='\"}"
        assertEquals("QUJDRA==", BlenderMcpClient.extractBase64(text))
    }
}
