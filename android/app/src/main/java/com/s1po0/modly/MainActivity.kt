package com.s1po0.modly

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.s1po0.modly.ui.GenerateFragment
import com.s1po0.modly.ui.HomeFragment
import com.s1po0.modly.ui.ImageStudioFragment
import com.s1po0.modly.ui.LibraryFragment
import com.s1po0.modly.ui.ModelsFragment
import com.s1po0.modly.ui.SettingsFragment

/**
 * Single-activity shell. The five bottom-nav pages mirror the desktop
 * sidebar (Home / Generate / Library / Models(Extensions) / Settings);
 * Image Studio (a desktop sidebar page) opens over Generate, like a
 * sub-page, because its job is preparing a generation input.
 *
 * Navigation is defensive (v0.1.1): programmatic tab sync is guarded
 * against re-entrancy and transactions fall back to
 * commitAllowingStateLoss(), so a tap can never crash the shell with
 * "FragmentManager is already executing transactions" / state-loss errors.
 * Any other uncaught error is captured by [ModlyApplication].
 */
class MainActivity : AppCompatActivity() {

    private val fragments = HashMap<String, Fragment>()
    private var currentTag: String = PAGE_HOME
    private var syncingSelection: Boolean = false
    private lateinit var bottomNav: BottomNavigationView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bottomNav = findViewById(R.id.bottom_nav)
        bottomNav.setOnItemSelectedListener { item ->
            if (syncingSelection) return@setOnItemSelectedListener true
            val page = when (item.itemId) {
                R.id.nav_home -> PAGE_HOME
                R.id.nav_generate -> PAGE_GENERATE
                R.id.nav_library -> PAGE_LIBRARY
                R.id.nav_models -> PAGE_MODELS
                R.id.nav_settings -> PAGE_SETTINGS
                else -> PAGE_HOME
            }
            showPage(page)
            true
        }
        showPage(PAGE_HOME)
    }

    fun showPage(page: String) {
        // Already showing this page (transaction may still be queued): just
        // make sure the highlighted tab matches, then do nothing.
        val alreadyAttached = supportFragmentManager.findFragmentByTag(page) != null
        if (page == currentTag && alreadyAttached) {
            syncSelection(page)
            return
        }
        currentTag = page
        val fragment = fragments.getOrPut(page) {
            when (page) {
                PAGE_GENERATE -> GenerateFragment()
                PAGE_LIBRARY -> LibraryFragment()
                PAGE_MODELS -> ModelsFragment()
                PAGE_SETTINGS -> SettingsFragment()
                PAGE_STUDIO -> ImageStudioFragment()
                else -> HomeFragment()
            }
        }
        val tx: FragmentTransaction = supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment, page)
        try {
            tx.commit()
        } catch (_: IllegalStateException) {
            try {
                supportFragmentManager.beginTransaction()
                    .replace(R.id.fragment_container, fragment, page)
                    .commitAllowingStateLoss()
            } catch (_: Throwable) {
            }
        }
        syncSelection(page)
    }

    private fun syncSelection(page: String) {
        if (!::bottomNav.isInitialized || syncingSelection) return
        val navId = when (page) {
            PAGE_GENERATE, PAGE_STUDIO -> R.id.nav_generate
            PAGE_LIBRARY -> R.id.nav_library
            PAGE_MODELS -> R.id.nav_models
            PAGE_SETTINGS -> R.id.nav_settings
            else -> R.id.nav_home
        }
        if (bottomNav.selectedItemId != navId) {
            syncingSelection = true
            try {
                bottomNav.selectedItemId = navId
            } catch (_: Throwable) {
            } finally {
                syncingSelection = false
            }
        }
    }

    fun showStudio() = showPage(PAGE_STUDIO)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentTag == PAGE_STUDIO) {
            showPage(PAGE_GENERATE)
        } else if (currentTag != PAGE_HOME) {
            showPage(PAGE_HOME)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    companion object {
        const val PAGE_HOME = "home"
        const val PAGE_GENERATE = "generate"
        const val PAGE_LIBRARY = "library"
        const val PAGE_MODELS = "models"
        const val PAGE_SETTINGS = "settings"
        const val PAGE_STUDIO = "studio"
    }
}
