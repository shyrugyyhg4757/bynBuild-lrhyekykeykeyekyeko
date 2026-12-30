package com.sham.missions

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import java.io.IOException

/** كل أصوات اللعبة من ملفاتها: كلام وموسيقى ومؤثرات */
class Sound(private val context: Context, private val save: Save) {
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val pool = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attributes).build()
    private val ids = HashMap<String, Int>()
    private var voice: MediaPlayer? = null
    private var music: MediaPlayer? = null
    private var ringStream = 0
    private var cityStream = 0
    private var engineStream = 0
    private var musicVolume = -1f
    private var active = true

    init {
        for (n in listOf("ring", "coin", "click", "horn", "fail", "win", "rock", "engine", "city")) {
            try { context.assets.openFd("sfx/$n.ogg").use { ids[n] = pool.load(it, 1) } } catch (e: IOException) { }
        }
    }

    private fun player(path: String): MediaPlayer? {
        val m = MediaPlayer()
        return try {
            context.assets.openFd(path).use { m.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            m.setAudioAttributes(attributes)
            m.prepare()
            m
        } catch (e: IOException) {
            m.release(); null
        } catch (e: IllegalStateException) {
            m.release(); null
        }
    }

    fun play(name: String) {
        val id = ids[name] ?: return
        if (active) pool.play(id, 0.8f, 0.8f, 1, 0, 1f)
    }

    /** يشغّل جملة مسجّلة، والنص الفاضي بيسكّت */
    fun voice(id: String) {
        voice?.release()
        voice = null
        if (id.isEmpty() || !save.voice || !active) return
        val name = if (save.female && hasVoice("${id}_f")) "${id}_f" else id
        voice = player("voice/$name.ogg")?.apply {
            setOnCompletionListener { it.release(); if (voice === it) voice = null }
            start()
        }
    }

    private fun hasVoice(name: String) = try { context.assets.openFd("voice/$name.ogg").close(); true } catch (e: IOException) { false }

    private fun loop(stream: Int, name: String, on: Boolean, volume: Float): Int {
        if (!on) { if (stream != 0) pool.stop(stream); return 0 }
        if (stream != 0) { pool.setVolume(stream, volume, volume); return stream }
        val id = ids[name] ?: return 0
        return pool.play(id, volume, volume, 2, -1, 1f)
    }

    /**
     * تنادى كل إطار من الواجهة. inGame: داخل المدينة، speed: سرعة السيارة أو -1 إذا مانك سايق
     */
    fun update(ringing: Boolean, inGame: Boolean, speed: Float) {
        if (!active) return
        ringStream = loop(ringStream, "ring", ringing, 0.9f)
        cityStream = loop(cityStream, "city", inGame, 0.35f)
        engineStream = loop(engineStream, "engine", speed >= 0f, 0.3f + (speed / 40f).coerceIn(0f, 0.3f))
        if (engineStream != 0) pool.setRate(engineStream, 0.7f + (speed / 16f).coerceIn(0f, 1.2f))
        if (save.music && music == null) music = player("sfx/music.ogg")?.apply { isLooping = true; start() }
        else if (!save.music && music != null) { music?.release(); music = null; musicVolume = -1f }
        val wanted = if (voice != null || ringing) 0.06f else if (inGame) 0.14f else 0.45f
        if (wanted != musicVolume) music?.let { it.setVolume(wanted, wanted); musicVolume = wanted }
    }

    fun pause() {
        active = false
        voice("")
        music?.pause()
        pool.autoPause()
    }

    fun resume() {
        active = true
        music?.start()
        pool.autoResume()
    }

    fun release() {
        voice?.release(); music?.release(); pool.release()
    }
}
