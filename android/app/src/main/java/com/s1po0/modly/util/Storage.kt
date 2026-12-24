package com.s1po0.modly.util

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.s1po0.modly.mesh.MeshIO
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** App-private storage layout: meshes and images folders under filesDir. */
object Storage {

    fun meshesDir(context: Context): File = File(context.filesDir, "meshes").apply { mkdirs() }
    fun imagesDir(context: Context): File = File(context.filesDir, "images").apply { mkdirs() }
    fun cacheDir(context: Context): File = File(context.cacheDir, "modly").apply { mkdirs() }

    fun listMeshFiles(context: Context): List<File> {
        val root = meshesDir(context)
        if (!root.exists()) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in MeshIO.supportedExtensions }
            .sortedByDescending { it.lastModified() }
            .toList()
    }

    /** Thumbnail saved next to a generated mesh (source image), if any. */
    fun thumbFileFor(context: Context, meshFile: File): File? {
        val direct = File(imagesDir(context), meshFile.nameWithoutExtension + ".jpg")
        if (direct.exists()) return direct
        val png = File(imagesDir(context), meshFile.nameWithoutExtension + ".png")
        if (png.exists()) return png
        return null
    }

    fun queryDisplayName(context: Context, uri: Uri): String {
        var name: String? = null
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx)
            }
        } catch (_: Exception) {
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    fun copyUriToFile(context: Context, uri: Uri, dest: File): File {
        dest.parentFile?.mkdirs()
        val resolver: ContentResolver = context.contentResolver
        resolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
        } ?: throw IllegalStateException("Could not open selected file")
        return dest
    }

    fun saveBitmap(bitmap: Bitmap, dest: File, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG) {
        dest.parentFile?.mkdirs()
        dest.outputStream().use { out -> bitmap.compress(format, 92, out) }
    }

    /**
     * Decode an image file downscaled to at most [maxDim] px on its longest
     * side (keeps the phone from OOM-ing on 50 MP photos).
     */
    fun loadBitmapDownscaled(file: File, maxDim: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(boundsSize(bounds.outWidth, sample), boundsSize(bounds.outHeight, sample)) > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            scaleToMaxDim(bmp, maxDim, recycleSource = true)
        } catch (_: Throwable) {
            null
        }
    }

    fun loadBitmapDownscaled(context: Context, uri: Uri, maxDim: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(boundsSize(bounds.outWidth, sample), boundsSize(bounds.outHeight, sample)) > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = try {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            scaleToMaxDim(bmp, maxDim, recycleSource = true)
        } catch (_: Throwable) {
            null
        }
    }

    private fun boundsSize(size: Int, sample: Int): Int = size / sample

    fun scaleToMaxDim(bmp: Bitmap, maxDim: Int, recycleSource: Boolean): Bitmap {
        val w = bmp.width; val h = bmp.height
        val longest = max(w, h)
        if (longest <= maxDim) return bmp
        val scale = maxDim.toFloat() / longest.toFloat()
        val nw = (w * scale).toInt().coerceAtLeast(1)
        val nh = (h * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(bmp, nw, nh, true)
        if (recycleSource && out !== bmp) bmp.recycle()
        return out
    }

    /**
     * A JPEG copy of [srcFile] capped at 1536 px — what we upload to the backend
     * (the upstream desktop sends the original; phones benefit from the cap).
     */
    fun uploadCopy(context: Context, srcFile: File): File {
        val base = srcFile.nameWithoutExtension.ifBlank { "image" }
        val dest = File(cacheDir(context), "upload_${base}.jpg")
        val bmp = loadBitmapDownscaled(srcFile, maxDim = 1536) ?: return srcFile
        try {
            saveBitmap(bmp, dest, Bitmap.CompressFormat.JPEG)
        } finally {
            bmp.recycle()
        }
        return if (dest.exists() && dest.length() > 0) dest else srcFile
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.size - 1) { value /= 1024; unit++ }
        return String.format(Locale.US, "%.1f %s", value, units[max(0, unit)])
    }

    fun formatDate(mtimeMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(mtimeMs))

    /** Total bytes used by meshes + images (for Settings storage info). */
    fun usedBytes(context: Context): Long {
        var total = 0L
        meshesDir(context).walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        imagesDir(context).walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        return total
    }

    fun clearAll(context: Context) {
        meshesDir(context).deleteRecursively()
        imagesDir(context).deleteRecursively()
        meshesDir(context); imagesDir(context)
    }

    private fun max(a: Int, b: Int): Int = if (a >= b) a else b
}
