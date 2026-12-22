package com.nexora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.identity.ThemeMode
import com.nexora.ui.NexoraApp
import com.nexora.ui.theme.NexoraTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as NexoraApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val current = settings ?: return@setContent // Wait for disk so fields start correct.
            val dark = when (current.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            NexoraTheme(darkTheme = dark) {
                NexoraApp(app, current)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.link.setVisible(true)
        app.discovery.resume()
    }

    override fun onStop() {
        if (!isChangingConfigurations) app.discovery.pause()
        app.link.setVisible(false)
        super.onStop()
    }
}
