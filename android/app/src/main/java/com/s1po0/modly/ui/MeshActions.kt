package com.s1po0.modly.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.s1po0.modly.mesh.MeshGenerators
import com.s1po0.modly.mesh.MeshIO
import com.s1po0.modly.util.Storage
import com.s1po0.modly.viewer.ViewerActivity
import java.io.File
import java.util.concurrent.Executors

/**
 * Shared "import a mesh file" + "open the sample mesh" actions used by Home
 * and Library. Call [register] from the owning fragment's onCreate so the
 * activity-result contract is registered after attach, before STARTED.
 */
class MeshActions(private val fragment: Fragment) {

    private val executor = Executors.newSingleThreadExecutor()

    lateinit var importLauncher: ActivityResultLauncher<String>
        private set

    /** Must be called from the owning fragment's onCreate (before STARTED). */
    fun register() {
        importLauncher = fragment.registerForActivityResult(
            ActivityResultContracts.GetContent(),
        ) { uri: Uri? ->
            if (uri != null && fragment.isAdded) importFromUri(uri)
        }
    }

    fun launchImport() {
        try {
            importLauncher.launch("*/*")
        } catch (e: Throwable) {
            fragment.requireContext().toast("File picker failed: ${e.message}", long = true)
        }
    }

    fun openSample(onDone: (() -> Unit)? = null) {
        val ctx = fragment.requireContext()
        ctx.toast("Creating sample mesh…")
        executor.execute {
            try {
                val mesh = MeshGenerators.torusKnotSample()
                val file = File(Storage.meshesDir(ctx), "sample_torus_knot.glb")
                file.writeBytes(MeshIO.writeGlb(mesh))
                fragment.runOnView {
                    ctx.startActivity(ViewerActivity.intent(ctx, file))
                    onDone?.invoke()
                }
            } catch (e: Throwable) {
                fragment.runOnView { ctx.toast("Sample failed: ${e.message}", long = true) }
            }
        }
    }

    fun openMesh(file: File) {
        val ctx = fragment.requireContext()
        ctx.startActivity(ViewerActivity.intent(ctx, file))
    }

    private fun importFromUri(uri: Uri) {
        val ctx = fragment.requireContext()
        val displayName = Storage.queryDisplayName(ctx, uri)
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext !in MeshIO.supportedExtensions) {
            ctx.toast("Unsupported file '.$ext'. Use glb, gltf, obj, stl or ply.", long = true)
            return
        }
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(Storage.meshesDir(ctx), "imports").apply { mkdirs() }
        var dest = File(dir, safeName)
        if (dest.exists()) dest = File(dir, "${System.currentTimeMillis()}_$safeName")
        ctx.toast("Importing $displayName…")
        executor.execute {
            try {
                Storage.copyUriToFile(ctx, uri, dest)
                // Validate now so the Library never shows a broken file as "good".
                val mesh = MeshIO.load(dest)
                fragment.runOnView {
                    ctx.toast("Imported ${mesh.triangleCount} triangles")
                    ctx.startActivity(ViewerActivity.intent(ctx, dest))
                }
            } catch (e: Throwable) {
                dest.delete()
                fragment.runOnView { ctx.toast("Import failed: ${e.message}", long = true) }
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
    }
}
