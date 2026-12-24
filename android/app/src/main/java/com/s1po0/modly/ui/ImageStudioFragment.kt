package com.s1po0.modly.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.s1po0.modly.AppState
import com.s1po0.modly.MainActivity
import com.s1po0.modly.R
import com.s1po0.modly.util.ImageOps
import com.s1po0.modly.util.Storage
import java.io.File
import java.util.concurrent.Executors

/**
 * Image Studio (desktop parity): crop / rotate / flip / brightness / contrast /
 * grayscale / invert / background-to-white-or-transparent, with undo.
 * "BG removal" here is a near-white threshold — true AI background removal
 * stays a PC-backend op (docs in README).
 */
class ImageStudioFragment : Fragment() {

    private val executor = Executors.newSingleThreadExecutor()
    private val undoStack = ArrayDeque<Bitmap>()
    private lateinit var imageView: ImageView
    private lateinit var statusText: TextView

    private lateinit var pickLauncher: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null && isAdded) loadFromUri(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_image_studio, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        imageView = view.findViewById(R.id.studio_image)
        statusText = view.findViewById(R.id.studio_status)

        view.findViewById<View>(R.id.studio_btn_pick).setOnClickListener { pickLauncher.launch("image/*") }
        view.findViewById<View>(R.id.studio_btn_rotate).setOnClickListener { applyOp("Rotated 90°") { ImageOps.rotate90(it) } }
        view.findViewById<View>(R.id.studio_btn_flip_h).setOnClickListener { applyOp("Flipped horizontally") { ImageOps.flipH(it) } }
        view.findViewById<View>(R.id.studio_btn_flip_v).setOnClickListener { applyOp("Flipped vertically") { ImageOps.flipV(it) } }
        view.findViewById<View>(R.id.studio_btn_square).setOnClickListener { applyOp("Cropped 1:1") { ImageOps.centerCrop(it, 1f, 1f) } }
        view.findViewById<View>(R.id.studio_btn_45).setOnClickListener { applyOp("Cropped 4:5") { ImageOps.centerCrop(it, 4f, 5f) } }
        view.findViewById<View>(R.id.studio_btn_169).setOnClickListener { applyOp("Cropped 16:9") { ImageOps.centerCrop(it, 16f, 9f) } }
        view.findViewById<View>(R.id.studio_btn_brighten).setOnClickListener {
            applyOp("Brightened") { ImageOps.adjustBrightnessContrast(it, 28f, 1f) }
        }
        view.findViewById<View>(R.id.studio_btn_darken).setOnClickListener {
            applyOp("Darkened") { ImageOps.adjustBrightnessContrast(it, -28f, 1f) }
        }
        view.findViewById<View>(R.id.studio_btn_contrast).setOnClickListener {
            applyOp("Contrast increased") { ImageOps.adjustBrightnessContrast(it, 0f, 1.18f) }
        }
        view.findViewById<View>(R.id.studio_btn_gray).setOnClickListener { applyOp("Grayscale") { ImageOps.grayscale(it) } }
        view.findViewById<View>(R.id.studio_btn_invert).setOnClickListener { applyOp("Inverted") { ImageOps.invert(it) } }
        view.findViewById<View>(R.id.studio_btn_bg_white).setOnClickListener {
            applyOp("Background → white") { ImageOps.backgroundTo(it, toTransparent = false) }
        }
        view.findViewById<View>(R.id.studio_btn_bg_clear).setOnClickListener {
            applyOp("Background → transparent") { ImageOps.backgroundTo(it, toTransparent = true) }
        }
        view.findViewById<View>(R.id.studio_btn_undo).setOnClickListener { undo() }
        view.findViewById<View>(R.id.studio_btn_save).setOnClickListener { saveCopy(sendToGenerate = false) }
        view.findViewById<View>(R.id.studio_btn_send_generate).setOnClickListener { saveCopy(sendToGenerate = true) }

        val existing = AppState.studioBitmap
        if (existing != null && !existing.isRecycled) {
            imageView.setImageBitmap(existing)
            statusText.text = "Editing ${AppState.studioSourceName}. Use “Use in Generate” when ready."
        } else {
            val selected = AppState.selectedImageFile
            if (selected != null && selected.exists()) {
                loadFromFile(selected)
            } else {
                statusText.text = "Pick an image to start editing."
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun loadFromUri(uri: Uri) {
        val ctx = requireContext()
        AppState.studioSourceName = Storage.queryDisplayName(ctx, uri)
        executor.execute {
            try {
                val bmp = Storage.loadBitmapDownscaled(ctx, uri, maxDim = 2048)
                    ?: throw IllegalStateException("Could not decode image")
                runOnView { replaceBitmap(bmp, clearUndo = true); statusText.text = "Loaded ${AppState.studioSourceName} (${bmp.width}×${bmp.height})" }
            } catch (e: Throwable) {
                runOnView { statusText.text = "Load failed: ${e.message}" }
            }
        }
    }

    private fun loadFromFile(file: File) {
        AppState.studioSourceName = file.name
        executor.execute {
            try {
                val bmp = Storage.loadBitmapDownscaled(file, maxDim = 2048)
                    ?: throw IllegalStateException("Could not decode image")
                runOnView { replaceBitmap(bmp, clearUndo = true); statusText.text = "Loaded ${file.name} (${bmp.width}×${bmp.height})" }
            } catch (e: Throwable) {
                runOnView { statusText.text = "Load failed: ${e.message}" }
            }
        }
    }

    private fun replaceBitmap(bmp: Bitmap, clearUndo: Boolean) {
        AppState.studioBitmap?.let { old ->
            if (old !== bmp && !old.isRecycled) old.recycle()
        }
        if (clearUndo) {
            while (undoStack.isNotEmpty()) {
                val old = undoStack.removeLast()
                if (!old.isRecycled) old.recycle()
            }
        }
        AppState.studioBitmap = bmp
        imageView.setImageBitmap(bmp)
    }

    private fun applyOp(label: String, op: (Bitmap) -> Bitmap) {
        val current = AppState.studioBitmap
        if (current == null || current.isRecycled) {
            statusText.text = "Pick an image first."
            return
        }
        executor.execute {
            try {
                val next = op(current)
                runOnView {
                    // Push current onto undo (cap 5), then swap.
                    undoStack.addLast(current)
                    while (undoStack.size > 5) {
                        val old = undoStack.removeFirst()
                        if (old !== next && !old.isRecycled) old.recycle()
                    }
                    AppState.studioBitmap = next
                    imageView.setImageBitmap(next)
                    statusText.text = "$label · ${next.width}×${next.height}"
                }
            } catch (e: Throwable) {
                runOnView { statusText.text = "Operation failed: ${e.message}" }
            }
        }
    }

    private fun undo() {
        if (undoStack.isEmpty()) {
            statusText.text = "Nothing to undo."
            return
        }
        val prev = undoStack.removeLast()
        AppState.studioBitmap?.let { cur ->
            if (cur !== prev && !cur.isRecycled) cur.recycle()
        }
        AppState.studioBitmap = prev
        imageView.setImageBitmap(prev)
        statusText.text = "Undid last operation."
    }

    private fun saveCopy(sendToGenerate: Boolean) {
        val bmp = AppState.studioBitmap
        if (bmp == null || bmp.isRecycled) {
            statusText.text = "Nothing to save — pick an image first."
            return
        }
        val ctx = requireContext()
        val hasAlpha = bmp.hasAlpha()
        val ext = if (hasAlpha) "png" else "jpg"
        val format = if (hasAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val base = AppState.studioSourceName.substringBeforeLast('.', "image")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dest = File(Storage.imagesDir(ctx), "${base}_studio_${System.currentTimeMillis()}.$ext")
        executor.execute {
            try {
                Storage.saveBitmap(bmp, dest, format)
                AppState.selectedImageFile = dest
                runOnView {
                    statusText.text = "Saved ${dest.name} (${Storage.formatBytes(dest.length())})"
                    ctx.toast("Saved ${dest.name}")
                    if (sendToGenerate) {
                        (activity as? MainActivity)?.showPage(MainActivity.PAGE_GENERATE)
                    }
                }
            } catch (e: Throwable) {
                runOnView { statusText.text = "Save failed: ${e.message}" }
            }
        }
    }
}
