package com.s1po0.modly.mesh

import kotlin.math.sqrt

/**
 * Pure-Kotlin triangle mesh. No Android types in this file so the mesh
 * pipeline (IO, smooth, decimate, generators) is unit-testable on the JVM.
 *
 * positions: xyz * vertexCount
 * indices:   3 * triangleCount (counter-clockwise front faces)
 * colors:    optional rgb * vertexCount (vertex colours, e.g. GLB base colour)
 * uvs:       optional uv * vertexCount (GLB TEXCOORD_0)
 * textureImage: optional encoded PNG/JPEG bytes for the base-colour texture
 */
class MeshData(
    val positions: FloatArray,
    val indices: IntArray,
    val colors: FloatArray? = null,
    val uvs: FloatArray? = null,
    val textureImage: ByteArray? = null,
) {
    init {
        require(positions.size % 3 == 0) { "positions must be xyz triplets" }
        require(indices.size % 3 == 0) { "indices must be triangle triplets" }
        if (colors != null) require(colors.size == positions.size) { "colors must match positions" }
        if (uvs != null) require(uvs.size == positions.size / 3 * 2) { "uvs must be pairs per vertex" }
    }

    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3

    /** Area-weighted vertex normals (same layout as positions). */
    val normals: FloatArray by lazy { computeVertexNormals(positions, indices) }

    data class Bounds(
        val minX: Float, val minY: Float, val minZ: Float,
        val maxX: Float, val maxY: Float, val maxZ: Float,
    ) {
        val sizeX get() = maxX - minX
        val sizeY get() = maxY - minY
        val sizeZ get() = maxZ - minZ
        val centerX get() = (minX + maxX) / 2f
        val centerY get() = (minY + maxY) / 2f
        val centerZ get() = (minZ + maxZ) / 2f
        val diagonal: Float get() = sqrt(sizeX * sizeX + sizeY * sizeY + sizeZ * sizeZ)
    }

    val bounds: Bounds by lazy {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        var i = 0
        while (i < positions.size) {
            val x = positions[i]; val y = positions[i + 1]; val z = positions[i + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            i += 3
        }
        if (vertexCount == 0) Bounds(0f, 0f, 0f, 0f, 0f, 0f)
        else Bounds(minX, minY, minZ, maxX, maxY, maxZ)
    }

    fun copy(): MeshData = MeshData(positions.copyOf(), indices.copyOf(), colors?.copyOf(), uvs?.copyOf(), textureImage?.copyOf())

    /** Copy centred on the origin and scaled so the bounding sphere radius is ~1. For display only. */
    fun normalizedCopy(): MeshData {
        if (vertexCount == 0) return copy()
        val b = bounds
        val radius = maxOf(b.sizeX, b.sizeY, b.sizeZ) / 2f
        val scale = if (radius > 0f) 1f / radius else 1f
        val out = FloatArray(positions.size)
        var i = 0
        while (i < positions.size) {
            out[i] = (positions[i] - b.centerX) * scale
            out[i + 1] = (positions[i + 1] - b.centerY) * scale
            out[i + 2] = (positions[i + 2] - b.centerZ) * scale
            i += 3
        }
        return MeshData(out, indices.copyOf(), colors?.copyOf(), uvs?.copyOf(), textureImage?.copyOf())
    }

    companion object {
        fun computeVertexNormals(positions: FloatArray, indices: IntArray): FloatArray {
            val normals = FloatArray(positions.size)
            var t = 0
            while (t + 2 < indices.size) {
                val a = indices[t] * 3; val b = indices[t + 1] * 3; val c = indices[t + 2] * 3
                if (a + 2 < positions.size && b + 2 < positions.size && c + 2 < positions.size) {
                    val ux = positions[b] - positions[a]
                    val uy = positions[b + 1] - positions[a + 1]
                    val uz = positions[b + 2] - positions[a + 2]
                    val vx = positions[c] - positions[a]
                    val vy = positions[c + 1] - positions[a + 1]
                    val vz = positions[c + 2] - positions[a + 2]
                    val nx = uy * vz - uz * vy
                    val ny = uz * vx - ux * vz
                    val nz = ux * vy - uy * vx
                    normals[a] += nx; normals[a + 1] += ny; normals[a + 2] += nz
                    normals[b] += nx; normals[b + 1] += ny; normals[b + 2] += nz
                    normals[c] += nx; normals[c + 1] += ny; normals[c + 2] += nz
                }
                t += 3
            }
            var i = 0
            while (i + 2 < normals.size) {
                val len = sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2])
                if (len > 1e-12f) {
                    normals[i] /= len; normals[i + 1] /= len; normals[i + 2] /= len
                } else {
                    normals[i + 1] = 1f
                }
                i += 3
            }
            return normals
        }
    }
}
