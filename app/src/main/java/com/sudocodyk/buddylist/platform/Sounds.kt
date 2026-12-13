package com.sudocodyk.buddylist.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.sudocodyk.buddylist.R

/** Plays the app's original synthesized sounds (see tools/make_sounds.py). */
class Sounds(context: Context) {
    enum class Fx { DOOR_OPEN, DOOR_CLOSE, IM_RECEIVE, IM_SEND }

    private val pool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = mapOf(
        Fx.DOOR_OPEN to pool.load(context, R.raw.door_open, 1),
        Fx.DOOR_CLOSE to pool.load(context, R.raw.door_close, 1),
        Fx.IM_RECEIVE to pool.load(context, R.raw.im_receive, 1),
        Fx.IM_SEND to pool.load(context, R.raw.im_send, 1),
    )

    fun play(fx: Fx, volume: Float = 0.9f) {
        ids[fx]?.let { pool.play(it, volume, volume, 1, 0, 1f) }
    }

    fun release() = pool.release()
}
