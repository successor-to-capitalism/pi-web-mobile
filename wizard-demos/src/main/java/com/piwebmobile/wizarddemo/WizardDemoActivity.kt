/**
 * Standalone entry activity for the 5 geek-style Pi-Web Mobile initialization page demos.
 *
 * Each product flavor (`demo1`..`demo5`) sets [BuildConfig.DEMO_ID] and builds into its own
 * independent Debug APK (`com.piwebmobile.wizarddemo.demo1`..`demo5`) so all 5 designs can
 * be installed side-by-side without touching the main `:app` module.
 */
package com.piwebmobile.wizarddemo

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.piwebmobile.wizarddemo.demos.Demo1KernelTty
import com.piwebmobile.wizarddemo.demos.Demo2BlueprintCad
import com.piwebmobile.wizarddemo.demos.Demo3HardwareDeck
import com.piwebmobile.wizarddemo.demos.Demo4AmberHud
import com.piwebmobile.wizarddemo.demos.Demo5BrutalistMatrix

class WizardDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val barStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
        hideStatusBar()

        setContent {
            val controller = rememberWizardDemoController()
            Surface(modifier = Modifier.fillMaxSize()) {
                when (BuildConfig.DEMO_ID) {
                    1 -> Demo1KernelTty(controller = controller)
                    2 -> Demo2BlueprintCad(controller = controller)
                    3 -> Demo3HardwareDeck(controller = controller)
                    4 -> Demo4AmberHud(controller = controller)
                    else -> Demo5BrutalistMatrix(controller = controller)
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
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }
}
