package com.samuel.wifidataguard

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper

/** A sound that ships inside the app. */
data class BuiltinSound(val res: String, val label: String)

object BuiltinSounds {
    const val PREFIX = "builtin:"

    val warning = listOf(
        BuiltinSound("snd_warn_kefaya", "كفايه بقي يا لوجي"),
        BuiltinSound("snd_warn_eqfel", "اقفل اقفل اقفل"),
    )
    val limit = listOf(
        BuiltinSound("snd_max_bye", "باي من غير سلام"),
        BuiltinSound("snd_max_rased", "عفواً لقد نفد رصيدكم"),
        BuiltinSound("snd_max_salam", "سلام يا صاحبي"),
        BuiltinSound("snd_max_bokra", "بكرا الساعة ١٢"),
    )

    fun spec(sound: BuiltinSound) = PREFIX + sound.res

    fun find(spec: String?): BuiltinSound? {
        if (spec == null || !spec.startsWith(PREFIX)) return null
        val name = spec.removePrefix(PREFIX)
        return (warning + limit).firstOrNull { it.res == name }
    }
}

/** Plays the sound chosen for each alert (built-in file, phone sound, or any audio file). */
object SoundPlayer {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private val stopRunnable = Runnable { stopNow() }

    private fun attrs(stream: Int): AudioAttributes {
        val usage = when (stream) {
            1 -> AudioAttributes.USAGE_MEDIA
            2 -> AudioAttributes.USAGE_NOTIFICATION
            else -> AudioAttributes.USAGE_ALARM
        }
        val type = if (stream == 1) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION
        return AudioAttributes.Builder().setUsage(usage).setContentType(type).build()
    }

    fun play(ctx: Context, level: Int, s: AppSettings) {
        val isMax = level == Alerts.LEVEL_MAX
        playSpec(ctx, if (isMax) s.maxSound else s.warnSound, isMax, s.soundStream, s.repeatSound)
    }

    /** spec: null = default built-in, "builtin:name" = one of the bundled sounds, "" = silent, otherwise a URI */
    fun playSpec(ctx: Context, spec: String?, isMax: Boolean, stream: Int, loop: Boolean) {
        val app = ctx.applicationContext
        main.post {
            stopNow()
            if (spec != null && spec.isEmpty()) return@post
            try {
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs(stream))
                val builtin = BuiltinSounds.find(spec)
                if (spec == null || builtin != null || spec.startsWith(BuiltinSounds.PREFIX)) {
                    val resId = if (builtin != null) {
                        app.resources.getIdentifier(builtin.res, "raw", app.packageName)
                    } else if (isMax) R.raw.max_limit else R.raw.limit
                    val afd = app.resources.openRawResourceFd(if (resId != 0) resId else (if (isMax) R.raw.max_limit else R.raw.limit))
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                } else {
                    mp.setDataSource(app, Uri.parse(spec))
                }
                mp.isLooping = loop
                mp.setOnPreparedListener { it.start() }
                mp.setOnCompletionListener {
                    if (player === it) player = null
                    it.release()
                }
                mp.setOnErrorListener { m, _, _ ->
                    if (player === m) player = null
                    m.release()
                    true
                }
                player = mp
                mp.prepareAsync()
                if (loop) main.postDelayed(stopRunnable, 30_000L)
            } catch (e: Exception) {
                stopNow()
            }
        }
    }

    fun stop() {
        main.post { stopNow() }
    }

    private fun stopNow() {
        main.removeCallbacks(stopRunnable)
        val p = player
        player = null
        if (p != null) {
            try { p.stop() } catch (_: Exception) {}
            try { p.release() } catch (_: Exception) {}
        }
    }
}
