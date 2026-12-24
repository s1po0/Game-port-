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
    }
}
