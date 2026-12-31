/**
 * Standalone entry activity for the 5 Swiss-minimal Pi-Web Mobile splash screen demos.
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
import com.piwebmobile.splashdemo.demos.Demo2SwissGrid
import com.piwebmobile.splashdemo.demos.Demo3SwissCompass
import com.piwebmobile.splashdemo.demos.Demo4SwissSplit
import com.piwebmobile.splashdemo.demos.Demo5SwissWave

class SplashDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val barStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
        hideStatusBar()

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
                        2 -> Demo2SwissGrid()
                        3 -> Demo3SwissCompass()
                        4 -> Demo4SwissSplit()
                        else -> Demo5SwissWave()
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideStatusBar()
        }
    }

    private fun hideStatusBar() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }
}
