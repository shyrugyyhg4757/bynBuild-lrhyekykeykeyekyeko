package com.sham.missions

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import com.sham.updates.Releases
import com.sham.updates.megabytes
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

class MainActivity : Activity(), GameUi, Host {
    private lateinit var save: Save
    private lateinit var game: Game
    private lateinit var gl: GLSurfaceView
    private lateinit var ui: Ui
    private lateinit var sound: Sound

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        save = Save(getSharedPreferences("save", MODE_PRIVATE))
        Lines.load(assets.open("lines.txt").use { it.reader().readText() })
        game = Game(save)
        game.ui = this
        sound = Sound(this, save)
        volumeControlStream = AudioManager.STREAM_MUSIC
        ui = Ui(this, game, save, sound, this)

        val memory = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val lowMemory = memory.totalMem < 3_500_000_000L

        gl = GLSurfaceView(this)
        gl.setEGLContextClientVersion(3)
        gl.setEGLConfigChooser(Chooser())
        gl.preserveEGLContextOnPause = true // حتى ما يعيد التحميل لما ترجع من اليوتيوب
        gl.setRenderer(Gfx(game, assets, lowMemory) { percent, error ->
            runOnUiThread { ui.loading(percent, error) }
        })
        val root = FrameLayout(this)
        root.addView(gl); root.addView(ui)
        setContentView(root)
        quality()
        checkUpdate()
    }

    /** إذا في نسخة أحدث بالمتجر منقول للاعب. بلا إنترنت بتكمّل اللعبة عادي */
    private fun checkUpdate() {
        if (BuildConfig.REPO.isEmpty()) return
        Thread {
            val update = runCatching { Releases(BuildConfig.REPO).latest() }.getOrNull() ?: return@Thread
            if (update.code <= BuildConfig.VERSION_CODE) return@Thread
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val notes = if (update.notes.isBlank()) "" else "\n\n${update.notes}"
                AlertDialog.Builder(this)
                    .setTitle("في تحديث جديد ${update.name}")
                    .setMessage("حجمه ${megabytes(update.size)}$notes")
                    .setPositiveButton("حدّث") { _, _ ->
                        val store = packageManager.getLaunchIntentForPackage("com.sham.store")
                        if (store != null) startActivity(store) else ui.toast("نزّل متجر مهمات سورية لتحدّث اللعبة")
                    }
                    .setNegativeButton("بعدين", null)
                    .show()
            }
        }.start()
    }

    /** ألوان كاملة وعمق 24 مع تنعيم حواف، وإذا الجهاز ما بيدعم منرجع لأبسط */
    private class Chooser : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            for ((samples, depth) in listOf(4 to 24, 2 to 24, 0 to 24, 0 to 16)) {
                val want = intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, depth, EGL10.EGL_RENDERABLE_TYPE, 0x40,
                    EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE)
                val out = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (egl.eglChooseConfig(display, want, out, 1, count) && count[0] > 0) return out[0]!!
            }
            throw RuntimeException("OpenGL ES 3 غير مدعوم")
        }
    }

    /** دقة رسم ثابتة حسب الجودة: هي سر السلاسة على الشاشات العالية */
    override fun quality() = runOnUiThread {
        val metrics = resources.displayMetrics
        val long = maxOf(metrics.widthPixels, metrics.heightPixels)
        val short = minOf(metrics.widthPixels, metrics.heightPixels)
        val target = intArrayOf(600, 810, 1080)[save.quality]
        if (short <= target) gl.holder.setSizeFromLayout()
        else gl.holder.setFixedSize(long * target / short, target)
    }

    private fun main(f: () -> Unit) = runOnUiThread(f)
    override fun talk(lines: List<String>, done: () -> Unit) = main { ui.talk(lines, done) }
    override fun choose(name: String, text: String, choices: List<String>, pick: (Int) -> Unit) = main { ui.choose(name, text, choices, pick) }
    override fun call(npc: String, accept: () -> Unit, decline: () -> Unit) = main { ui.incoming(npc, accept, decline) }
    override fun toast(text: String) = main { ui.toast(text) }
    override fun reward(title: String, money: Int, xp: Int) = main { ui.reward(title, money, xp) }
    override fun shop(i: Int) = main { ui.shop(i) }
    override fun phone(app: String) = main { ui.phone(app) }
    override fun sfx(name: String) = main { sound.play(name) }
    override fun voice(id: String) = main { sound.voice(id) }
    override fun subtitle(line: Line?) = main { ui.subtitle(line) }
    override fun cineEnd() = main { ui.cineEnd() }

    override fun open(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            ui.toast("ما في تطبيق يفتح الرابط على هالجهاز")
        }
    }
    override fun quit() = finish()

    @Deprecated("Deprecated in Java")
    @SuppressLint("MissingSuperCall")
    override fun onBackPressed() = ui.onBack()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onResume() { super.onResume(); gl.onResume(); sound.resume() }
    override fun onPause() { ui.reset(); sound.pause(); gl.onPause(); super.onPause() }
    override fun onDestroy() { sound.release(); super.onDestroy() }
}
