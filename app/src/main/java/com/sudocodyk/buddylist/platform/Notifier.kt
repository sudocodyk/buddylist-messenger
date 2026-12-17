package com.sudocodyk.buddylist.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sudocodyk.buddylist.MainActivity
import com.sudocodyk.buddylist.R

class Notifier(private val context: Context) {
    companion object {
        const val CHANNEL = "instant_messages"
        const val EXTRA_CHAT = "chatGuid"
        /** Unified conversation key (address key or "bb:<guid>"), used for SMS notifications. */
        const val EXTRA_CONVO = "conversationKey"
    }

    init {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Instant Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "New IMs while Buddy List is in the background"
            }
        )
    }

    fun permitted(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun postIm(chatGuid: String, from: String, text: String) {
        if (!permitted()) return
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_CHAT, chatGuid)
        val pi = PendingIntent.getActivity(
            context, chatGuid.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_buddy)
            .setContentTitle(from)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(chatGuid.hashCode(), n)
        } catch (_: SecurityException) {
        }
    }

    /** A new SMS (or other unified conversation) while Buddy List isn't on screen. */
    fun postConversation(key: String, from: String, text: String) {
        if (!permitted()) return
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_CONVO, key)
        val id = ("convo:" + key).hashCode()
        val pi = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_buddy)
            .setContentTitle(from)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    fun clearConversation(key: String) {
        NotificationManagerCompat.from(context).cancel(("convo:" + key).hashCode())
    }

    fun clear(chatGuid: String) {
        NotificationManagerCompat.from(context).cancel(chatGuid.hashCode())
    }
}
