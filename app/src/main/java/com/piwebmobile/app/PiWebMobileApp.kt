/**
 * Application entry point for Pi-Web Mobile.
 *
 * Responsibilities:
 * - Initializes the process-wide [AppContainer] dependency graph.
 * - Forwards Android [onTrimMemory] pressure signals to [AppContainer.webTabManager]
 *   so inactive GeckoSessions are hibernated only under critical memory pressure.
 */
package com.piwebmobile.app

import android.app.Application

class PiWebMobileApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.webTabManager.onTrimMemory(level)
        }
    }
}
