package com.s1po0.modly.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.s1po0.modly.ModlyPrefs
import com.s1po0.modly.R
import com.s1po0.modly.net.ModlyApi
import java.util.concurrent.Executors

/**
 * Models & Extensions page.
 * Connected: shows the PC backend's real registry (GET /model/all) with
 * downloaded/loaded/active state and a Switch (load) action.
 * Offline: shows the official Modly extension catalogue with GitHub links —
 * extensions/weights are installed on the PC, they cannot run inside the APK.
 */
class ModelsFragment : Fragment() {

    private val executor = Executors.newSingleThreadExecutor()
    private var container: LinearLayout? = null
    private var statusText: TextView? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_models, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        container = view.findViewById(R.id.models_container)
        statusText = view.findViewById(R.id.models_status)
        view.findViewById<View>(R.id.models_btn_refresh).setOnClickListener { refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        val ctx = requireContext()
        val url = ModlyPrefs(ctx).backendUrl
        val box = container ?: return
        box.removeAllViews()
        if (url.isBlank()) {
            statusText?.text = "Offline — showing the official Modly catalogue"
            showOfficialCatalogue()
            return
        }
        statusText?.text = "Loading models from $url …"
        executor.execute {
            try {
                val api = ModlyApi(url)
                if (!api.health()) throw IllegalStateException("Backend did not answer as Modly")
                val models = api.allModels()
                runOnView {
                    box.removeAllViews()
                    if (models.isEmpty()) {
                        statusText?.text = "Connected — no models registered on the PC"
                        val note = TextView(ctx).apply {
                            text = "Install a model extension in desktop Modly (Models → Install from GitHub), download its weights there, then refresh here."
                            setTextColor(resources.getColor(R.color.modly_text_dim, null))
                            setPadding(0, 16, 0, 16)
                        }
                        box.addView(note)
                        showOfficialCatalogue()
                    } else {
                        val downloadedCount = models.count { it.downloaded }
                        statusText?.text = "Connected · $downloadedCount downloaded · ${models.size} total"
                        models.forEach { model -> box.addView(modelCard(model, api)) }
                    }
                }
            } catch (e: Throwable) {
                runOnView {
                    statusText?.text = "Backend unreachable — showing the official catalogue"
                    box.removeAllViews()
                    val note = TextView(ctx).apply {
                        text = "Could not reach $url (${e.message}).\n\n"
                        setTextColor(resources.getColor(R.color.modly_text_dim, null))
                        setPadding(0, 12, 0, 8)
                    }
                    box.addView(note)
                    showOfficialCatalogue()
                }
            }
        }
    }

    private fun modelCard(
        model: ModlyApi.BackendModel,
        api: ModlyApi,
    ): View {
        val ctx = requireContext()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = resources.getDrawable(R.drawable.bg_card, null)
            setPadding(36, 28, 36, 28)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, 24) }
        }
        fun text(body: String, size: Float, bold: Boolean = false, dim: Boolean = false): TextView =
            TextView(ctx).apply {
                text = body
                textSize = size
                if (bold) {
                    try {
                        setTypeface(typeface ?: android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                    } catch (_: Throwable) {
                    }
                }
                setTextColor(
                    resources.getColor(
                        if (dim) R.color.modly_text_dim else R.color.modly_text, null,
                    ),
                )
                maxLines = if (size >= 17f) 2 else 6
                ellipsize = TextUtils.TruncateAt.END
            }

        card.addView(text(model.name.ifBlank { model.id }, 17f, bold = true))
        card.addView(text(model.id, 11f, dim = true))
        if (model.description.isNotBlank()) {
            val d = text(model.description, 13f, dim = true)
            d.setPadding(0, 10, 0, 0)
            card.addView(d)
        }
        val badges = buildString {
            append(if (model.downloaded) "✓ Downloaded" else "○ Not downloaded")
            if (model.loaded) append("  ·  Loaded")
            if (model.active) append("  ·  Active")
            if (model.version.isNotBlank()) append("  ·  v${model.version}")
            model.vramGb?.let { append("  ·  ~${"%.1f".format(it)} GB VRAM") }
        }
        val badgeView = text(badges, 12f)
        badgeView.setPadding(0, 12, 0, 0)
        card.addView(badgeView)
        if (model.hfRepo.isNotBlank()) {
            val hf = text("Hugging Face: ${model.hfRepo}", 11f, dim = true)
            hf.setPadding(0, 4, 0, 0)
            card.addView(hf)
        }

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 0)
        }
        if (model.downloaded && !model.active) {
            val switchBtn = Button(ctx)
            switchBtn.text = "Load / switch"
            switchBtn.setOnClickListener {
                switchBtn.text = "Loading…"
                switchBtn.isEnabled = false
                executor.execute {
                    try {
                        api.switchModel(model.id)
                        runOnView {
                            requireContext().toast("${model.name} is now active on the PC")
                            refresh()
                        }
                    } catch (e: Exception) {
                        runOnView {
                            switchBtn.isEnabled = true
                            switchBtn.text = "Load / switch"
                            requireContext().toast("Switch failed: ${e.message}", long = true)
                        }
                    }
                }
            }
            row.addView(switchBtn)
        }
        if (model.hfRepo.isNotBlank()) {
            val hfBtn = Button(ctx).apply {
                text = "Hugging Face"
                setOnClickListener {
                    openUrl("https://huggingface.co/${model.hfRepo}")
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(16, 0, 0, 0) }
            hfBtn.layoutParams = lp
            row.addView(hfBtn)
        }
        card.addView(row)
        return card
    }

    private fun showOfficialCatalogue() {
        val box = container ?: return
        val ctx = requireContext()
        OFFICIAL.forEach { (name, desc, url) ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = resources.getDrawable(R.drawable.bg_card, null)
                setPadding(36, 28, 36, 28)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { setMargins(0, 0, 0, 24) }
            }
            val title = TextView(ctx).apply {
                text = name
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(resources.getColor(R.color.modly_text, null))
            }
            card.addView(title)
            val body = TextView(ctx).apply {
                text = desc
                textSize = 13f
                setTextColor(resources.getColor(R.color.modly_text_dim, null))
                setPadding(0, 8, 0, 0)
            }
            card.addView(body)
            val btn = Button(ctx).apply {
                text = "Open on GitHub"
                setOnClickListener { openUrl(url) }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 14, 0, 0) }
            btn.layoutParams = lp
            card.addView(btn)
            box.addView(card)
        }
        val foot = TextView(ctx).apply {
            text = "Every model here is FREE — this app has no paid APIs. The Cloud Hunyuan3D 2.1 (top, default) runs on Hugging Face's free GPU and works right on your phone. " +
                "The others install in desktop Modly on your PC (Models → Install from GitHub, then download the weights), run on your PC GPU, and this app sends photos to them over your LAN."
            textSize = 12f
            setTextColor(resources.getColor(R.color.modly_text_dim, null))
            setPadding(0, 8, 0, 24)
        }
        box.addView(foot)
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            requireContext().toast("No browser available: ${e.message}", long = true)
        }
    }

    companion object {
        private val OFFICIAL = listOf(
            Triple(
                "Hunyuan3D 2.1 — Cloud · FREE · works on this phone (default)",
                "Tencent Hunyuan3D 2.1 on Hugging Face's free GPU Space — the default engine. Pick a photo in Generate and it runs right on your phone (internet + free HF token needed, no payment).",
                "https://huggingface.co/spaces/tencent/Hunyuan3D-2.1",
            ),
            Triple(
                "SF3D (built-in default) · FREE",
                "Fast image-to-3D model shipped with Modly. In the desktop app it is the default model_id.",
                "https://github.com/lightningpixel/modly",
            ),
            Triple(
                "Hunyuan3D 2 Mini · FREE",
                "Tencent Hunyuan3D 2 Mini — image to 3D mesh, runs on a desktop GPU.",
                "https://github.com/lightningpixel/modly-hunyuan3d-mini-extension",
            ),
            Triple(
                "Hunyuan3D 2 Mini Turbo · FREE",
                "Faster Turbo variant of Hunyuan3D 2 Mini.",
                "https://github.com/lightningpixel/modly-hunyuan3d-mini-turbo-extension",
            ),
            Triple(
                "Hunyuan3D 2 Mini Fast · FREE",
                "Fastest Mini variant for quick previews.",
                "https://github.com/lightningpixel/modly-hunyuan3d-mini-fast-extension",
            ),
            Triple(
                "TripoSG · FREE",
                "TripoSG image-to-3D generation extension.",
                "https://github.com/lightningpixel/modly-triposg-extension",
            ),
            Triple(
                "Trellis2 GGUF · FREE",
                "TRELLIS.2 via GGUF weights.",
                "https://github.com/lightningpixel/modly-trellis2-gguf-extension",
            ),
        )
    }
}
