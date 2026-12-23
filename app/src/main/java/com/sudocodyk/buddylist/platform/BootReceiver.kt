package com.sudocodyk.buddylist.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.data.SecureStore

/**
 * Restarts the background BlueBubbles connection after a phone reboot or app update
 * when Cody has saved credentials with auto-sign-on enabled.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) return

        val creds = runCatching { SecureStore(context).load() }.getOrNull() ?: return
        val url = BlueBubblesClient.normalizeUrl(creds.serverUrl) ?: return
        if (!creds.autoLogin || creds.password.isBlank()) return
        if (BlueBubblesClient.validate(url) != null) return

        BlueBubblesKeepAliveService.startFromBoot(context)
    }
}
