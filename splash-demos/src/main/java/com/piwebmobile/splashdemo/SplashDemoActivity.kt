/**
 * Standalone entry activity for the 5 Pi-Web Mobile splash screen demos.
 *
 * Each product flavor (`demo1`..`demo5`) sets [BuildConfig.DEMO_ID] and installs as its own
 * independent APK (`com.piwebmobile.splashdemo.demo1`..`demo5`) so all 5 designs can be
 * installed side-by-side on the same device. Tapping anywhere replays the boot animation.
 */
package com.piwebmobile.splashdemo

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.piwebmobile.splashdemo.demos.Demo1SwissMinimal
import com.piwebmobile.splashdemo.demos.Demo2MonochromeTerminal
import com.piwebmobile.splashdemo.demos.Demo3KineticPaper
import com.piwebmobile.splashdemo.demos.Demo4PineAurora
import com.piwebmobile.splashdemo.demos.Demo5BlueprintMatrix

class SplashDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val isLightDemo = BuildConfig.DEMO_ID == 1 || BuildConfig.DEMO_ID == 3
        val barStyle = if (isLightDemo) {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
        hideStatusBar(isLightDemo)

        setContent {
            var replaySeed by remember { mutableIntStateOf(0) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { replaySeed++ },
                        )
                    },
            ) {
                key(replaySeed) {
                    when (BuildConfig.DEMO_ID) {
                        1 -> Demo1SwissMinimal()
                        2 -> Demo2MonochromeTerminal()
                        3 -> Demo3KineticPaper()
                        4 -> Demo4PineAurora()
                        else -> Demo5BlueprintMatrix()
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            val isLightDemo = BuildConfig.DEMO_ID == 1 || BuildConfig.DEMO_ID == 3
            hideStatusBar(isLightDemo)
        }
    }

    private fun hideStatusBar(isLight: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = isLight
        controller.isAppearanceLightNavigationBars = isLight
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }
}
