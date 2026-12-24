package com.s1po0.modly.ui

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment

/** Post [block] to the fragment's view on the main thread, if still attached. */
fun Fragment.runOnView(block: () -> Unit) {
    val v = view ?: return
    v.post {
        if (isAdded && view != null) block()
    }
}

fun Context.toast(message: String, long: Boolean = false) {
    Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

fun Context.toast(@StringRes resId: Int, long: Boolean = false) {
    Toast.makeText(this, resId, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

/** How-to text shared by Generate errors and Settings. */
object BackendHelp {
    const val HOW_TO_CONNECT = """The AI models run on your PC GPU — the phone APK is the controller/viewer.

1) On your PC, clone Modly and install the backend:
     git clone https://github.com/lightningpixel/modly.git
     cd modly/api
     python -m venv .venv
     .venv\Scripts\activate        (Windows)
     pip install -r requirements.txt

2) Start the backend on your LAN (NOT only 127.0.0.1):
     uvicorn main:app --host 0.0.0.0 --port 8765

3) On this phone: Settings → Backend base URL →
     http://<your-PC-LAN-IP>:8765   (e.g. http://192.168.1.20:8765)
   Phone and PC must be on the same Wi-Fi. Tap "Test connection".

Model weights are downloaded/installed inside the desktop Modly app on the PC
(Models → Extensions). This Android app then lists the installed models,
sends the photo to /generate/from-image, polls progress, and downloads the
resulting .glb to view here.

Without a PC backend you can still: view/import GLB·OBJ·STL·PLY meshes,
edit images in Image Studio, use Smooth/Decimate/Export, and make an
on-device heightmap relief (offline, not AI)."""

    const val OFFICIAL_EXTENSIONS = """Official Modly extensions (installed on the PC):
• Hunyuan3D 2 Mini
• Hunyuan3D 2 Mini Turbo
• Hunyuan3D 2 Mini Fast
• TripoSG
• Trellis2 GGUF"""
}
