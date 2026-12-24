package com.s1po0.modly

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * Shown after a crash (see [ModlyApplication]). Deliberately built with plain
 * programmatic views so it cannot itself fail on layout/resource problems.
 * Offers: copy/share the full stack trace (send it to the developer), retry
 * the app, or close.
 */
class CrashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val summary = intent.getStringExtra(EXTRA_SUMMARY)
            ?: getSharedPreferences("modly_prefs", MODE_PRIVATE)
                .getString("last_crash_summary", "Unknown error") ?: "Unknown error"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            setBackgroundColor(0xFF111113.toInt())
        }
        val title = TextView(this).apply {
            text = "Modly stopped working"
            textSize = 22f
            setTextColor(0xFFF4F4F5.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(title)

        val body = TextView(this).apply {
            text = "An error happened. Nothing is wrong with your files — the log below will help fix the bug. Please copy or share it to the developer.\n\n$summary"
            textSize = 14f
            setTextColor(0xFFA1A1AA.toInt())
            setPadding(0, 24, 0, 24)
        }
        root.addView(body)

        fun button(label: String, action: () -> Unit): Button {
            val b = Button(this)
            b.text = label
            b.setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, 0, 0, 20) }
            b.layoutParams = lp
            root.addView(b)
            return b
        }

        button("📋  Copy crash log") { copyLog() }
        button("↗  Share crash log") { shareLog() }
        button("▶  Open Modly again") {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                },
            )
            finish()
        }
        button("Close") { finishAffinity(); android.os.Process.killProcess(android.os.Process.myPid()) }

        val last = ModlyApplication.latestCrashFile(this)
        val logView = TextView(this).apply {
            textSize = 10f
            setTextColor(0xFF71717A.toInt())
            text = try {
                last?.readText()?.take(6000) ?: "No saved log found."
            } catch (e: Exception) {
                "Could not read log: ${e.message}"
            }
        }
        val scroll = ScrollView(this)
        scroll.addView(logView)
        root.addView(scroll)

        setContentView(scroll.parent?.let { root } ?: root)
    }

    private fun fullLog(): String {
        val file = ModlyApplication.latestCrashFile(this)
        return try {
            file?.readText() ?: "No crash log saved."
        } catch (e: Exception) {
            "Could not read crash log: ${e.message}"
        }
    }

    private fun copyLog() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Modly crash log", fullLog()))
            Toast.makeText(this, "Crash log copied — paste it to the developer", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Copy failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareLog() {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Modly Android crash log")
                putExtra(Intent.EXTRA_TEXT, fullLog())
            }
            startActivity(Intent.createChooser(intent, "Share crash log"))
        } catch (e: Exception) {
            Toast.makeText(this, "Share failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_SUMMARY = "extra_crash_summary"
    }
}
