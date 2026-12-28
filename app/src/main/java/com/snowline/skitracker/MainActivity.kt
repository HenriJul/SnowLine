package com.snowline.skitracker

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.snowline.skitracker.service.TrackingForegroundService
import com.snowline.skitracker.service.TrackingStateBus
import com.snowline.skitracker.ui.SnowlineAppRoot
import com.snowline.skitracker.ui.theme.SnowlineTheme
import com.snowline.skitracker.ui.theme.resolveDarkTheme
import com.snowline.skitracker.util.AppLocaleHelper
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer
    private val pendingImportUri = MutableStateFlow<Uri?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleHelper.wrapContextForSavedLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appContainer = (application as SnowlineApp).container
        AppLocaleHelper.syncFromSystemIfNeeded(this, appContainer.preferencesStore)
        captureImportIntent(intent)

        setContent {
            val prefs by appContainer.preferencesStore.state.collectAsState()
            val isDark = resolveDarkTheme(prefs.themeMode)

            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
            }

            SnowlineTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColorEnabled
            ) {
                SnowlineAppRoot(
                    container = appContainer,
                    pendingImportUri = pendingImportUri,
                    onConsumeImportUri = { pendingImportUri.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureImportIntent(intent)
    }

    private fun captureImportIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { pendingImportUri.value = it }
        }
    }

    override fun onResume() {
        super.onResume()
        TrackingStateBus.screenVisible = true
    }

    override fun onPause() {
        super.onPause()
        TrackingStateBus.screenVisible = false
    }

    /**
     * Glove-friendly hardware shortcut: long-press Volume Down while actively tracking
     * toggles pause/resume without unlocking or tapping the wet touchscreen.
     */
    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            appContainer.preferencesStore.state.value.volumeButtonShortcut &&
            TrackingStateBus.state.value.isTracking
        ) {
            TrackingForegroundService.sendAction(this, TrackingForegroundService.ACTION_PAUSE_TOGGLE)
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            appContainer.preferencesStore.state.value.volumeButtonShortcut &&
            TrackingStateBus.state.value.isTracking
        ) {
            event?.startTracking()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
