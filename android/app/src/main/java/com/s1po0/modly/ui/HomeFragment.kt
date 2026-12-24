package com.s1po0.modly.ui

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.s1po0.modly.MainActivity
import com.s1po0.modly.ModlyPrefs
import com.s1po0.modly.R
import com.s1po0.modly.net.ModlyApi
import com.s1po0.modly.util.Storage
import java.util.concurrent.Executors

class HomeFragment : Fragment() {

    private val meshActions = MeshActions(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        meshActions.register()
    }
    private val executor = Executors.newSingleThreadExecutor()
    private var statusText: TextView? = null
    private var hintText: TextView? = null
    private var recentsBox: LinearLayout? = null
    private var recentsEmpty: TextView? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        statusText = view.findViewById(R.id.home_backend_status)
        hintText = view.findViewById(R.id.home_backend_hint)
        recentsBox = view.findViewById(R.id.home_recents)
        recentsEmpty = view.findViewById(R.id.home_recents_empty)

        view.findViewById<View>(R.id.home_btn_generate).setOnClickListener {
            (activity as? MainActivity)?.showPage(MainActivity.PAGE_GENERATE)
        }
        view.findViewById<View>(R.id.home_btn_studio).setOnClickListener {
            (activity as? MainActivity)?.showStudio()
        }
        view.findViewById<View>(R.id.home_btn_import).setOnClickListener {
            meshActions.launchImport()
        }
        view.findViewById<View>(R.id.home_btn_sample).setOnClickListener {
            meshActions.openSample()
        }
        view.findViewById<View>(R.id.home_skill_photo).setOnClickListener {
            (activity as? MainActivity)?.showPage(MainActivity.PAGE_GENERATE)
        }
        view.findViewById<View>(R.id.home_skill_relief).setOnClickListener {
            (activity as? MainActivity)?.showPage(MainActivity.PAGE_GENERATE)
        }
        view.findViewById<View>(R.id.home_skill_view).setOnClickListener {
            (activity as? MainActivity)?.showPage(MainActivity.PAGE_LIBRARY)
        }
        view.findViewById<View>(R.id.home_skill_import).setOnClickListener {
            meshActions.launchImport()
        }
        // Card tap goes to Settings (where the backend URL lives).
        view.findViewById<View>(R.id.home_backend_card).setOnClickListener {
            (activity as? MainActivity)?.showPage(MainActivity.PAGE_SETTINGS)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshBackendStatus()
        refreshRecents()
    }

    override fun onDestroy() {
        meshActions.shutdown()
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun refreshBackendStatus() {
        val ctx = requireContext()
        val prefs = ModlyPrefs(ctx)
        val url = prefs.backendUrl
        if (url.isBlank()) {
            statusText?.text = "Not configured — this phone works offline for viewing, image editing and reliefs."
            hintText?.text = "Tap to add your PC backend address in Settings."
            return
        }
        statusText?.text = "Checking $url …"
        hintText?.text = ""
        executor.execute {
            val api = ModlyApi(url)
            val ok = api.health()
            var runsText = ""
            if (ok) {
                try {
                    val runs = api.recentRuns(4)
                    if (runs.isNotEmpty()) {
                        runsText = runs.joinToString("\n") { run ->
                            val label = run.workflowName ?: run.modelId ?: run.kind
                            "• $label — ${run.status}"
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            val finalRuns = runsText
            runOnView {
                if (ok) {
                    statusText?.text = "Connected to Modly backend at $url"
                    hintText?.text = if (finalRuns.isNotBlank()) {
                        "Recent backend runs:\n$finalRuns"
                    } else {
                        "AI generation is available on the Generate page."
                    }
                } else {
                    statusText?.text = "Backend unreachable at $url"
                    hintText?.text = "Is Modly running on the PC with --host 0.0.0.0? Tap for help."
                }
            }
        }
    }

    private fun refreshRecents() {
        val ctx = requireContext()
        val files = try {
            Storage.listMeshFiles(ctx).take(6)
        } catch (_: Throwable) {
            emptyList()
        }
        val box = recentsBox ?: return
        box.removeAllViews()
        recentsEmpty?.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
        for (file in files) {
            val row = LayoutInflater.from(ctx).inflate(R.layout.item_library_mesh, box, false)
            row.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, 16) }
            val thumb = row.findViewById<ImageView>(R.id.item_thumb)
            val thumbFile = Storage.thumbFileFor(ctx, file)
            val bmp = thumbFile?.let { decodeSmall(it) }
            if (bmp != null) thumb.setImageBitmap(bmp) else thumb.setImageResource(R.drawable.ic_cube)
            row.findViewById<TextView>(R.id.item_name).text = file.name
            row.findViewById<TextView>(R.id.item_meta).text =
                "${file.extension.uppercase()} · ${Storage.formatBytes(file.length())} · ${Storage.formatDate(file.lastModified())}"
            row.setOnClickListener { meshActions.openMesh(file) }
            box.addView(row)
        }
    }

    private fun decodeSmall(file: java.io.File): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 320 || bounds.outHeight / sample > 320) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }
}
