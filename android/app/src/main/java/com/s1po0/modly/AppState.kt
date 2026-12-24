package com.s1po0.modly

import android.graphics.Bitmap
import java.io.File

/**
 * Process-wide scratch state shared between fragments
 * (selected image for Generate, the bitmap being edited in Image Studio).
 * Deliberately tiny: real settings live in [ModlyPrefs], files in app storage.
 */
object AppState {
    var selectedImageFile: File? = null
    var studioBitmap: Bitmap? = null
    var studioSourceName: String = "image"

    fun clearStudio() {
        studioBitmap?.recycle()
        studioBitmap = null
    }
}
