package com.s1po0.modly

import com.s1po0.modly.mesh.MeshGenerators
import com.s1po0.modly.mesh.MeshIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class MeshPipelineTest {

    private fun tempFile(suffix: String): File {
        val f = File.createTempFile("modly-test", suffix)
        f.deleteOnExit()
        return f
    }

    @Test
    fun objRoundTrip() {
        val src = MeshGenerators.torusKnotSample()
        val f = tempFile(".obj")
        f.writeBytes(MeshIO.writeObj(src))
        val loaded = MeshIO.load(f)
        assertEquals(src.vertexCount, loaded.vertexCount)
        assertEquals(src.triangleCount, loaded.triangleCount)
        assertEquals(src.bounds.minX, loaded.bounds.minX, 0.001f)
        assertEquals(src.bounds.maxZ, loaded.bounds.maxZ, 0.001f)
    }

    @Test
    fun stlBinaryRoundTrip() {
        val src = MeshGenerators.torusKnotSample()
        val f = tempFile(".stl")
        f.writeBytes(MeshIO.writeStl(src))
        val loaded = MeshIO.load(f)
        // STL is non-indexed: 3 verts per triangle.
        assertEquals(src.triangleCount * 3, loaded.vertexCount)
        assertEquals(src.triangleCount, loaded.triangleCount)
        assertEquals(src.bounds.minY, loaded.bounds.minY, 0.001f)
    }

    @Test
    fun plyRoundTrip() {
        val src = MeshGenerators.torusKnotSample()
        val f = tempFile(".ply")
        f.writeBytes(MeshIO.writePly(src))
        val loaded = MeshIO.load(f)
        assertEquals(src.vertexCount, loaded.vertexCount)
        assertEquals(src.triangleCount, loaded.triangleCount)
    }

    @Test
    fun glbRoundTrip() {
        val src = MeshGenerators.torusKnotSample()
        val f = tempFile(".glb")
        f.writeBytes(MeshIO.writeGlb(src))
        val loaded = MeshIO.load(f)
        assertEquals(src.vertexCount, loaded.vertexCount)
        assertEquals(src.triangleCount, loaded.triangleCount)
        assertEquals(src.bounds.centerX, loaded.bounds.centerX, 0.001f)
        assertEquals(src.bounds.maxX, loaded.bounds.maxX, 0.001f)
        val colors = loaded.colors
        assertTrue("GLB should carry a material colour", colors != null && colors.isNotEmpty())
    }

    @Test
    fun smoothKeepsTopologyAndMovesPoints() {
        val src = MeshGenerators.torusKnotSample()
        val smoothed = MeshIO.smooth(src, iterations = 3, lambda = 0.5f)
        assertEquals(src.vertexCount, smoothed.vertexCount)
        assertEquals(src.triangleCount, smoothed.triangleCount)
        var moved = 0.0
        for (i in src.positions.indices) moved += abs(src.positions[i] - smoothed.positions[i])
        assertTrue("smoothing should move vertices", moved > 0.0)
    }

    @Test
    fun decimateReducesFaces() {
        val src = MeshGenerators.torusKnotSample()
        val decimated = MeshIO.decimate(src, targetFaces = 600)
        assertTrue(
            "expected fewer faces than ${src.triangleCount}, got ${decimated.triangleCount}",
            decimated.triangleCount < src.triangleCount,
        )
        assertTrue(
            "decimate should stay near target, got ${decimated.triangleCount}",
            decimated.triangleCount in 50..2000,
        )
        assertTrue(decimated.vertexCount > 0)
    }

    @Test
    fun heightmapReliefShape() {
        val w = 16; val h = 12
        val lum = FloatArray(w * h) { i ->
            val x = i % w; val y = i / w
            (x + y).toFloat() / (w + h).toFloat()
        }
        val relief = MeshGenerators.heightmapRelief(lum, w, h, widthMm = 80f, depthMm = 10f)
        assertEquals(w * h * 2, relief.vertexCount) // top + bottom
        assertEquals(0f, relief.bounds.minZ, 0.001f)
        // Brightest corner luminance = (15+11)/(16+12) ≈ 0.93 → maxZ ≈ 9.3 of 10.
        assertTrue("maxZ=${relief.bounds.maxZ}", relief.bounds.maxZ in 9.0f..10.0f)
        assertTrue(relief.triangleCount > 0)
        // STL export of the relief must be a valid binary STL size.
        val stl = MeshIO.writeStl(relief)
        assertEquals(84 + relief.triangleCount * 50, stl.size)
    }

    @Test
    fun miniJsonParsesGlbStyleJson() {
        val v = com.s1po0.modly.mesh.MiniJson.parse("""{"a":[1,2.5,true,null,"x\n"],"b":{"c":-3e2}}""")
        val obj = v as Map<*, *>
        val arr = obj["a"] as List<*>
        assertEquals(1.0, arr[0] as Double, 0.0001)
        assertEquals(2.5, arr[1] as Double, 0.0001)
        assertEquals(true, arr[2])
        assertEquals("x\n", arr[4])
        val b = obj["b"] as Map<*, *>
        assertEquals(-300.0, b["c"] as Double, 0.0001)
    }

    @Test
    fun glbTextureRoundTrip() {
        val base = MeshGenerators.torusKnotSample()
        val texBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val uvs = FloatArray(base.vertexCount * 2) { (it % 7) / 7f }
        val src = com.s1po0.modly.mesh.MeshData(base.positions, base.indices, base.colors, uvs, texBytes)
        val loaded = MeshIO.loadGlb(MeshIO.writeGlb(src))
        assertTrue(loaded.uvs != null)
        assertEquals(uvs.size, loaded.uvs!!.size)
        assertEquals(3f / 7f, loaded.uvs!![3], 0.001f)
        assertTrue(texBytes.contentEquals(loaded.textureImage!!))
    }

    @Test
    fun proceduralPhotoMeshBuildsColoredSolid() {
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
        assertTrue(mesh.vertexCount > 0)
        assertTrue(mesh.triangleCount > 0)
        assertTrue(mesh.colors != null)
        assertTrue(mesh.uvs != null)
        assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
        assertTrue(mesh.bounds.sizeX > 0f)
        assertTrue(mesh.bounds.sizeZ > 0f)
    }
}
