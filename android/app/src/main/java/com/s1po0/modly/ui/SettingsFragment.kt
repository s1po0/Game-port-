package com.s1po0.modly.ui

import android.widget.ScrollView

import android.widget.ArrayAdapter

import android.widget.AdapterView

import android.widget.Spinner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.s1po0.modly.AppState
import com.s1po0.modly.ModlyApplication
import com.s1po0.modly.ModlyPrefs
import com.s1po0.modly.R
import com.s1po0.modly.net.HfSpaceApi
import com.s1po0.modly.net.ModlyApi
import com.s1po0.modly.util.Storage
import java.util.concurrent.Executors

/** One-shot flag: when set, Settings scrolls to and focuses the HF token field. */
object SettingsFocus {
    var tokenOnNextShow: Boolean = false
}

class SettingsFragment : Fragment() {

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var urlEdit: EditText
    private lateinit var collectionEdit: EditText
    private lateinit var autoRotateSwitch: Switch
    private lateinit var testResult: TextView
    private lateinit var storageInfo: TextView
    private lateinit var aboutText: TextView
    private lateinit var crashText: TextView
    private lateinit var hfTokenEdit: EditText
    private lateinit var hfSpaceEdit: EditText
    private lateinit var hfResult: TextView
    private var scrollView: ScrollView? = null
    private lateinit var cloudModelSpinner: Spinner
    private var currentCloudModel: String = "hunyuan21"
    private var cloudModelReady: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        val prefs = ModlyPrefs(ctx)

        urlEdit = view.findViewById(R.id.settings_backend_url)
        collectionEdit = view.findViewById(R.id.settings_collection)
        autoRotateSwitch = view.findViewById(R.id.settings_autorotate)
        testResult = view.findViewById(R.id.settings_test_result)
        storageInfo = view.findViewById(R.id.settings_storage_info)
        crashText = view.findViewById(R.id.settings_crash_text)
        hfTokenEdit = view.findViewById(R.id.settings_hf_token)
        hfSpaceEdit = view.findViewById(R.id.settings_hf_space)
        hfResult = view.findViewById(R.id.settings_hf_result)
        scrollView = view as? ScrollView
        cloudModelSpinner = view.findViewById(R.id.settings_cloud_model)
        hfTokenEdit.setText(prefs.hfToken)
        currentCloudModel = when (prefs.cloudModel) {
            "trellis2" -> "trellis2"
            "sf3d" -> "sf3d"
            "hunyuan21" -> "hunyuan21"
            "triposg" -> "triposg"
            else -> "trellis1"
        }
        hfSpaceEdit.setText(storedSpaceUrl(prefs, currentCloudModel))
        cloudModelSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "TRELLIS.2 — strongest detail + color",
                "TRELLIS — most detailed free (no setup needed)",
                "TripoSG — very detailed shape + texture",
                "SF3D — colored, fast (less detail)",
                "Hunyuan3D 2.1 — most detailed shape, no color",
            ),
        )
        cloudModelSpinner.setSelection(
            when (currentCloudModel) {
                "trellis2" -> 0
                "triposg" -> 2
                "sf3d" -> 3
                "hunyuan21" -> 4
                else -> 1
            },
        )
        cloudModelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!cloudModelReady) return
                val next = when (pos) {
                    0 -> "trellis2"
                    2 -> "triposg"
                    3 -> "sf3d"
                    4 -> "hunyuan21"
                    else -> "trellis1"
                }
                if (next == currentCloudModel) return
                // Keep whatever URL the user typed for the previous model.
                saveSpaceUrlFor(prefs, currentCloudModel, hfSpaceEdit.text.toString().trim())
                currentCloudModel = next
                hfSpaceEdit.setText(storedSpaceUrl(prefs, next))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        cloudModelReady = true
        aboutText = view.findViewById(R.id.settings_about_text)

        urlEdit.setText(prefs.backendUrl)
        collectionEdit.setText(prefs.defaultCollection)
        autoRotateSwitch.isChecked = prefs.autoRotate
        autoRotateSwitch.setOnCheckedChangeListener { _, checked -> prefs.autoRotate = checked }

        val version = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
        aboutText.text = """
            Modly Android v$version — an Android port of the desktop Modly app.

            Upstream: Lightning Pixel's Modly (MIT) — github.com/lightningpixel/modly
            This port: Kotlin + OpenGL ES viewer + Modly FastAPI client.

            AI image-to-3D models (Hunyuan3D, TripoSG, Trellis…) run on a PC GPU through the Modly backend; phones have no CUDA stack for those weights, so this app is the full controller + viewer + mesh editor, plus offline image tools and reliefs.
            """.trimIndent()

        view.findViewById<View>(R.id.settings_btn_save).setOnClickListener {
            prefs.backendUrl = urlEdit.text.toString()
            prefs.hfToken = hfTokenEdit.text.toString().trim()
            prefs.cloudModel = cloudModelValue()
            saveSpaceUrlFor(prefs, cloudModelValue(), hfSpaceEdit.text.toString().trim())
            prefs.defaultCollection = collectionEdit.text.toString().ifBlank { "Default" }
            urlEdit.setText(prefs.backendUrl)
            collectionEdit.setText(prefs.defaultCollection)
            testResult.text = if (prefs.backendUrl.isBlank()) {
                "Saved (no backend URL — offline mode)."
            } else {
                "Saved. Tap “Test connection” to verify."
            }
            ctx.toast("Settings saved")
        }
        view.findViewById<View>(R.id.settings_btn_test).setOnClickListener { testConnection() }
        view.findViewById<View>(R.id.settings_btn_howto).setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Connect your PC backend")
                .setMessage(BackendHelp.HOW_TO_CONNECT)
                .setPositiveButton("Close", null)
                .show()
        }
        view.findViewById<View>(R.id.settings_btn_clear).setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Clear app storage?")
                .setMessage("Deletes all meshes and images stored inside Modly Android on this phone. Files you exported elsewhere are not affected.")
                .setPositiveButton("Clear") { _, _ ->
                    AppState.selectedImageFile = null
                    AppState.clearStudio()
                    Storage.clearAll(ctx)
                    refreshStorageInfo()
                    ctx.toast("Cleared")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        view.findViewById<View>(R.id.settings_btn_crash_copy).setOnClickListener {
            val log = readCrashLog()
            if (log == null) {
                ctx.toast("No crash log recorded")
            } else {
                try {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Modly crash log", log))
                    ctx.toast("Crash log copied — paste it to the developer", long = true)
                } catch (e: Throwable) {
                    ctx.toast("Copy failed: ${e.message}", long = true)
                }
            }
        }
        view.findViewById<View>(R.id.settings_btn_crash_share).setOnClickListener {
            val log = readCrashLog()
            if (log == null) {
                ctx.toast("No crash log recorded")
            } else {
                try {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Modly Android crash log")
                        putExtra(Intent.EXTRA_TEXT, log)
                    }
                    startActivity(Intent.createChooser(intent, "Share crash log"))
                } catch (e: Throwable) {
                    ctx.toast("Share failed: ${e.message}", long = true)
                }
            }
        }
        view.findViewById<View>(R.id.settings_btn_crash_clear).setOnClickListener {
            try {
                ModlyApplication.latestCrashFile(ctx)?.delete()
                ModlyApplication.crashLogDir(ctx).listFiles()?.forEach { it.delete() }
            } catch (_: Throwable) {
            }
            prefs.lastCrashSummary = null
            prefs.lastCrashTime = null
            refreshCrashInfo()
            ctx.toast("Crash log cleared")
        }
        view.findViewById<View>(R.id.settings_btn_hf_save).setOnClickListener {
            prefs.hfToken = hfTokenEdit.text.toString().trim()
            prefs.cloudModel = cloudModelValue()
            saveSpaceUrlFor(prefs, cloudModelValue(), hfSpaceEdit.text.toString().trim())
            hfSpaceEdit.setText(storedSpaceUrl(prefs, cloudModelValue()))
            hfResult.text = if (prefs.hfToken.isBlank()) {
                "Saved (no token yet — cloud will try anonymous geometry-only mode)."
            } else {
                "Saved. In Generate, choose Engine = Cloud. Tap Test cloud to verify."
            }
            ctx.toast("Cloud settings saved")
            // Immediately verify so the user sees the token was accepted.
            view.findViewById<View>(R.id.settings_btn_hf_test).performClick()
        }
        view.findViewById<View>(R.id.settings_btn_hf_tokens).setOnClickListener {
            openUrl("https://huggingface.co/settings/tokens")
        }
        view.findViewById<View>(R.id.settings_btn_hf_test).setOnClickListener {
            val space = hfSpaceEdit.text.toString().trim().ifBlank { HfSpaceApi.DEFAULT_SPACE_URL }
            val token = hfTokenEdit.text.toString().trim()
            hfResult.text = "Testing cloud Space at $space … (it may take a minute to wake up)"
            executor.execute {
                try {
                    val cm = when (cloudModelValue()) {
                        "trellis1" -> HfSpaceApi.CloudModel.TRELLIS1
                        "trellis2" -> HfSpaceApi.CloudModel.TRELLIS2
                        "sf3d" -> HfSpaceApi.CloudModel.SF3D
                        "triposg" -> HfSpaceApi.CloudModel.TRIPOSG
                        else -> HfSpaceApi.CloudModel.HUNYUAN21
                    }
                    val endpoints = HfSpaceApi(space, token.ifBlank { null }, cm).probe()
                    val ok = endpoints.contains("generation_all") || endpoints.contains("shape_generation") || cm != HfSpaceApi.CloudModel.HUNYUAN21
                    runOnView {
                        hfResult.text = if (ok) {
                            if (endpoints.isEmpty()) "✓ Cloud reachable (endpoint found)."
                            else "✓ Cloud reachable. Endpoints: ${endpoints.joinToString(", ")}"
                        } else {
                            "Cloud answered but no generation endpoint found. Endpoints: ${endpoints.joinToString(", ")}"
                        }
                    }
                } catch (e: Throwable) {
                    runOnView {
                        hfResult.text = "✗ Cloud test failed: ${e.message}\nCheck internet, or the Space may be asleep — try again in a minute."
                    }
                }
            }
        }
        view.findViewById<View>(R.id.settings_btn_upstream).setOnClickListener {
            openUrl("https://github.com/lightningpixel/modly")
        }
        view.findViewById<View>(R.id.settings_btn_thisrepo).setOnClickListener {
            openUrl("https://github.com/s1po0/Game-port-")
        }
        refreshStorageInfo()
        refreshCrashInfo()
    }

    private fun storedSpaceUrl(prefs: ModlyPrefs, model: String): String = when (model) {
        "trellis1" -> prefs.trellis1SpaceUrl
        "trellis2" -> prefs.trellisSpaceUrl
        "sf3d" -> prefs.sf3dSpaceUrl
        "triposg" -> prefs.triposgSpaceUrl
        else -> prefs.hfSpaceUrl
    }

    private fun saveSpaceUrlFor(prefs: ModlyPrefs, model: String, url: String) {
        when (model) {
            "trellis1" -> prefs.trellis1SpaceUrl = url
            "trellis2" -> prefs.trellisSpaceUrl = url
            "sf3d" -> prefs.sf3dSpaceUrl = url
            "triposg" -> prefs.triposgSpaceUrl = url
            else -> prefs.hfSpaceUrl = url
        }
    }

    private fun cloudModelValue(): String =
        if (::cloudModelSpinner.isInitialized) {
            when (cloudModelSpinner.selectedItemPosition) {
                0 -> "trellis2"
                2 -> "triposg"
                3 -> "sf3d"
                4 -> "hunyuan21"
                else -> "trellis1"
            }
        } else currentCloudModel

    override fun onPause() {
        super.onPause()
        // Auto-save cloud fields so a pasted token is never lost by
        // forgetting to tap Save.
        try {
            if (::hfTokenEdit.isInitialized && ::hfSpaceEdit.isInitialized) {
                val prefs = ModlyPrefs(requireContext())
                val model = cloudModelValue()
                prefs.cloudModel = model
                saveSpaceUrlFor(prefs, model, hfSpaceEdit.text.toString().trim())
                prefs.hfToken = hfTokenEdit.text.toString().trim()
            }
        } catch (_: Throwable) {
        }
    }

    private fun focusTokenField() {
        val edit = hfTokenEdit
        edit.post {
            scrollView?.smoothScrollTo(0, (edit.top - 48).coerceAtLeast(0))
            edit.requestFocus()
            val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(edit, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun onResume() {
        super.onResume()
        if (SettingsFocus.tokenOnNextShow) {
            SettingsFocus.tokenOnNextShow = false
            focusTokenField()
        }
        refreshStorageInfo()
        refreshCrashInfo()
    }

    private fun readCrashLog(): String? {
        val ctx = requireContext()
        return try {
            ModlyApplication.latestCrashFile(ctx)?.readText()
        } catch (_: Throwable) {
            null
        }
    }

    private fun refreshCrashInfo() {
        if (!::crashText.isInitialized) return
        val ctx = requireContext()
        val prefs = ModlyPrefs(ctx)
        val summary = prefs.lastCrashSummary
        val log = readCrashLog()
        crashText.text = when {
            log != null -> (summary ?: "Crash recorded") + "\n\n" + log.take(2500)
            summary != null -> summary
            else -> "No crash recorded. If the app ever stops, the error will appear here — tap Copy/Share and send it to the developer."
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun testConnection() {
        val ctx = requireContext()
        // Save first so the test uses exactly what the user typed.
        ModlyPrefs(ctx).backendUrl = urlEdit.text.toString()
        val url = urlEdit.text.toString().trim().trimEnd('/')
        if (url.isBlank()) {
            testResult.text = "Enter a backend URL first, e.g. http://192.168.1.20:8765"
            return
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            testResult.text = "URL must start with http:// (e.g. http://192.168.1.20:8765)"
            return
        }
        testResult.text = "Testing $url …"
        executor.execute {
            val api = ModlyApi(url)
            val ok = api.health()
            var detail = ""
            if (ok) {
                detail = try {
                    val models = api.allModels()
                    val downloaded = models.count { it.downloaded }
                    "Found ${models.size} model(s), $downloaded downloaded."
                } catch (e: Exception) {
                    "Backend answered, but model list failed: ${e.message}"
                }
            }
            runOnView {
                testResult.text = if (ok) {
                    "✓ Connected to Modly backend at $url\n$detail"
                } else {
                    "✗ Not reachable as Modly at $url\n" +
                        "Check: PC backend running with --host 0.0.0.0 --port 8765, same Wi-Fi, " +
                        "correct LAN IP, firewall allows port 8765."
                }
            }
        }
    }

    private fun refreshStorageInfo() {
        if (!::storageInfo.isInitialized) return
        val ctx = requireContext()
        try {
            val meshes = Storage.listMeshFiles(ctx)
            val used = Storage.formatBytes(Storage.usedBytes(ctx))
            storageInfo.text = "${meshes.size} mesh file(s) · $used used in app storage"
        } catch (_: Exception) {
            storageInfo.text = ""
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            requireContext().toast("No browser available: ${e.message}", long = true)
        }
    }
}
