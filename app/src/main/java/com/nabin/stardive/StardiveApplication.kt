package com.nabin.stardive

import android.app.Application
import com.nabin.stardive.shared.AccessibilityHealthStore

/**
 * Installs a crash recorder before anything else. The accessibility
 * service shares this process, so ANY uncaught crash (overlay, speech,
 * Firebase, agent loop) kills the bound service and Android marks it
 * "This service is malfunctioning" while the toggle stays ON. Recording
 * the crash to disk lets Doctor show the real cause next launch
 * instead of a mystery re-enable loop. The previous handler still runs,
 * so crash behaviour itself is unchanged.
 */
class StardiveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                AccessibilityHealthStore.recordCrash(
                    this, "uncaught on ${thread.name}", error)
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
