package com.s1po0.modly.viewer

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.text.InputType
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.s1po0.modly.ModlyPrefs
import com.s1po0.modly.R
import com.s1po0.modly.mesh.MeshData
import com.s1po0.modly.mesh.MeshIO
import com.s1po0.modly.util.Storage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Native OpenGL ES 3D viewer: orbit/pinch/pan, Solid/Clay/Normals/Wireframe,
 * grid, auto-rotate, plus on-device Smooth / Decimate and export to
 * GLB / OBJ / STL / PLY. Mesh editing happens on the original coordinates;
 * the renderer displays a normalised copy.
 */
class ViewerActivity : AppCompatActivity() {

    private lateinit var glView: GLSurfaceView
    private var renderer: MeshRenderer? = null
    private var meshFile: File? = null
    private var currentMesh: MeshData? = null
    private var pendingExportFormat: String? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri: Uri? ->
        val format = pendingExportFormat
        pendingExportFormat = null
        if (uri == null || format == null) return@registerForActivityResult
        val mesh = currentMesh ?: return@registerForActivityResult
        executor.execute {
            try {
                val bytes = when (format) {
                    "glb" -> MeshIO.writeGlb(mesh)
                    "obj" -> MeshIO.writeObj(mesh)
                    "stl" -> MeshIO.writeStl(mesh)
                    else -> MeshIO.writePly(mesh)
                }
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                postUi { Toast.makeText(this, "Exported .$format", Toast.LENGTH_LONG).show() }
            } catch (e: Throwable) {
                postUi { Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_viewer)

        val path = intent.getStringExtra(EXTRA_PATH)
        findViewById<TextView>(R.id.viewer_title).text =
            if (path != null) File(path).name else "3D Viewer"
        glView = findViewById(R.id.viewer_gl)
        glView.setEGLContextClientVersion(2)

        val prefs = ModlyPrefs(this)
        val r = MeshRenderer(emptyMesh())
        r.autoRotate = prefs.autoRotate
        renderer = r
        glView.setRenderer(r)
        // NOTE: setRenderMode must come AFTER setRenderer — GLSurfaceView
        // creates its GL thread inside setRenderer, and setRenderMode
        // dereferences it (NullPointerException on newer Android if first).
        glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY)
        findViewById<Button>(R.id.viewer_btn_rotate).text =
            if (r.autoRotate) "Auto-rotate: ON" else "Auto-rotate: OFF"
        findViewById<Button>(R.id.viewer_btn_grid).text = "Grid: ON"

        setupTouch()
        setupButtons(prefs)

        if (path.isNullOrBlank()) {
            Toast.makeText(this, "No mesh file given", Toast.LENGTH_LONG).show()
            return
        }
        meshFile = File(path)
        executor.execute {
            try {
                val mesh = MeshIO.load(File(path))
                currentMesh = mesh
                glView.queueEvent {
                    r.setMesh(mesh)
                    val tris = mesh.triangleCount
                    postUi {
                        Toast.makeText(
                            this,
                            "${mesh.vertexCount} verts · $tris tris",
                            Toast.LENGTH_SHORT,
                        ).show()
                        findViewById<Button>(R.id.viewer_btn_decimate).text = "Decimate"
                    }
                }
            } catch (e: Throwable) {
                postUi {
                    Toast.makeText(this, "Could not load mesh: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun emptyMesh() = MeshData(FloatArray(0), IntArray(0))

    private fun postUi(block: () -> Unit) {
        mainHandler.post { if (!isFinishing && !isDestroyed) block() }
    }

    private fun setupTouch() {
        var lastMidX = 0f; var lastMidY = 0f; var hasMid = false
        val gesture = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float,
            ): Boolean {
                val rend = renderer ?: return false
                if (e2.pointerCount >= 2) return false
                rend.yaw += distanceX * 0.45f
                rend.pitch = (rend.pitch + distanceY * 0.45f).coerceIn(-85f, 85f)
                return true
            }
        })
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val rend = renderer ?: return false
                rend.zoom = (rend.zoom / detector.scaleFactor).coerceIn(1.1f, 9f)
                return true
            }
        })
        glView.setOnTouchListener { _, event ->
            gesture.onTouchEvent(event)
            scale.onTouchEvent(event)
            // Two-finger pan via midpoint movement.
            val rend = renderer
            if (rend != null && event.pointerCount >= 2) {
                val midX = (event.getX(0) + event.getX(1)) / 2f
                val midY = (event.getY(0) + event.getY(1)) / 2f
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        if (hasMid) {
                            rend.panX = (rend.panX + (midX - lastMidX) * 0.004f).coerceIn(-1.5f, 1.5f)
                            rend.panY = (rend.panY - (midY - lastMidY) * 0.004f).coerceIn(-1.5f, 1.5f)
                        }
                        lastMidX = midX; lastMidY = midY; hasMid = true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> hasMid = false
                }
            } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                hasMid = false
            }
            true
        }
    }

    private fun setupButtons(prefs: ModlyPrefs) {
        val modeButtons = listOf(
            findViewById<Button>(R.id.viewer_mode_solid),
            findViewById<Button>(R.id.viewer_mode_clay),
            findViewById<Button>(R.id.viewer_mode_normals),
            findViewById<Button>(R.id.viewer_mode_wire),
        )
        fun highlight(selected: Int) {
            modeButtons.forEachIndexed { i, b -> b.alpha = if (i == selected) 1f else 0.55f }
        }
        highlight(0)
        modeButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                renderer?.mode = index
                highlight(index)
            }
        }
        findViewById<Button>(R.id.viewer_btn_rotate).setOnClickListener { btn ->
            val rend = renderer ?: return@setOnClickListener
            rend.autoRotate = !rend.autoRotate
            prefs.autoRotate = rend.autoRotate
            (btn as Button).text = if (rend.autoRotate) "Auto-rotate: ON" else "Auto-rotate: OFF"
        }
        findViewById<Button>(R.id.viewer_btn_grid).setOnClickListener { btn ->
            val rend = renderer ?: return@setOnClickListener
            rend.showGrid = !rend.showGrid
            (btn as Button).text = if (rend.showGrid) "Grid: ON" else "Grid: OFF"
        }
        findViewById<Button>(R.id.viewer_btn_info).setOnClickListener { showInfo() }
        findViewById<Button>(R.id.viewer_btn_smooth).setOnClickListener {
            val mesh = currentMesh ?: run {
                Toast.makeText(this, "Mesh still loading…", Toast.LENGTH_SHORT).show(); return@setOnClickListener
            }
            if (mesh.vertexCount > 600_000) {
                Toast.makeText(this, "Mesh too large to smooth on this phone (${mesh.vertexCount} verts). Decimate it first.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "Smoothing…", Toast.LENGTH_SHORT).show()
            executor.execute {
                try {
                    val smoothed = MeshIO.smooth(mesh, iterations = 2, lambda = 0.5f)
                    currentMesh = smoothed
                    glView.queueEvent { renderer?.setMesh(smoothed) }
                    postUi { Toast.makeText(this, "Smoothed (2 iterations)", Toast.LENGTH_SHORT).show() }
                } catch (e: Throwable) {
                    postUi { Toast.makeText(this, "Smooth failed: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }
        findViewById<Button>(R.id.viewer_btn_decimate).setOnClickListener {
            val mesh = currentMesh ?: run {
                Toast.makeText(this, "Mesh still loading…", Toast.LENGTH_SHORT).show(); return@setOnClickListener
            }
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                val def = max(100, mesh.triangleCount / 2)
                setText(def.toString())
                setSelection(def.toString().length)
                hint = "Target faces (min 100)"
            }
            AlertDialog.Builder(this)
                .setTitle("Decimate mesh")
                .setMessage("Current: ${mesh.triangleCount} triangles.\nTarget faces:")
                .setView(input)
                .setPositiveButton("Decimate") { _, _ ->
                    val target = input.text.toString().toIntOrNull()?.coerceAtLeast(100)
                        ?: run {
                            Toast.makeText(this, "Enter a number ≥ 100", Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                    Toast.makeText(this, "Decimating to ~$target faces…", Toast.LENGTH_SHORT).show()
                    executor.execute {
                        try {
                            val out = MeshIO.decimate(mesh, target)
                            currentMesh = out
                            glView.queueEvent { renderer?.setMesh(out) }
                            postUi {
                                Toast.makeText(this, "Now ${out.triangleCount} triangles", Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Throwable) {
                            postUi { Toast.makeText(this, "Decimate failed: ${e.message}", Toast.LENGTH_LONG).show() }
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        findViewById<Button>(R.id.viewer_btn_export).setOnClickListener {
            if (currentMesh == null) {
                Toast.makeText(this, "Mesh still loading…", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val formats = arrayOf("glb", "obj", "stl", "ply")
            val labels = arrayOf(
                ".glb — Binary glTF (single file)",
                ".obj — Wavefront OBJ",
                ".stl — STL (3D printing)",
                ".ply — Polygon File Format",
            )
            AlertDialog.Builder(this)
                .setTitle("Export mesh")
                .setItems(labels) { _, which ->
                    val format = formats[which]
                    pendingExportFormat = format
                    val base = meshFile?.nameWithoutExtension ?: "modly_mesh"
                    try {
                        exportLauncher.launch("$base.$format")
                    } catch (e: Throwable) {
                        pendingExportFormat = null
                        Toast.makeText(this, "Could not open file picker: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
                .show()
        }
    }

    private fun showInfo() {
        val mesh = currentMesh
        val file = meshFile
        val text = if (mesh == null) {
            "Loading…"
        } else {
            val b = mesh.bounds
            buildString {
                append("File: ${file?.name ?: "mesh"}\n")
                append("Vertices: ${mesh.vertexCount}\n")
                append("Triangles: ${mesh.triangleCount}\n")
                append("Size: %.2f × %.2f × %.2f\n".format(b.sizeX, b.sizeY, b.sizeZ))
                append("Bounds min: (%.2f, %.2f, %.2f)\n".format(b.minX, b.minY, b.minZ))
                append("Bounds max: (%.2f, %.2f, %.2f)\n".format(b.maxX, b.maxY, b.maxZ))
                if (file != null) append("File size: ${Storage.formatBytes(file.length())}\n")
                append("\nSmooth / Decimate / Export act on the mesh in memory.\nUse Export to save the edited copy.")
                if (mesh.triangleCount > 400_000) {
                    append("\n\nWireframe is disabled for meshes over 400k triangles (phone memory).")
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Mesh info")
            .setMessage(text)
            .setPositiveButton("Share file", null)
            .setNegativeButton("Close", null)
            .create()
            .apply {
                setButton(AlertDialog.BUTTON_POSITIVE, "Share file") { _, _ -> shareCurrentFile() }
                show()
            }
    }

    private fun shareCurrentFile() {
        val file = meshFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, "Nothing to share yet — use Export to save the current mesh first.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "com.s1po0.modly.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share mesh"))
        } catch (e: Throwable) {
            Toast.makeText(this, "Share failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::glView.isInitialized) glView.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::glView.isInitialized) glView.onResume()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PATH = "extra_mesh_path"

        fun intent(context: Context, file: File): Intent =
            Intent(context, ViewerActivity::class.java).putExtra(EXTRA_PATH, file.absolutePath)
    }
}

/** OpenGL ES renderer for a [MeshData]. All GL calls run on the GL thread. */
class MeshRenderer(initialMesh: MeshData) : GLSurfaceView.Renderer {

    @Volatile var mode: Int = 0 // 0 solid, 1 clay, 2 normals, 3 wireframe
    @Volatile var autoRotate: Boolean = true
    @Volatile var showGrid: Boolean = true
    @Volatile var yaw: Float = 35f
    @Volatile var pitch: Float = 22f
    @Volatile var zoom: Float = 3.2f
    @Volatile var panX: Float = 0f
    @Volatile var panY: Float = 0f

    private var displayMesh: MeshData = initialMesh.normalizedCopy()
    private var program: Int = 0
    private var posBuf: FloatBuffer? = null
    private var normBuf: FloatBuffer? = null
    private var colorBuf: FloatBuffer? = null
    private var indexBuf: IntBuffer? = null
    private var wireBuf: IntBuffer? = null
    private var gridBuf: FloatBuffer? = null
    private var hasColors: Boolean = false
    private var uvBuf: FloatBuffer? = null
    private var hasTexture: Boolean = false
    private var pendingTexBytes: ByteArray? = null
    private var textureHandle: Int = 0
    private var vertCount: Int = 0
    private var indexCount: Int = 0
    private var wireCount: Int = 0
    private var aspect: Float = 1f

    fun setMesh(mesh: MeshData) {
        displayMesh = mesh.normalizedCopy()
        rebuildBuffers()
    }

    private fun rebuildBuffers() {
        val m = displayMesh
        vertCount = m.vertexCount
        indexCount = m.indices.size
        hasColors = m.colors != null
        hasTexture = m.uvs != null && m.textureImage != null
        uvBuf = floatBuffer(m.uvs ?: FloatArray(m.vertexCount * 2))
        pendingTexBytes = if (hasTexture) m.textureImage else null
        if (textureHandle != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(textureHandle), 0)
            textureHandle = 0
        }
        posBuf = floatBuffer(m.positions)
        normBuf = floatBuffer(m.normals)
        colorBuf = floatBuffer(m.colors ?: FloatArray(m.positions.size))
        indexBuf = intBuffer(m.indices)
        wireCount = 0
        wireBuf = null
        if (m.triangleCount in 1..400_000) {
            val edges = HashSet<Long>()
            val lineIdx = ArrayList<Int>(m.triangleCount * 3)
            var t = 0
            while (t < m.indices.size) {
                val tri = intArrayOf(m.indices[t], m.indices[t + 1], m.indices[t + 2])
                for (e in 0..2) {
                    val a = tri[e]; val b = tri[(e + 1) % 3]
                    val key = (min(a, b).toLong() shl 32) or (max(a, b).toLong() and 0xFFFFFFFFL)
                    if (edges.add(key)) { lineIdx.add(a); lineIdx.add(b) }
                }
                t += 3
            }
            wireBuf = intBuffer(lineIdx.toIntArray())
            wireCount = lineIdx.size
        }
        gridBuf = floatBuffer(gridPositions())
    }

    private fun gridPositions(): FloatArray {
        val pts = ArrayList<Float>()
        val extent = 1.4f; val step = 0.2f
        var v = -extent
        while (v <= extent + 1e-6f) {
            pts.add(-extent); pts.add(-1.02f); pts.add(v)
            pts.add(extent); pts.add(-1.02f); pts.add(v)
            pts.add(v); pts.add(-1.02f); pts.add(-extent)
            pts.add(v); pts.add(-1.02f); pts.add(extent)
            v += step
        }
        return pts.toFloatArray()
    }

    override fun onSurfaceCreated(gl: javax.microedition.khronos.opengles.GL10?, config: javax.microedition.khronos.egl.EGLConfig?) {
        GLES20.glClearColor(0.043f, 0.043f, 0.051f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        rebuildBuffers()
    }

    override fun onSurfaceChanged(gl: javax.microedition.khronos.opengles.GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = if (height > 0) width.toFloat() / height.toFloat() else 1f
    }

    override fun onDrawFrame(gl: javax.microedition.khronos.opengles.GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (program == 0) return
        if (autoRotate) yaw += 0.35f

        val proj = Mat4.perspective(45.0, aspect.toDouble(), 0.1, 100.0)
        var model = Mat4.multiply(Mat4.rotY(yaw), Mat4.rotX(pitch))
        model = Mat4.multiply(Mat4.translation(panX, panY, -zoom), model)
        val mvp = Mat4.multiply(proj, model)

        GLES20.glUseProgram(program)
        val uMvp = GLES20.glGetUniformLocation(program, "uMVP")
        val uModel = GLES20.glGetUniformLocation(program, "uModel")
        val uMode = GLES20.glGetUniformLocation(program, "uMode")
        val uUseColor = GLES20.glGetUniformLocation(program, "uUseColor")
        val aPos = GLES20.glGetAttribLocation(program, "aPos")
        val aNorm = GLES20.glGetAttribLocation(program, "aNorm")
        val aColor = GLES20.glGetAttribLocation(program, "aColor")
        val aUV = GLES20.glGetAttribLocation(program, "aUV")
        val uTex = GLES20.glGetUniformLocation(program, "uTex")
        val uUseTexture = GLES20.glGetUniformLocation(program, "uUseTexture")

        fun setMat(loc: Int, m: FloatArray) {
            if (loc >= 0) GLES20.glUniformMatrix4fv(loc, 1, false, m, 0)
        }
        setMat(uMvp, mvp)
        setMat(uModel, model)
        if (uUseColor >= 0) GLES20.glUniform1f(uUseColor, if (hasColors && mode == 0) 1f else 0f)
        if (uMode >= 0) GLES20.glUniform1i(uMode, mode)
        if (hasTexture && textureHandle == 0) {
            val bytes = pendingTexBytes
            if (bytes != null) textureHandle = uploadTexture(bytes)
            if (textureHandle == 0) hasTexture = false
        }
        if (uUseTexture >= 0) {
            GLES20.glUniform1f(uUseTexture, if (hasTexture && textureHandle != 0) 1f else 0f)
        }
        if (hasTexture && textureHandle != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureHandle)
            if (uTex >= 0) GLES20.glUniform1i(uTex, 0)
        }

        val useWire = mode == 3 && wireBuf != null && wireCount > 0
        if (useWire) {
            bindAttribs(aPos, aNorm, aColor, aUV)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
            val ib = wireBuf ?: return
            glDrawElementsInt(GLES20.GL_LINES, ib, wireCount)
        } else if (indexCount > 0 && vertCount > 0) {
            bindAttribs(aPos, aNorm, aColor, aUV)
            val ib = indexBuf ?: return
            glDrawElementsInt(GLES20.GL_TRIANGLES, ib, indexCount)
        }

        if (showGrid) {
            val gb = gridBuf
            if (gb != null && aPos >= 0) {
                GLES20.glUniform1i(uMode, 4)
                GLES20.glUniform1f(uUseColor, 0f)
                gb.position(0)
                GLES20.glEnableVertexAttribArray(aPos)
                GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, gb)
                val count = gb.capacity() / 3
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, count)
            }
        }
        GLES20.glDisableVertexAttribArray(aPos)
        if (aNorm >= 0) GLES20.glDisableVertexAttribArray(aNorm)
        if (aColor >= 0) GLES20.glDisableVertexAttribArray(aColor)
        if (aUV >= 0) GLES20.glDisableVertexAttribArray(aUV)
    }

    private fun bindAttribs(aPos: Int, aNorm: Int, aColor: Int, aUV: Int) {
        if (aPos >= 0) {
            posBuf?.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, posBuf)
        }
        if (aNorm >= 0) {
            normBuf?.position(0)
            GLES20.glEnableVertexAttribArray(aNorm)
            GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 0, normBuf)
        }
        if (aColor >= 0) {
            colorBuf?.position(0)
            GLES20.glEnableVertexAttribArray(aColor)
            GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 0, colorBuf)
        }
        if (aUV >= 0) {
            uvBuf?.position(0)
            GLES20.glEnableVertexAttribArray(aUV)
            GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_FLOAT, false, 0, uvBuf)
        }
    }

    private fun glDrawElementsInt(primitive: Int, buffer: IntBuffer, count: Int) {
        buffer.position(0)
        GLES20.glDrawElements(primitive, count, GLES20.GL_UNSIGNED_INT, buffer)
    }

    private fun floatBuffer(data: FloatArray): FloatBuffer {
        val bb = ByteBuffer.allocateDirect(max(4, data.size * 4)).order(ByteOrder.nativeOrder())
        val fb = bb.asFloatBuffer()
        fb.put(data)
        fb.position(0)
        return fb
    }

    private fun intBuffer(data: IntArray): IntBuffer {
        val bb = ByteBuffer.allocateDirect(max(4, data.size * 4)).order(ByteOrder.nativeOrder())
        val ib = bb.asIntBuffer()
        ib.put(data)
        ib.position(0)
        return ib
    }

    /** Decode PNG/JPEG/WebP bytes and upload as a GL texture. GL thread only. Returns 0 on failure. */
    private fun uploadTexture(bytes: ByteArray): Int {
        val bmp = try {
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Throwable) {
            null
        } ?: return 0
        val handles = IntArray(1)
        GLES20.glGenTextures(1, handles, 0)
        val h = handles[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, h)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return if (GLES20.glGetError() == GLES20.GL_NO_ERROR) h else 0
    }

    private fun createProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            return shader
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(program)
        return program
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec3 aPos;
            attribute vec3 aNorm;
            attribute vec3 aColor;
            attribute vec2 aUV;
            uniform mat4 uMVP;
            uniform mat4 uModel;
            varying vec3 vN;
            varying vec3 vC;
            varying vec2 vUV;
            void main() {
                vUV = aUV;
                vC = aColor;
                vN = normalize(mat3(uModel) * aNorm);
                gl_Position = uMVP * vec4(aPos, 1.0);
            }
        """
        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec3 vN;
            varying vec3 vC;
            varying vec2 vUV;
            uniform sampler2D uTex;
            uniform float uUseTexture;
            uniform int uMode;
            uniform float uUseColor;
            void main() {
                vec3 N = normalize(vN);
                if (uMode == 2) {
                    gl_FragColor = vec4(N * 0.5 + 0.5, 1.0);
                    return;
                }
                if (uMode == 4) {
                    gl_FragColor = vec4(0.25, 0.25, 0.30, 1.0);
                    return;
                }
                vec3 base = mix(vec3(0.66, 0.60, 0.92), vC, uUseColor);
                if (uMode == 0 && uUseTexture > 0.5) base = texture2D(uTex, vUV).rgb;
                if (uMode == 1) base = vec3(0.74, 0.70, 0.80);
                if (uMode == 3) base = vec3(0.70, 0.60, 1.0);
                vec3 L = normalize(vec3(0.5, 0.8, 0.6));
                float dif = max(dot(N, L), 0.0);
                float li = 0.38 + 0.62 * dif;
                if (uMode == 3) li = 1.0;
                gl_FragColor = vec4(base * li, 1.0);
            }
        """
    }
}

object Mat4 {
    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f,
    )

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0..3) for (c in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[r * 4 + k] * b[k * 4 + c]
            out[r * 4 + c] = s
        }
        return out
    }

    fun translation(x: Float, y: Float, z: Float): FloatArray {
        val m = identity(); m[3] = x; m[7] = y; m[11] = z; return m
    }

    fun rotX(deg: Float): FloatArray {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        val m = identity()
        m[5] = c; m[6] = -s; m[9] = s; m[10] = c
        return m
    }

    fun rotY(deg: Float): FloatArray {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        val m = identity()
        m[0] = c; m[2] = s; m[8] = -s; m[10] = c
        return m
    }

    fun perspective(fovDeg: Double, aspect: Double, near: Double, far: Double): FloatArray {
        val f = 1.0 / tan(fovDeg * PI / 360.0)
        val m = FloatArray(16)
        m[0] = (f / aspect).toFloat()
        m[5] = f.toFloat()
        m[10] = ((far + near) / (near - far)).toFloat()
        m[11] = ((2 * far * near) / (near - far)).toFloat()
        m[14] = -1f
        return m
    }
}
