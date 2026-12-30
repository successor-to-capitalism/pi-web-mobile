/**
 * System broadcast receiver for `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
 * Automatically starts [EngineService] after device reboot when enabled in [PreferencesStore]
 * and Rootfs is already installed.
 */
package com.piwebmobile.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.piwebmobile.app.PiWebMobileApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext as? PiWebMobileApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.container.preferencesStore.currentSettings()
                if (settings.autoStartOnBoot && app.container.rootfsManager.isInstalled()) {
                    EngineService.start(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
