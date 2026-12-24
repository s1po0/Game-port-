package com.s1po0.modly

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Installs a global crash handler. On any uncaught error it saves the full
 * stack trace to files/crash_logs/latest.log (also readable later from
 * Settings → Last crash log) and opens [CrashActivity] with a short summary,
 * instead of silently vanishing. This makes field crashes diagnosable.
 */
class ModlyApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val summary = saveCrash(this, thread, error)
                if (!error.stackTraceToString().contains("CrashActivity")) {
                    try {
                        val intent = Intent(this, CrashActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            putExtra(CrashActivity.EXTRA_SUMMARY, summary)
                        }
                        startActivity(intent)
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    previous?.uncaughtException(thread, error)
                } catch (_: Throwable) {
                }
                Process.killProcess(Process.myPid())
            }
        }
    }

    companion object {
        fun crashLogDir(context: Context): File =
            File(context.filesDir, "crash_logs").apply { mkdirs() }

        fun latestCrashFile(context: Context): File? =
            File(crashLogDir(context), "latest.log").takeIf { it.exists() && it.length() > 0 }

        fun saveCrash(context: Context, thread: Thread, error: Throwable): String {
            val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val device = buildString {
                append("Modly Android ").append(BuildConfigVersion.NAME).append("\n")
                append("Time: ").append(whenText).append("\n")
                append("Thread: ").append(thread.name).append("\n")
                try {
                    append("Android: ").append(android.os.Build.VERSION.RELEASE)
                        .append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
                    append("Device: ").append(android.os.Build.MANUFACTURER)
                        .append(" ").append(android.os.Build.MODEL).append("\n")
                } catch (_: Throwable) {
                }
            }
            val full = device + "\n" + error.stackTraceToString()
            try {
                val dir = crashLogDir(context)
                File(dir, "latest.log").writeText(full)
                File(dir, "crash_${System.currentTimeMillis()}.log").writeText(full)
            } catch (_: Throwable) {
            }
            val summary = "${error.javaClass.simpleName}: ${error.message ?: "(no message)"}\n$whenText"
            try {
                context.getSharedPreferences("modly_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putString("last_crash_summary", summary)
                    .putString("last_crash_time", whenText)
                    .apply()
            } catch (_: Throwable) {
            }
            return summary
        }
    }

    private object BuildConfigVersion {
        const val NAME = "0.1.16"
    }
}
