/**
 * Single-activity host for Pi-Web Mobile.
 *
 * Lifecycle behavior:
 * - Requests `POST_NOTIFICATIONS` on Android 13+ (non-blocking).
 * - When Rootfs is already installed on cold start, pre-warms [GeckoRuntimeHolder] on the Main thread,
 *   starts [EngineService], and lands directly in [WorkspaceScreen]; otherwise opens [BootWizardScreen].
 * - Performs a silent persistent-root risk audit at startup ONLY if the user previously invoked Path B (`su`).
 */
package com.piwebmobile

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.piwebmobile.app.PiWebMobileApp
import com.piwebmobile.data.ScreenOrientationMode
import com.piwebmobile.engine.EngineService
import com.piwebmobile.ui.theme.PiWebMobileTheme
import com.piwebmobile.ui.wizard.BootWizardScreen
import com.piwebmobile.ui.workspace.WorkspaceScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Service runs regardless; notification visibility is optional on API 33+ */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        hideStatusBarForSeamlessFullscreen()
        requestNotificationPermissionIfNeeded()

        val container = (application as PiWebMobileApp).container
        val rootfsReadyOnBoot = container.rootfsManager.isInstalled()
        if (rootfsReadyOnBoot) {
            // Pre-initialize GeckoRuntime on Main thread while EngineService wakes up
            container.geckoRuntimeHolder.getOrCreateRuntime()
            EngineService.start(this)
        }

        // Apply persisted screen orientation lock mode immediately & react to setting changes
        lifecycleScope.launch {
            container.preferencesStore.settingsFlow
                .map { it.orientationMode }
                .distinctUntilChanged()
                .collect { mode ->
                    requestedOrientation = when (mode) {
                        ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        ScreenOrientationMode.FREE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }
        }

        // Silent persistent-root risk check on startup if user previously used Path B one-time su
        // (Path A users never invoke `su` at startup to avoid unexpected Root prompts).
        lifecycleScope.launch {
            val settings = container.preferencesStore.currentSettings()
            if (settings.hasEverUsedOneTimeSu) {
                container.keepAliveHelper.auditPersistentRootGrant()
            }
        }

        setContent {
            PiWebMobileTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var inWorkspace by rememberSaveable { mutableStateOf(rootfsReadyOnBoot) }
                    if (inWorkspace) {
                        WorkspaceScreen(container = container)
                    } else {
                        BootWizardScreen(
                            container = container,
                            onReadyContinue = {
                                container.geckoRuntimeHolder.getOrCreateRuntime()
                                inWorkspace = true
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideStatusBarForSeamlessFullscreen()
        }
    }

    private fun hideStatusBarForSeamlessFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
