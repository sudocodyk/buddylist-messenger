package com.sudocodyk.buddylist.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import com.sudocodyk.buddylist.R
import java.io.File

/**
 * Plays the app's original synthesized sounds (see tools/make_sounds.py), or a user-chosen
 * audio file per event. Chosen files are copied into app-private storage (filesDir/sounds).
 */
class Sounds(private val context: Context) {
    enum class Fx(val key: String, val label: String, val detail: String) {
        DOOR_OPEN("door_open", "Buddy signs on", "door opening"),
        DOOR_CLOSE("door_close", "Buddy signs off", "door slamming"),
        IM_RECEIVE("im_receive", "IM received", "incoming message"),
        IM_SEND("im_send", "IM sent", "outgoing message"),
        DISNEY_CHIME("disney_chime", "Dan's Disney chime", "special chime for Dan"),
    }

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val pool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attrs).build()

    private val ids = mapOf(
        Fx.DOOR_OPEN to pool.load(context, R.raw.door_open, 1),
        Fx.DOOR_CLOSE to pool.load(context, R.raw.door_close, 1),
        Fx.IM_RECEIVE to pool.load(context, R.raw.im_receive, 1),
        Fx.IM_SEND to pool.load(context, R.raw.im_send, 1),
        Fx.DISNEY_CHIME to pool.load(context, R.raw.disney_chime, 1),
    )

    private var player: MediaPlayer? = null

    private val dir get() = File(context.filesDir, "sounds")
    private fun fileFor(fx: Fx) = File(dir, fx.key + ".audio")

    /** Events that currently use a user-chosen file. */
    fun customSet(): Set<Fx> = Fx.entries.filter { fileFor(it).isFile }.toSet()

    /** Copies [uri] into private storage. Returns null on success, or a human-readable problem. */
    fun importCustom(fx: Fx, uri: Uri): String? {
        val tmp = File(dir.apply { mkdirs() }, fx.key + ".tmp")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return "That file couldn't be opened."
            input.use { src ->
                tmp.outputStream().use { dst ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) return "That file is too big (limit ${MAX_BYTES / 1_000_000} MB). Pick a short clip."
                        dst.write(buf, 0, n)
                    }
                }
            }
            val mp = MediaPlayer()
            val ms = try {
                mp.setDataSource(tmp.absolutePath)
                mp.prepare()
                mp.duration
            } catch (_: Exception) {
                return "That doesn't look like an audio file Android can play."
            } finally {
                mp.release()
            }
            if (ms > MAX_MS) return "That clip is too long (limit ${MAX_MS / 1000} seconds)."
            val dest = fileFor(fx)
            if (!tmp.renameTo(dest)) tmp.copyTo(dest, overwrite = true)
            return null
        } catch (e: Exception) {
            return "Couldn't copy that file: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            tmp.delete()
        }
    }

    fun reset(fx: Fx) {
        fileFor(fx).delete()
    }

    fun play(fx: Fx, volume: Float = 0.9f) {
        val custom = fileFor(fx)
        if (custom.isFile && playFile(custom, volume)) return
        ids[fx]?.let { pool.play(it, volume, volume, 1, 0, 1f) }
    }

    private fun playFile(file: File, volume: Float): Boolean = try {
        player?.release()
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(attrs)
        mp.setDataSource(file.absolutePath)
        mp.setVolume(volume, volume)
        mp.setOnCompletionListener { it.release(); if (player === it) player = null }
        mp.setOnErrorListener { m, _, _ -> m.release(); if (player === m) player = null; true }
        mp.prepare()
        mp.start()
        true
    } catch (_: Exception) {
        player?.release()
        player = null
        false
    }

    fun release() {
        pool.release()
        player?.release()
        player = null
    }

    companion object {
        /** Dan gets the special Disney chime instead of the classic AIM door sound. */
        fun isSpecialChimeBuddy(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            return Regex("\\bdan\\b", RegexOption.IGNORE_CASE).containsMatchIn(name.trim())
        }

        const val MAX_BYTES = 5_000_000L
        const val MAX_MS = 10_000
    }
}
