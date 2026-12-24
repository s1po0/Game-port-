package com.s1po0.modly.mesh

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Procedural meshes: a demo sample + the on-device image relief. Pure Kotlin. */
object MeshGenerators {

    /**
     * A torus-knot sample mesh with a violet vertex-colour gradient.
     * Used so users can test the 3D viewer / export with no backend and no file.
     */
    fun torusKnotSample(): MeshData {
        val tubular = 220
        val radial = 28
        val p = 2.0
        val q = 3.0
        val radius = 0.55
        val positions = FloatArray(tubular * radial * 3)
        val colors = FloatArray(tubular * radial * 3)

        fun point(u: Double): DoubleArray {
            val r = 2.0 + cos(q * u)
            return doubleArrayOf(
                r * cos(p * u),
                r * sin(p * u),
                sin(q * u),
            )
        }

        fun tangent(u: Double): DoubleArray {
            val e = 0.001
            val a = point(u - e); val b = point(u + e)
            var tx = b[0] - a[0]; var ty = b[1] - a[1]; var tz = b[2] - a[2]
            val l = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-12)
            tx /= l; ty /= l; tz /= l
            return doubleArrayOf(tx, ty, tz)
        }

        for (i in 0 until tubular) {
            val u = i.toDouble() / tubular * 2.0 * PI
            val c = point(u)
            val t = tangent(u)
            // Normal frame: cross(tangent, Z) (fall back to X when parallel).
            var nx = t[1] * 0.0 - t[2] * 1.0
            var ny = t[2] * 0.0 - t[0] * 0.0
            var nz = t[0] * 1.0 - t[1] * 0.0
            // cross((tx,ty,tz),(0,0,1)) = (ty, -tx, 0)
            nx = t[1]; ny = -t[0]; nz = 0.0
            var nl = sqrt(nx * nx + ny * ny + nz * nz)
            if (nl < 1e-6) { nx = 1.0; ny = 0.0; nz = 0.0; nl = 1.0 }
            nx /= nl; ny /= nl; nz /= nl
            // Binormal = cross(tangent, normal)
            val bx = t[1] * nz - t[2] * ny
            val by = t[2] * nx - t[0] * nz
            val bz = t[0] * ny - t[1] * nx

            // Violet gradient along the knot: #5B21B6 -> #A78BFA
            val f = i.toDouble() / tubular
            val cr = (0.36 + (0.65 - 0.36) * f).toFloat()
            val cg = (0.13 + (0.55 - 0.13) * f).toFloat()
            val cb = (0.71 + (0.98 - 0.71) * f).toFloat()

            for (j in 0 until radial) {
                val v = j.toDouble() / radial * 2.0 * PI
                val cx = cos(v); val sx = sin(v)
                val vi = (i * radial + j) * 3
                val scale = 0.38
                positions[vi] = ((c[0] + radius * (cx * nx + sx * bx)) * scale).toFloat()
                positions[vi + 1] = ((c[1] + radius * (cx * ny + sx * by)) * scale).toFloat()
                positions[vi + 2] = ((c[2] + radius * (cx * nz + sx * bz)) * scale).toFloat()
                colors[vi] = cr; colors[vi + 1] = cg; colors[vi + 2] = cb
            }
        }

        val indices = ArrayList<Int>(tubular * radial * 6)
        for (i in 0 until tubular) {
            val i2 = (i + 1) % tubular
            for (j in 0 until radial) {
                val j2 = (j + 1) % radial
                val a = i * radial + j
                val b = i2 * radial + j
                val c = i2 * radial + j2
                val d = i * radial + j2
                indices.add(a); indices.add(b); indices.add(d)
                indices.add(b); indices.add(c); indices.add(d)
            }
        }
        return MeshData(positions, indices.toIntArray(), colors)
    }

    /**
     * On-device "image relief": a printable plate whose height follows image
     * luminance. This is a 2.5D heightmap conversion — explicitly NOT AI
     * image-to-3D reconstruction (that runs on the PC backend).
     *
     * @param luminance row-major 0..1, size width*height
     * @param widthMm plate width in millimetres (STL-friendly units)
     * @param depthMm maximum height in millimetres
     * @param invert when true, bright areas become low (photo-negative relief)
     */
    fun heightmapRelief(
        luminance: FloatArray,
        width: Int,
        height: Int,
        widthMm: Float = 100f,
        depthMm: Float = 12f,
        invert: Boolean = false,
    ): MeshData {
        require(width >= 2 && height >= 2) { "Image too small for relief" }
        require(luminance.size == width * height) { "Luminance size mismatch" }
        val w = widthMm
        val h = widthMm * height.toFloat() / width.toFloat()
        val topCount = width * height
        val positions = FloatArray(topCount * 2 * 3)
        val colors = FloatArray(topCount * 2 * 3)

        fun lumAt(x: Int, y: Int): Float {
            val v = luminance[y * width + x].coerceIn(0f, 1f)
            return if (invert) 1f - v else v
        }

        for (y in 0 until height) {
            for (x in 0 until width) {
                val px = (x.toFloat() / (width - 1)) * w - w / 2f
                val py = (y.toFloat() / (height - 1)) * h - h / 2f
                val z = lumAt(x, y) * depthMm
                val top = (y * width + x) * 3
                positions[top] = px; positions[top + 1] = py; positions[top + 2] = z
                val bottom = (topCount + y * width + x) * 3
                positions[bottom] = px; positions[bottom + 1] = py; positions[bottom + 2] = 0f
                // Colour follows height: deep violet (low) to light violet (high).
                val f = (z / depthMm.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                val cr = 0.36f + (0.65f - 0.36f) * f
                val cg = 0.25f + (0.55f - 0.25f) * f
                val cb = 0.71f + (0.98f - 0.71f) * f
                colors[top] = cr; colors[top + 1] = cg; colors[top + 2] = cb
                colors[bottom] = cr * 0.7f; colors[bottom + 1] = cg * 0.7f; colors[bottom + 2] = cb * 0.7f
            }
        }

        val indices = ArrayList<Int>()
        fun quad(a: Int, b: Int, c: Int, d: Int) {
            // a-b-c-d around; triangles a,b,c and a,c,d
            indices.add(a); indices.add(b); indices.add(c)
            indices.add(a); indices.add(c); indices.add(d)
        }
        for (y in 0 until height - 1) {
            for (x in 0 until width - 1) {
                val t00 = y * width + x
                val t10 = t00 + 1
                val t01 = t00 + width
                val t11 = t01 + 1
                quad(t00, t10, t11, t01)
                val b00 = topCount + t00; val b10 = topCount + t10; val b01 = topCount + t01; val b11 = topCount + t11
                quad(b00, b01, b11, b10) // reversed (down-facing)
            }
        }
        // Side walls around the perimeter.
        fun wall(topA: Int, topB: Int) {
            val bA = topCount + topA; val bB = topCount + topB
            quad(topA, bA, bB, topB)
        }
        for (x in 0 until width - 1) {
            wall(x, x + 1) // front row y=0
            val lastRow = (height - 1) * width
            wall(lastRow + x + 1, lastRow + x) // back row, reversed
        }
        for (y in 0 until height - 1) {
            val leftA = y * width; val leftB = (y + 1) * width
            wall(leftB, leftA)
            val rightA = y * width + (width - 1); val rightB = (y + 1) * width + (width - 1)
            wall(rightA, rightB)
        }
        return MeshData(positions, indices.toIntArray(), colors)
    }
}
