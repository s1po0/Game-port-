package com.s1po0.modly

import android.content.Context
import android.content.SharedPreferences

/** Small SharedPreferences wrapper for user settings (backend URL, defaults). */
class ModlyPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("modly_prefs", Context.MODE_PRIVATE)

    var backendUrl: String
        get() = prefs.getString(KEY_BACKEND_URL, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_BACKEND_URL, value.trim().trimEnd('/')).apply() }

    var defaultCollection: String
        get() = prefs.getString(KEY_COLLECTION, "Default").orEmpty().ifBlank { "Default" }
        set(value) { prefs.edit().putString(KEY_COLLECTION, value.ifBlank { "Default" }).apply() }

    var autoRotate: Boolean
        get() = prefs.getBoolean(KEY_AUTOSPIN, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTOSPIN, value).apply() }

    var lastModelId: String?
        get() = prefs.getString(KEY_LAST_MODEL, null)
        set(value) { prefs.edit().putString(KEY_LAST_MODEL, value).apply() }

    var lastCrashSummary: String?
        get() = prefs.getString(KEY_CRASH_SUMMARY, null)
        set(value) { prefs.edit().putString(KEY_CRASH_SUMMARY, value).apply() }

    var lastCrashTime: String?
        get() = prefs.getString(KEY_CRASH_TIME, null)
        set(value) { prefs.edit().putString(KEY_CRASH_TIME, value).apply() }

    /** Free Hugging Face token for the cloud Space (stored only on this device). */
    var hfToken: String
        get() = prefs.getString(KEY_HF_TOKEN, "").orEmpty().trim()
        set(value) {
            // Synchronous commit() + strip ALL whitespace: a pasted token
            // with a stray space/newline must still count as present, and
            // the value must survive even if the app is killed right after.
            prefs.edit().putString(KEY_HF_TOKEN, value.replace(Regex("\\s"), "")).commit()
        }

    var hfSpaceUrl: String
        get() = prefs.getString(KEY_HF_SPACE, "").orEmpty()
            .ifBlank { "https://tencent-hunyuan3d-2-1.hf.space" }
        set(value) { prefs.edit().putString(KEY_HF_SPACE, value.trim()).apply() }

    /** Cloud model: "trellis2" (default — best quality with color, free token) or "hunyuan21" (works without a token). */
    var cloudModel: String
        get() = prefs.getString(KEY_CLOUD_MODEL, "trellis1") ?: "trellis1"
        set(value) { prefs.edit().putString(KEY_CLOUD_MODEL, value).apply() }

    var trellis1SpaceUrl: String
        get() = prefs.getString(KEY_TRELLIS1_SPACE, "").orEmpty()
            .ifBlank { "https://trellis-community-trellis.hf.space" }
        set(value) { prefs.edit().putString(KEY_TRELLIS1_SPACE, value.trim()).apply() }

    var trellisSpaceUrl: String
        get() = prefs.getString(KEY_TRELLIS_SPACE, "").orEmpty()
            .ifBlank { "https://microsoft-trellis-2.hf.space" }
        set(value) { prefs.edit().putString(KEY_TRELLIS_SPACE, value.trim()).apply() }

    var sf3dSpaceUrl: String
        get() = prefs.getString(KEY_SF3D_SPACE, "").orEmpty()
            .ifBlank { "https://stabilityai-stable-fast-3d.hf.space" }
        set(value) { prefs.edit().putString(KEY_SF3D_SPACE, value.trim()).apply() }

    var triposgSpaceUrl: String
        get() = prefs.getString(KEY_TRIPOSG_SPACE, "").orEmpty()
            .ifBlank { "https://vast-ai-triposg.hf.space" }
        set(value) { prefs.edit().putString(KEY_TRIPOSG_SPACE, value.trim()).apply() }

    /** Space URL for the currently selected cloud model. */
    val effectiveCloudSpaceUrl: String
        get() = when (cloudModel) {
            "trellis1" -> trellis1SpaceUrl
            "trellis2" -> trellisSpaceUrl
            "sf3d" -> sf3dSpaceUrl
            "triposg" -> triposgSpaceUrl
            else -> hfSpaceUrl
        }

    /** Quality mode for cloud generation: "high" (default, most detail) or "normal" (faster). */
    var qualityMode: String
        get() = prefs.getString(KEY_QUALITY, "high") ?: "high"
        set(value) { prefs.edit().putString(KEY_QUALITY, value).apply() }

    /** Generate engine: "cloud" (default — free, works on the phone), "pc" or "relief". */
    var engine: String
        get() = prefs.getString(KEY_ENGINE, "cloud") ?: "cloud"
        set(value) { prefs.edit().putString(KEY_ENGINE, value).apply() }

    var lastRemesh: String
        get() = prefs.getString(KEY_REMESH, "quad") ?: "quad"
        set(value) { prefs.edit().putString(KEY_REMESH, value).apply() }

    companion object {
        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_COLLECTION = "default_collection"
        private const val KEY_AUTOSPIN = "viewer_autorotate"
        private const val KEY_LAST_MODEL = "last_model_id"
        private const val KEY_REMESH = "last_remesh"
        private const val KEY_CRASH_SUMMARY = "last_crash_summary"
        private const val KEY_CRASH_TIME = "last_crash_time"
        private const val KEY_HF_TOKEN = "hf_token"
        private const val KEY_HF_SPACE = "hf_space_url"
        private const val KEY_ENGINE = "generate_engine"
        private const val KEY_QUALITY = "quality_mode"
        private const val KEY_CLOUD_MODEL = "cloud_model"
        private const val KEY_TRELLIS_SPACE = "trellis_space_url"
        private const val KEY_TRELLIS1_SPACE = "trellis1_space_url"
        private const val KEY_SF3D_SPACE = "sf3d_space_url"
        private const val KEY_TRIPOSG_SPACE = "triposg_space_url"
    }
}
