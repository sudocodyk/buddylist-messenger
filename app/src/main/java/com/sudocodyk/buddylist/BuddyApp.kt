package com.sudocodyk.buddylist

import android.app.Activity
import android.app.Application
import android.os.Bundle

class BuddyApp : Application() {
    /** True while any activity is started (visible). Used to decide on sounds vs. notifications. */
    @Volatile
    var isForeground: Boolean = false
        private set

    /** Called when the app comes back to the foreground. */
    var onForeground: (() -> Unit)? = null

    private var started = 0

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                started++
                if (!isForeground) {
                    isForeground = true
                    onForeground?.invoke()
                }
            }
            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                isForeground = started > 0
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
