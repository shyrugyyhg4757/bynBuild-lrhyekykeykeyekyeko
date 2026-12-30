package com.sham.missions

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.util.TimeZone
import kotlin.math.*

interface Host {
    fun quit()
    fun open(url: String)
    fun quality()
}

enum class Screen { LOADING, WELCOME, MENU, MAP, OPTIONS, HELP, PLAY, PAUSE, CINE }
/** النافذة المفتوحة فوق اللوبي */
private enum class Panel { NONE, HERO, CAR, MISSIONS, WALLET, ABOUT }

/** النافذة المفتوحة فوق اللعب */
private sealed class Over
private class OTalk(val lines: List<String>, val done: () -> Unit) : Over() { var i = 0 }
private class OChoose(val name: String, val text: String, val choices: List<String>, val pick: (Int) -> Unit) : Over()
private class OCall(val npc: String, val accept: () -> Unit, val decline: () -> Unit) : Over()
private class OPhone(var app: String) : Over()
private class OShop(val shop: Int) : Over()
private class OReward(val title: String, val money: Int, val xp: Int) : Over()

private const val YOUTUBE = "https://youtube.com/@xp_gaminj-47?si=sru7WwlbhkhlhMjv"
private const val TITLE = "مهمات سورية"

private const val GOLD = 0xFF3BD68A.toInt() // لون الواجهة الأساسي: أخضر
private const val COIN = 0xFFE9B949.toInt()
private const val INK = 0xE607130F.toInt()
private const val CARD = 0xFF12241D.toInt()
private const val GRAY = 0xFFAAB4BD.toInt()
private const val GREEN = 0xFF1E9E63.toInt()
private const val DEEP = 0xFF0F7A4A.toInt()
private const val RED = 0xFFD23A30.toInt()

private val GOV_NAMES = listOf("دمشق", "ريف دمشق", "القنيطرة", "درعا", "السويداء", "حمص", "حماة", "طرطوس",
    "اللاذقية", "إدلب", "حلب", "الرقة", "الحسكة", "دير الزور")

// إزاحة أسماء المحافظات على الخريطة حتى ما تركب فوق بعضها (بترتيب GOV_NAMES)
private val LABEL_DX = intArrayOf(0, 26, -36, -8, 16, 52, 16, -36, -36, 14, 12, 0, 0, 0)
private val LABEL_DY = intArrayOf(-8, 0, -4, 10, 2, 8, 2, 8, -6, -10, -6, 0, 0, 0)

/** كل الواجهة مرسومة يدويًا: القوائم والأزرار والأيقونات والتليفون والخرائط والنقود */
class Ui(context: Context, private val game: Game, private val save: Save, private val sound: Sound,
         private val host: Host) : View(context) {
    var screen = Screen.LOADING
        private set
    private var progress = 0
    private var error: String? = null

    private class Hit(val id: String, val l: Float, val t: Float, val r: Float, val b: Float, val tap: (Float) -> Unit)

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hits = ArrayList<Hit>()
    private val pressed = HashMap<Int, Hit>()
    private var s = 1f
    private var w = 800f
    private var h = 360f
    private var padId = -1
    private var lookId = -1
    private var padBaseX = 100f
    private var padBaseY = 270f
    private var lx = 0f
    private var ly = 0f
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var pinch = 0f

    private var panel = Panel.NONE
    private var hidden = false
    private var wantColor = 0
    private var wantCar = 0
    private var over: Over? = null
    private val pending = ArrayDeque<Over>()
    private val images = HashMap<String, Bitmap?>()
    private var picked = -1
    private var syria = false
    private var mapTap: (Float, Float) -> Unit = { _, _ -> }
    private var back = Screen.MENU
    private var caption: Line? = null
    private var note = ""
    private var noteUntil = 0L
    private var greeted = false

    // ---------- أحداث من اللعبة ----------
    fun loading(percent: Int, message: String?) {
        progress = percent
        error = message
        if (message != null) screen = Screen.LOADING
        else if (percent >= 100 && screen == Screen.LOADING) go(if (save.accepted) Screen.MENU else Screen.WELCOME)
        invalidate()
    }

    fun toast(text: String) { note = forHero(text, save.female); noteUntil = System.currentTimeMillis() + 2800 }

    private fun push(o: Over) {
        if (over == null) show(o) else pending.addLast(o)
    }

    private fun show(o: Over) {
        over = o
        dropTouches()
        if (o is OTalk) say(o)
    }

    /** يسكّر النافذة ويفتح اللي ناطرة. free: نخبر اللعبة إنو اللاعب صار فاضي */
    private fun close(free: Boolean = true) {
        over = null
        val next = pending.removeFirstOrNull()
        if (next != null) show(next) else if (free) game.post { game.busy = false }
    }

    private fun say(o: OTalk) = sound.voice(o.lines[o.i])

    fun talk(lines: List<String>, done: () -> Unit) = push(OTalk(lines, done))
    fun choose(name: String, text: String, choices: List<String>, pick: (Int) -> Unit) = push(OChoose(name, text, choices, pick))
    fun incoming(npc: String, accept: () -> Unit, decline: () -> Unit) = push(OCall(npc, accept, decline))
    fun reward(title: String, money: Int, xp: Int) { sound.play("win"); push(OReward(title, money, xp)) }
    fun shop(i: Int) = push(OShop(i))
    fun phone(app: String) = push(OPhone(app))

    fun subtitle(line: Line?) {
        caption = line
        if (line != null && screen != Screen.CINE) { dropTouches(); screen = Screen.CINE }
    }

    fun cineEnd() { caption = null; go(Screen.PLAY) }

    fun go(to: Screen) {
        dropTouches(); picked = -1; hidden = false
        closePanel()
        screen = to
        game.paused = to == Screen.PAUSE || to == Screen.MAP || to == Screen.HELP || (to == Screen.OPTIONS && back == Screen.PAUSE)
        if (to == Screen.MENU) {
            sound.voice("")
            game.mode = Mode.LOBBY
            // المكالمة أو الحوار المفتوح بيضلّ ناطر، حتى ما تعلق المهمة
            val free = over == null
            game.post { if (free) game.busy = false; game.camYaw = 0f }
            if (!greeted) {
                greeted = true
                val day = ((System.currentTimeMillis() + TimeZone.getDefault().getOffset(System.currentTimeMillis())) / 86_400_000L).toInt()
                game.post {
                    val reward = game.checkDaily(day)
                    if (reward > 0) { game.ui.sfx("coin"); game.ui.toast("مكافأة دخولك اليوم: $reward ليرة") }
                }
            }
        }
        if (to == Screen.PLAY) game.mode = Mode.PLAY
    }

    /** أول مرة بيبلّش المشهد السينمائي */
    private fun play() {
        go(Screen.PLAY)
        game.post {
            game.camYaw = game.player.yaw
            if (!save.introSeen) game.startCine("intro")
        }
    }

    fun onBack() {
        when (screen) {
            Screen.LOADING, Screen.WELCOME -> host.quit()
            Screen.MENU -> when {
                hidden -> hidden = false
                panel != Panel.NONE && save.hero >= 0 -> closePanel()
                else -> host.quit()
            }
            Screen.PLAY -> when (val o = over) {
                null -> go(Screen.PAUSE)
                is OTalk -> next(o)
                is OCall -> decline(o)
                is OPhone -> if (o.app == "home") close() else o.app = "home"
                is OShop, is OReward -> close()
                is OChoose -> {}
            }
            Screen.PAUSE -> go(Screen.PLAY)
            Screen.MAP, Screen.OPTIONS -> go(back)
            Screen.HELP -> go(Screen.MENU)
            Screen.CINE -> game.post { game.skipCine() }
        }
        invalidate()
    }

    private fun dropTouches() { padId = -1; lookId = -1; pinch = 0f; pressed.clear(); game.joyX = 0f; game.joyY = 0f }
    fun reset() = dropTouches()

    // ---------- أدوات الرسم ----------
    private fun fill(color: Int) { p.style = Paint.Style.FILL; p.color = color }
    private fun stroke(color: Int, width: Float) { p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = width; p.strokeCap = Paint.Cap.ROUND }
    private fun rect(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f) {
        fill(color); c.drawRoundRect(l, t, r, b, radius, radius, p)
    }
    private fun frame(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float, width: Float = 1.5f) {
        stroke(color, width); c.drawRoundRect(l, t, r, b, radius, radius, p)
    }
    private fun line(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) = c.drawLine(x0, y0, x1, y1, p)

    private fun text(c: Canvas, str: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE,
                     align: Paint.Align = Paint.Align.CENTER, bold: Boolean = false) {
        fill(color)
        p.textSize = size; p.textAlign = align
        p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        p.setShadowLayer(3f, 0f, 1.5f, 0xB0000000.toInt())
        c.drawText(str, x, y, p)
        p.setShadowLayer(0f, 0f, 0f, 0)
    }

    private fun wrap(str: String, size: Float, max: Float): List<String> {
        p.textSize = size
        val out = ArrayList<String>()
        var cur = ""
        for (word in str.split(" ")) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (p.measureText(next) > max && cur.isNotEmpty()) { out.add(cur); cur = word } else cur = next
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    /** لوحة بإطار أخضر مزدوج وزوايا بارزة */
    private fun panel(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int = INK, radius: Float = 14f) {
        rect(c, l, t, r, b, color, radius)
        frame(c, l, t, r, b, GOLD, radius, 1.6f)
        frame(c, l + 4, t + 4, r - 4, b - 4, 0x553BD68A, radius - 3, 1f)
        stroke(0xFFEFFFF6.toInt(), 2.6f)
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
            val x = if (sx < 0) l + 1 else r - 1
            val y = if (sy < 0) t + 1 else b - 1
            line(c, x - sx * radius, y, x - sx * (radius + 16), y)
            line(c, x, y - sy * radius, x, y - sy * (radius + 12))
        }
    }

    private fun hit(id: String, l: Float, t: Float, r: Float, b: Float, tap: (Float) -> Unit) = hits.add(Hit(id, l, t, r, b, tap))
    private fun down(id: String) = pressed.values.any { it.id == id }

    private fun button(c: Canvas, id: String, label: String, l: Float, t: Float, r: Float, b: Float, on: Boolean = false, tap: () -> Unit) {
        rect(c, l, t, r, b, if (on) 0xF2149A5C.toInt() else if (down(id)) 0x66FFFFFF else 0xB00B1C15.toInt(), 8f)
        frame(c, l, t, r, b, if (on) 0xFFB9FFD9.toInt() else 0xCC3BD68A.toInt(), 8f, 1.3f)
        text(c, label, (l + r) / 2, (t + b) / 2 + 5f, 14f, if (on) 0xFFFFFFFF.toInt() else Color.WHITE, bold = true)
        hit(id, l, t, r, b) { tap() }
    }

    private fun round(c: Canvas, id: String, icon: String, x: Float, y: Float, r: Float, on: Boolean = false, tap: () -> Unit) {
        fill(if (on) 0xC0149A5C.toInt() else if (down(id)) 0x77FFFFFF else 0x800B1C15.toInt())
        c.drawCircle(x, y, r, p)
        stroke(0xF03BD68A.toInt(), 2f); c.drawCircle(x, y, r, p)
        stroke(0x50FFFFFF, 1f); c.drawCircle(x, y, r - 3.5f, p)
        icon(c, icon, x, y, r * 0.5f)
        hit(id, x - r, y - r, x + r, y + r) { tap() }
    }

    private fun icon(c: Canvas, name: String, x: Float, y: Float, r: Float, color: Int = Color.WHITE) {
        stroke(color, r * 0.2f)
        fun l(a: Float, b: Float, d: Float, e: Float) = line(c, x + a * r, y + b * r, x + d * r, y + e * r)
        when (name) {
            "pause" -> { p.strokeWidth = r * 0.38f; l(-0.4f, -0.7f, -0.4f, 0.7f); l(0.4f, -0.7f, 0.4f, 0.7f) }
            "jump" -> { l(-0.8f, 0.2f, 0f, -0.6f); l(0f, -0.6f, 0.8f, 0.2f); l(-0.6f, 0.8f, 0.6f, 0.8f) }
            "crouch" -> { l(-0.8f, -0.4f, 0f, 0.4f); l(0f, 0.4f, 0.8f, -0.4f); l(-0.6f, 0.8f, 0.6f, 0.8f) }
            "run" -> for (o in floatArrayOf(-0.45f, 0.35f)) { l(o - 0.3f, -0.6f, o + 0.3f, 0f); l(o + 0.3f, 0f, o - 0.3f, 0.6f) }
            "hand" -> {
                for (i in 0..3) l(-0.45f + i * 0.3f, 0.2f, -0.45f + i * 0.3f, -0.75f + abs(i - 1.5f) * 0.14f)
                l(-0.8f, 0f, -0.45f, 0.45f)
                p.strokeWidth = r * 0.75f; l(-0.15f, 0.4f, 0.15f, 0.4f)
            }
            "wheel" -> { c.drawCircle(x, y, r * 0.9f, p); c.drawCircle(x, y, r * 0.22f, p); l(-0.9f, 0f, -0.22f, 0f); l(0.22f, 0f, 0.9f, 0f); l(0f, 0.22f, 0f, 0.9f) }
            "exit" -> { l(0.1f, -0.8f, -0.7f, -0.8f); l(-0.7f, -0.8f, -0.7f, 0.8f); l(-0.7f, 0.8f, 0.1f, 0.8f); l(-0.2f, 0f, 0.85f, 0f); l(0.45f, -0.4f, 0.85f, 0f); l(0.45f, 0.4f, 0.85f, 0f) }
            "horn" -> { l(-0.8f, -0.25f, -0.3f, -0.25f); l(-0.8f, 0.25f, -0.3f, 0.25f); l(-0.8f, -0.25f, -0.8f, 0.25f); l(-0.3f, -0.25f, 0.25f, -0.7f); l(-0.3f, 0.25f, 0.25f, 0.7f); l(0.25f, -0.7f, 0.25f, 0.7f); l(0.6f, -0.35f, 0.85f, -0.5f); l(0.65f, 0f, 0.95f, 0f); l(0.6f, 0.35f, 0.85f, 0.5f) }
            "light" -> { c.drawCircle(x - r * 0.35f, y, r * 0.45f, p); for (o in floatArrayOf(-0.5f, 0f, 0.5f)) l(0.3f, o, 0.9f, o * 1.3f) }
            "camera" -> { c.drawRoundRect(x - r * 0.9f, y - r * 0.45f, x + r * 0.9f, y + r * 0.65f, r * 0.2f, r * 0.2f, p); c.drawCircle(x, y + r * 0.1f, r * 0.33f, p); l(-0.35f, -0.45f, -0.15f, -0.75f); l(-0.15f, -0.75f, 0.35f, -0.75f); l(0.35f, -0.75f, 0.5f, -0.45f) }
            "map" -> { for (i in 0..3) l(-0.9f + i * 0.6f, if (i % 2 == 0) -0.6f else -0.85f, -0.9f + i * 0.6f, if (i % 2 == 0) 0.85f else 0.6f)
                for (i in 0..2) { val a = if (i % 2 == 0) -0.6f else -0.85f; val b = if (i % 2 == 0) -0.85f else -0.6f; l(-0.9f + i * 0.6f, a, -0.3f + i * 0.6f, b); l(-0.9f + i * 0.6f, a + 1.45f, -0.3f + i * 0.6f, b + 1.45f) } }
            "lock" -> { c.drawCircle(x, y - r * 0.25f, r * 0.42f, p); rect(c, x - r * 0.65f, y - r * 0.15f, x + r * 0.65f, y + r * 0.8f, color, r * 0.15f) }
            "pin" -> { fill(color); c.drawCircle(x, y - r * 0.4f, r * 0.55f, p); val t = Path(); t.moveTo(x - r * 0.5f, y - r * 0.2f); t.lineTo(x + r * 0.5f, y - r * 0.2f); t.lineTo(x, y + r * 0.85f); t.close(); c.drawPath(t, p); fill(INK); c.drawCircle(x, y - r * 0.4f, r * 0.2f, p) }
            "coin" -> { fill(GOLD); c.drawCircle(x, y, r, p); stroke(0xFF8A6414.toInt(), r * 0.16f); c.drawCircle(x, y, r * 0.68f, p); l(0f, -0.35f, 0f, 0.35f) }
            "back" -> { l(-0.3f, -0.7f, 0.4f, 0f); l(0.4f, 0f, -0.3f, 0.7f) }
            "next" -> { l(0.3f, -0.7f, -0.4f, 0f); l(-0.4f, 0f, 0.3f, 0.7f) }
            "close" -> { l(-0.6f, -0.6f, 0.6f, 0.6f); l(0.6f, -0.6f, -0.6f, 0.6f) }
            "gear" -> { c.drawCircle(x, y, r * 0.55f, p); c.drawCircle(x, y, r * 0.16f, p); for (k in 0..7) { val a = k * 0.7854f; l(cos(a) * 0.62f, sin(a) * 0.62f, cos(a), sin(a)) } }
            "help" -> { c.drawCircle(x, y, r, p); text(c, "؟", x, y + r * 0.5f, r * 1.4f, color, bold = true) }
            "info" -> { c.drawCircle(x, y, r, p); l(0f, -0.1f, 0f, 0.5f); l(0f, -0.5f, 0f, -0.45f) }
            "speaker", "mute" -> {
                l(-0.9f, -0.3f, -0.45f, -0.3f); l(-0.9f, 0.3f, -0.45f, 0.3f); l(-0.9f, -0.3f, -0.9f, 0.3f)
                l(-0.45f, -0.3f, 0.05f, -0.75f); l(-0.45f, 0.3f, 0.05f, 0.75f); l(0.05f, -0.75f, 0.05f, 0.75f)
                if (name == "speaker") { l(0.4f, -0.4f, 0.55f, 0f); l(0.55f, 0f, 0.4f, 0.4f); l(0.7f, -0.7f, 0.95f, 0f); l(0.95f, 0f, 0.7f, 0.7f) }
                else { l(0.35f, -0.35f, 0.95f, 0.35f); l(0.95f, -0.35f, 0.35f, 0.35f) }
            }
            "sun" -> { c.drawCircle(x, y, r * 0.4f, p); for (k in 0..7) { val a = k * 0.7854f; l(cos(a) * 0.65f, sin(a) * 0.65f, cos(a), sin(a)) } }
            "eye" -> { l(-1f, 0f, -0.45f, -0.5f); l(-0.45f, -0.5f, 0.45f, -0.5f); l(0.45f, -0.5f, 1f, 0f); l(-1f, 0f, -0.45f, 0.5f); l(-0.45f, 0.5f, 0.45f, 0.5f); l(0.45f, 0.5f, 1f, 0f); c.drawCircle(x, y, r * 0.24f, p) }
            "move" -> { c.drawCircle(x + r * 0.1f, y - r * 0.7f, r * 0.22f, p); l(0f, -0.4f, -0.1f, 0.2f); l(-0.1f, 0.2f, -0.5f, 0.9f); l(-0.1f, 0.2f, 0.4f, 0.45f); l(0.4f, 0.45f, 0.5f, 0.9f); l(-0.05f, -0.3f, -0.55f, 0.05f); l(-0.05f, -0.3f, 0.55f, -0.05f) }
            "person" -> { c.drawCircle(x, y - r * 0.45f, r * 0.4f, p); c.drawArc(x - r * 0.8f, y + r * 0.1f, x + r * 0.8f, y + r * 1.6f, 180f, 180f, false, p) }
            "car" -> { l(-0.9f, 0.3f, 0.9f, 0.3f); l(-0.9f, 0.3f, -0.85f, -0.1f); l(-0.85f, -0.1f, -0.5f, -0.15f); l(-0.5f, -0.15f, -0.25f, -0.6f); l(-0.25f, -0.6f, 0.35f, -0.6f); l(0.35f, -0.6f, 0.6f, -0.15f); l(0.6f, -0.15f, 0.9f, -0.05f); l(0.9f, -0.05f, 0.9f, 0.3f); c.drawCircle(x - r * 0.48f, y + r * 0.45f, r * 0.2f, p); c.drawCircle(x + r * 0.48f, y + r * 0.45f, r * 0.2f, p) }
            "list" -> for (o in floatArrayOf(-0.6f, 0f, 0.6f)) { l(-0.85f, o, 0.35f, o); l(0.7f, o, 0.82f, o) }
            "wallet" -> { c.drawRoundRect(x - r * 0.9f, y - r * 0.6f, x + r * 0.9f, y + r * 0.7f, r * 0.2f, r * 0.2f, p); l(-0.9f, -0.25f, 0.9f, -0.25f); l(0.3f, 0.25f, 0.55f, 0.25f) }
            "phone" -> { c.drawRoundRect(x - r * 0.5f, y - r * 0.9f, x + r * 0.5f, y + r * 0.9f, r * 0.18f, r * 0.18f, p); l(-0.15f, 0.65f, 0.15f, 0.65f) }
            "call" -> { p.strokeWidth = r * 0.34f; c.drawArc(x - r * 0.3f, y - r * 1.25f, x + r * 1.5f, y + r * 0.55f, 105f, 62f, false, p); l(-0.3f, -0.55f, -0.05f, -0.15f); l(0.55f, 0.25f, 0.95f, 0.5f) }
            "shop" -> { l(-0.85f, -0.2f, -0.6f, -0.75f); l(-0.6f, -0.75f, 0.6f, -0.75f); l(0.6f, -0.75f, 0.85f, -0.2f); l(-0.85f, -0.2f, 0.85f, -0.2f); l(-0.65f, -0.2f, -0.65f, 0.8f); l(0.65f, -0.2f, 0.65f, 0.8f); l(-0.65f, 0.8f, 0.65f, 0.8f); l(-0.1f, 0.8f, -0.1f, 0.25f); l(-0.1f, 0.25f, 0.35f, 0.25f); l(0.35f, 0.25f, 0.35f, 0.8f) }
            "bank" -> { l(-0.9f, -0.35f, 0f, -0.85f); l(0f, -0.85f, 0.9f, -0.35f); l(-0.9f, -0.35f, 0.9f, -0.35f); for (o in floatArrayOf(-0.6f, 0f, 0.6f)) l(o, -0.1f, o, 0.55f); l(-0.9f, 0.8f, 0.9f, 0.8f) }
            "work" -> { c.drawRoundRect(x - r * 0.9f, y - r * 0.35f, x + r * 0.9f, y + r * 0.8f, r * 0.15f, r * 0.15f, p); l(-0.35f, -0.35f, -0.35f, -0.75f); l(-0.35f, -0.75f, 0.35f, -0.75f); l(0.35f, -0.75f, 0.35f, -0.35f); l(-0.9f, 0.15f, 0.9f, 0.15f) }
            "gift" -> { c.drawRect(x - r * 0.75f, y - r * 0.15f, x + r * 0.75f, y + r * 0.85f, p); l(-0.9f, -0.15f, 0.9f, -0.15f); l(0f, -0.15f, 0f, 0.85f); l(0f, -0.2f, -0.45f, -0.75f); l(-0.45f, -0.75f, -0.1f, -0.75f); l(0f, -0.2f, 0.45f, -0.75f); l(0.45f, -0.75f, 0.1f, -0.75f) }
            "steer" -> { c.drawCircle(x, y, r * 0.9f, p); c.drawCircle(x, y, r * 0.22f, p); l(-0.9f, 0f, -0.22f, 0f); l(0.22f, 0f, 0.9f, 0f) }
            "restart" -> { c.drawArc(x - r * 0.75f, y - r * 0.75f, x + r * 0.75f, y + r * 0.75f, -60f, 300f, false, p); l(0.38f, -0.65f, 0.85f, -0.75f); l(0.38f, -0.65f, 0.55f, -0.2f) }
        }
    }

    // ---------- الشاشات ----------
    override fun onDraw(c: Canvas) {
        s = min(height / 360f, width / 760f)
        w = width / s; h = height / s
        c.save(); c.scale(s, s)
        hits.clear()
        val o = over
        game.phoneOut = screen == Screen.PLAY && (o is OPhone || o is OCall)
        sound.update(screen == Screen.PLAY && o is OCall,
            screen == Screen.PLAY || screen == Screen.CINE,
            if (screen == Screen.PLAY && game.driving) abs(game.car.speed) else -1f)
        when (screen) {
            Screen.LOADING -> loading(c)
            Screen.WELCOME -> welcome(c)
            Screen.MENU -> menu(c)
            Screen.MAP -> map(c)
            Screen.OPTIONS -> options(c)
            Screen.HELP -> help(c)
            Screen.PLAY -> hud(c)
            Screen.PAUSE -> pause(c)
            Screen.CINE -> cine(c)
        }
        if (noteUntil > System.currentTimeMillis() && screen != Screen.LOADING && screen != Screen.CINE) {
            val rows = wrap(note, 14f, 340f)
            val top = if (screen == Screen.PLAY) 58f else 92f
            rect(c, w / 2 - 182, top, w / 2 + 182, top + 12 + rows.size * 20, INK, 10f)
            rows.forEachIndexed { i, r -> text(c, r, w / 2, top + 21 + i * 20, 14f) }
        }
        c.restore()
        postInvalidateDelayed(if (screen == Screen.MENU) 50 else 33)
    }

    private fun image(name: String) = images.getOrPut(name) {
        try { context.assets.open(name).use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    }

    /** صورة غلاف اللعبة تعبّي الشاشة */
    private fun cover(c: Canvas) {
        rect(c, 0f, 0f, w, h, 0xFF07090B.toInt())
        val b = image("cover.jpg") ?: return
        val k = max(w / b.width, h / b.height)
        val dw = b.width * k
        val dh = b.height * k
        fill(Color.WHITE)
        c.drawBitmap(b, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), p)
    }

    private fun loading(c: Canvas) {
        cover(c)
        text(c, TITLE, w - 145, 56f, 38f, GOLD, bold = true)
        rect(c, 0f, h - 58, w, h, 0xB0000000.toInt())
        val err = error
        if (err != null) wrap(err, 13f, w - 60).forEachIndexed { i, r -> text(c, r, w / 2, h - 38 + i * 17, 13f) }
        else {
            text(c, "جاري بناء دمشق  $progress%", w / 2, h - 34, 13f)
            rect(c, w / 2 - 200, h - 22, w / 2 + 200, h - 15, 0x44FFFFFF, 3f)
            rect(c, w / 2 - 200, h - 22, w / 2 - 200 + 4f * progress, h - 15, GOLD, 3f)
        }
    }

    private fun welcome(c: Canvas) {
        cover(c)
        rect(c, 0f, 0f, w, h, 0x66000000)
        rect(c, w / 2 - 250, 34f, w / 2 + 250, 326f, INK, 18f)
        frame(c, w / 2 - 250, 34f, w / 2 + 250, 326f, GOLD, 18f, 1.5f)
        text(c, "أهلا فيك بمهمات سورية", w / 2, 74f, 26f, GOLD, bold = true)
        listOf("قصة سرّ السيف الدمشقي، من قلب دمشق", "بتبلّش بصفر ليرة: اشتغل وتاجر وافتح دكاكينك",
            "اللعبة بتشتغل بلا إنترنت، وبتستعمله بس لتشوف التحديثات", "تقدّمك بينحفظ على جهازك فقط",
            "زر اليوتيوب بيفتح القناة خارج اللعبة وبدو إنترنت", "الأصوات مولّدة بالذكاء الاصطناعي، والشخصيات من Rocketbox")
            .forEachIndexed { i, t -> text(c, t, w / 2, 110f + i * 27, 14f) }
        button(c, "agree", "موافق وابدأ", w / 2 - 100, 276f, w / 2 + 100, 314f, true) { save.accepted = true; go(Screen.MENU) }
    }

    private var wipeAsked = 0L

    private fun newGame() {
        if (System.currentTimeMillis() - wipeAsked > 3500) {
            wipeAsked = System.currentTimeMillis()
            toast("كل تقدمك رح ينمسح. اكبس مرة تانية للتأكيد")
            return
        }
        wipeAsked = 0
        over = null; pending.clear()
        save.reset()
        game.post { game.reload() }
        host.quality()
        toast("بلّشت من أول وجديد، ومعك صفر ليرة")
    }

    private fun open(to: Panel) {
        closePanel()
        panel = to
        game.showCar = to == Panel.CAR
        if (to == Panel.HERO) game.preview = save.hero.coerceAtLeast(0)
        if (to == Panel.CAR) { wantCar = save.car; wantColor = save.color; game.previewCar = wantCar; game.previewColor = wantColor }
    }

    private fun closePanel() {
        panel = Panel.NONE
        game.preview = -1
        game.previewCar = -1
        game.previewColor = -1
        game.showCar = false
        game.emote = -1
        if (save.hero >= 0) game.post { game.dress() }
    }

    private fun tile(c: Canvas, id: String, icon: String, label: String, l: Float, t: Float, r: Float, b: Float, tap: () -> Unit) {
        rect(c, l, t, r, b, if (down(id)) 0xE01B6B47.toInt() else 0xD00B1C15.toInt(), 9f)
        frame(c, l, t, r, b, 0xB03BD68A.toInt(), 9f, 1.2f)
        rect(c, r - 4, t + 7, r - 1.5f, b - 7, GOLD, 1.5f)
        icon(c, icon, r - 23, (t + b) / 2, 10f, GOLD)
        text(c, label, r - 38, (t + b) / 2 + 5, 12.5f, align = Paint.Align.RIGHT, bold = true)
        hit(id, l, t, r, b) { tap() }
    }

    private fun youtube(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        rect(c, l, t, r, b, if (down("yt")) 0xFFB5160E.toInt() else 0xFFE1251B.toInt(), 11f)
        val x = l + 30
        val y = (t + b) / 2
        rect(c, x - 18, y - 13, x + 18, y + 13, Color.WHITE, 7f)
        fill(0xFFE1251B.toInt())
        val tri = Path(); tri.moveTo(x - 5, y - 7); tri.lineTo(x + 8, y); tri.lineTo(x - 5, y + 7); tri.close()
        c.drawPath(tri, p)
        text(c, "قناتي على يوتيوب", (x + 18 + r) / 2, y + 6, 16f, bold = true)
        hit("yt", l, t, r, b) { host.open(YOUTUBE) }
    }

    private fun menu(c: Canvas) {
        if (hidden) { round(c, "show", "eye", 34f, 34f, 19f) { hidden = false }; return }
        if (save.hero < 0 && panel != Panel.HERO) open(Panel.HERO)
        rect(c, 12f, 10f, 166f, 44f, 0xD00B1C15.toInt(), 17f)
        frame(c, 12f, 10f, 166f, 44f, GOLD, 17f, 1.4f)
        icon(c, "coin", 30f, 27f, 12f, COIN)
        text(c, "${save.money} ل.س", 50f, 33f, 16f, align = Paint.Align.LEFT, bold = true)
        hit("money", 12f, 10f, 166f, 44f) { if (save.hero >= 0) open(Panel.WALLET) }
        level(c, 22f, 54f, 134f, Paint.Align.LEFT)

        val cx = w / 2 - 88 // مكان الشخصية على الشاشة
        if (save.hero >= 0) {
            round(c, "set", "gear", w - 30, 28f, 18f) { back = Screen.MENU; go(Screen.OPTIONS) }
            round(c, "how", "help", w - 74, 28f, 18f) { go(Screen.HELP) }
            round(c, "snd", if (save.voice) "speaker" else "mute", w - 118, 28f, 18f) {
                save.voice = !save.voice; save.music = save.voice
                toast(if (save.voice) "الصوت شغال" else "الصوت مطفي")
            }
            round(c, "tod", "sun", w - 162, 28f, 18f) {
                save.time = (save.time + 1) % 3; toast("الوقت: ${listOf("نهار", "مغرب", "ليل")[save.time]}")
            }
            round(c, "about", "info", w - 206, 28f, 18f) { open(Panel.ABOUT) }
            round(c, "emote", "move", 34f, 150f, 20f) {
                val list = intArrayOf(-1, TALK, WALK, RUN, CROUCH)
                game.emote = list[(list.indexOf(game.emote) + 1) % list.size]
                if (panel == Panel.CAR) closePanel()
            }
            text(c, "حركة", 34f, 184f, 11f)
            round(c, "hide", "eye", 34f, 214f, 20f) { closePanel(); hidden = true }
            text(c, "إخفاء", 34f, 248f, 11f)
        }

        if (panel != Panel.CAR) {
            val shown = if (panel == Panel.HERO) game.preview.coerceAtLeast(0) else save.hero.coerceAtLeast(0)
            for ((id, step) in listOf("prev" to -1, "next" to 1)) {
                round(c, id, if (step < 0) "back" else "next", cx - step * 92, 196f, 17f) {
                    val from = if (panel == Panel.HERO) game.preview.coerceAtLeast(0) else save.hero.coerceAtLeast(0)
                    if (panel != Panel.HERO) open(Panel.HERO)
                    game.preview = (from + step + HEROES.size) % HEROES.size
                }
            }
            rect(c, cx - 62, h - 32, cx + 62, h - 7, 0xC00B1C15.toInt(), 12f)
            text(c, HEROES[shown].name, cx, h - 14, 14f, bold = true)
        }
        text(c, TITLE, 18f, h - 16, 27f, GOLD, Paint.Align.LEFT, true)

        when (panel) {
            Panel.NONE -> column(c)
            Panel.HERO -> heroes(c)
            Panel.CAR -> cars(c)
            Panel.MISSIONS -> missions(c)
            Panel.WALLET -> { header(c, "المحفظة"); c.save(); c.translate(w - 312, 18f); wallet(c); c.restore() }
            Panel.ABOUT -> about(c)
        }
    }

    private fun level(c: Canvas, x: Float, y: Float, width: Float, align: Paint.Align) {
        text(c, "المستوى ${save.level}", if (align == Paint.Align.LEFT) x else x + width, y + 6, 12f, GOLD, align, true)
        rect(c, x, y + 12, x + width, y + 17, 0x66000000, 2f)
        rect(c, x, y + 12, x + width * (save.xp % 300) / 300f, y + 17, GOLD, 2f)
    }

    private fun column(c: Canvas) {
        val l = w - 248
        val r = w - 12
        val mid = w - 130
        rect(c, l, 50f, r, 90f, if (down("play")) 0xFF22B872.toInt() else DEEP, 11f)
        frame(c, l, 50f, r, 90f, 0xFFB9FFD9.toInt(), 11f, 2f)
        text(c, "العب", (l + r) / 2 + 12, 79f, 24f, bold = true)
        fill(Color.WHITE)
        val tri = Path(); tri.moveTo(l + 26, 60f); tri.lineTo(l + 45, 70f); tri.lineTo(l + 26, 80f); tri.close()
        c.drawPath(tri, p)
        hit("play", l, 50f, r, 90f) { play() }
        fun row(i: Int) = 94f + i * 36
        fun pair(i: Int, id: String, icon: String, label: String, right: Boolean, tap: () -> Unit) =
            tile(c, id, icon, label, if (right) mid + 3 else l, row(i), if (right) r else mid - 3, row(i) + 32, tap)
        pair(0, "t0", "person", "الشخصية", true) { open(Panel.HERO) }
        pair(0, "t1", "car", "السيارة", false) { open(Panel.CAR) }
        pair(1, "t2", "list", "القصة", true) { open(Panel.MISSIONS) }
        pair(1, "t3", "map", "الخريطة", false) { back = Screen.MENU; go(Screen.MAP) }
        pair(2, "t6", "work", "شغل ومهمات", true) { playWith("jobs") }
        pair(2, "t7", "shop", "محلاتي", false) { playWith("shops") }
        pair(3, "t8", "gift", "اليومي", true) { playWith("daily") }
        pair(3, "t9", "gear", "الفريمات", false) { back = Screen.MENU; go(Screen.OPTIONS) }
        pair(4, "t4", "wallet", "المحفظة", true) { open(Panel.WALLET) }
        pair(4, "t5", "restart", "لعبة جديدة", false) { newGame() }
        youtube(c, l, 276f, r, 310f)
        button(c, "intro", "مشاهدة المقدمة", mid + 3, 316f, r, 350f) { go(Screen.PLAY); game.post { game.startCine("intro") } }
        button(c, "quit", "خروج", l, 316f, mid - 3, 350f) { host.quit() }
    }

    /** يدخل اللعب ويفتح تطبيق بالتليفون */
    private fun playWith(app: String) {
        play()
        if (!save.introSeen) return
        if (save.mission == 0 && save.stage == 0) toast("لسا ما معك تليفون. روح لعند أم محمد")
        else { game.busy = true; push(OPhone(app)) }
    }

    private fun header(c: Canvas, title: String, closable: Boolean = true) {
        panel(c, w - 312, 52f, w - 12, h - 8)
        text(c, title, w - 162, 78f, 18f, GOLD, bold = true)
        if (closable) round(c, "close", "close", w - 292, 72f, 14f) { closePanel() }
    }

    private fun heroes(c: Canvas) {
        val first = save.hero < 0
        header(c, if (first) "اختار شخصيتك" else "الشخصية", !first)
        val shown = game.preview.coerceAtLeast(0)
        HEROES.forEachIndexed { i, hero ->
            // الشباب بعمود والصبايا بعمود
            val l = if (i < 4) w - 160 else w - 304
            val t = 88f + (i % 4) * 52
            rect(c, l, t, l + 140, t + 48, if (shown == i) 0xFF14432F.toInt() else CARD, 9f)
            if (shown == i) frame(c, l, t, l + 140, t + 48, GOLD, 9f, 2f)
            image("faces/$i.jpg")?.let { fill(Color.WHITE); c.drawBitmap(it, null, RectF(l + 94, t + 3, l + 136, t + 45), p) }
            text(c, hero.name, l + 88, t + 21, 14f, align = Paint.Align.RIGHT, bold = true)
            val state = when { save.hero == i -> "شخصيتك"; save.ownsHero(i) -> hero.look; else -> "${hero.price} ل.س" }
            text(c, state, l + 88, t + 38, 9.5f, if (save.ownsHero(i)) GRAY else GOLD, Paint.Align.RIGHT)
            hit("h$i", l, t, l + 140, t + 48) { game.preview = i }
        }
        val owned = save.ownsHero(shown)
        val label = if (!owned) "اشتري ${HEROES[shown].name} بـ ${HEROES[shown].price} ل.س" else "اختيار ${HEROES[shown].name}"
        button(c, "take", label, w - 304, 304f, w - 20, 344f, true) {
            if (!save.ownsHero(shown)) {
                if (save.money < HEROES[shown].price) { toast("مصاريك ما بتكفي، اشتغل وارجع"); return@button }
                save.money -= HEROES[shown].price
                save.buyHero(shown)
            }
            save.hero = shown
            closePanel()
        }
    }

    private fun cars(c: Canvas) {
        header(c, "الكراج")
        CAR_MODELS.forEachIndexed { i, name ->
            val l = if (i % 2 == 0) w - 160 else w - 304
            val t = 88f + (i / 2) * 50
            rect(c, l, t, l + 140, t + 45, if (wantCar == i) 0xFF14432F.toInt() else CARD, 9f)
            if (wantCar == i) frame(c, l, t, l + 140, t + 45, GOLD, 9f, 2f)
            text(c, name, l + 132, t + 20, 13f, align = Paint.Align.RIGHT, bold = true)
            val state = when { save.car == i -> "سيارتك"; save.ownsCar(i) -> "ملكك"; else -> "${CAR_PRICES[i]} ل.س" }
            text(c, state, l + 132, t + 37, 10.5f, if (save.ownsCar(i)) GRAY else GOLD, Paint.Align.RIGHT)
            icon(c, "car", l + 24, t + 24, 13f, if (wantCar == i) GOLD else GRAY)
            hit("car$i", l, t, l + 140, t + 45) { wantCar = i; game.previewCar = i }
        }
        CAR_COLORS.forEachIndexed { i, color ->
            val x = w - 282 + i * 48
            fill(color or (0xFF shl 24)); c.drawCircle(x, 266f, 16f, p)
            stroke(if (wantColor == i) GOLD else Color.WHITE, if (wantColor == i) 3.5f else 1f); c.drawCircle(x, 266f, 16f, p)
            hit("col$i", x - 20, 246f, x + 20, 286f) { wantColor = i; game.previewColor = i }
        }
        val owned = save.ownsCar(wantCar)
        button(c, "buycar", if (owned) "اعتمد السيارة" else "اشتريها بـ ${CAR_PRICES[wantCar]} ل.س", w - 304, 304f, w - 20, 344f, true) {
            if (!save.ownsCar(wantCar)) {
                if (save.money < CAR_PRICES[wantCar]) { toast("مصاريك ما بتكفي، اشتغل وارجع"); return@button }
                save.money -= CAR_PRICES[wantCar]
                save.buyCar(wantCar)
            }
            save.car = wantCar
            save.color = wantColor
            closePanel()
        }
    }

    private fun missions(c: Canvas) {
        header(c, chapterName(save.mission))
        val now = save.mission
        val first = (now - 1).coerceIn(0, STORY.size - 4)
        for (k in 0..3) {
            val i = first + k
            val m = STORY[i]
            val t = 90f + k * 52
            rect(c, w - 304, t, w - 20, t + 47, CARD, 9f)
            val open = i <= now
            text(c, "${i + 1}. ${if (open) m.title else "مهمة مقفلة"}", w - 30, t + 20, 13f, align = Paint.Align.RIGHT, bold = true)
            val state = when { i < now -> "منجزة"; i == now -> "الحالية، جائزتها ${m.reward} ل.س"; else -> "لسا" }
            text(c, state, w - 30, t + 39, 11f, if (open) GOLD else GRAY, Paint.Align.RIGHT)
            if (!open) icon(c, "lock", w - 284, t + 24, 9f, GRAY)
            else if (m.danger) { rect(c, w - 298, t + 13, w - 250, t + 33, RED, 5f); text(c, "خطرة", w - 274, t + 28, 11f, bold = true) }
        }
        button(c, "go", "العب هلأ", w - 304, 304f, w - 20, 344f, true) { play() }
    }

    private fun about(c: Canvas) {
        header(c, "عن اللعبة")
        listOf("مهمات سورية، الإصدار 1.0.0", "", "الشخصيات والحركات:", "Microsoft Rocketbox، رخصة MIT",
            "© 2020 Microsoft", "حدود الخريطة: Natural Earth", "الأصوات: مولّد Piper، صوت kareem").forEachIndexed { i, t ->
            text(c, t, w - 162, 106f + i * 22, 13f)
        }
        youtube(c, w - 296, 292f, w - 28, 340f)
    }

    /** أوراق نقدية مرسومة حسب محتوى المحفظة */
    private fun wallet(c: Canvas) {
        text(c, "معك ${save.money} ليرة", 156f, 82f, 12f, 0xFFAAB4BD.toInt(), bold = true)
        var rest = save.money
        val values = intArrayOf(500, 200, 100, 50, 25, 10)
        val colors = intArrayOf(0xFF3F6B8E.toInt(), 0xFF6E7F3E.toInt(), 0xFF9A7B3A.toInt(), 0xFFB0672F.toInt(), 0xFF7E4A66.toInt(), 0xFF3F7F6D.toInt())
        for ((i, v) in values.withIndex()) {
            val count = rest / v
            rest %= v
            val l = 24f + (i % 2) * 138
            val t = 90f + (i / 2) * 68
            val alpha = if (count == 0) 0x45 shl 24 else 0xFF shl 24
            rect(c, l, t, l + 126, t + 58, (colors[i] and 0xFFFFFF) or alpha, 4f)
            frame(c, l + 4, t + 4, l + 122, t + 54, 0x90FFFFFF.toInt(), 2f, 1f)
            stroke(0x66FFFFFF, 1f)
            for (k in 1..4) c.drawCircle(l + 30, t + 29, k * 5f, p)
            for (k in 0..11) line(c, l + 30, t + 29, l + 30 + cos(k * 0.5236f) * 20, t + 29 + sin(k * 0.5236f) * 20)
            text(c, "$v", l + 92, t + 30, 24f, bold = true)
            text(c, "ليرة سورية", l + 92, t + 47, 10f)
            text(c, "× $count", l + 30, t + 33, 13f, bold = true)
        }
        if (rest > 0) text(c, "فراطة: $rest ليرة", 156f, 308f, 12f)
    }

    private fun options(c: Canvas) {
        panel(c, w / 2 - 200, 10f, w / 2 + 200, 350f)
        text(c, "الخيارات", w / 2, 48f, 22f, GOLD, bold = true)
        fun toggle(on: Boolean) = if (on) "شغال" else "مطفي"
        val rows = listOf(
            Triple("الدقة", listOf("سلسة", "عالية", "فائقة")[save.quality]) { save.quality = (save.quality + 1) % 3; save.autoQuality = false; host.quality() },
            Triple("ضبط تلقائي للسلاسة", toggle(save.autoQuality)) { save.autoQuality = !save.autoQuality },
            Triple("حد الفريمات", FPS_NAMES[save.fpsCap]) { save.fpsCap = (save.fpsCap + 1) % FPS_CAPS.size },
            Triple("عداد الفريمات", toggle(save.showFps)) { save.showFps = !save.showFps },
            Triple("الوقت", listOf("نهار", "مغرب", "ليل")[save.time]) { save.time = (save.time + 1) % 3 },
            Triple("صوت الكلام", toggle(save.voice)) { save.voice = !save.voice; if (!save.voice) sound.voice("") },
            Triple("الموسيقى", toggle(save.music)) { save.music = !save.music })
        rows.forEachIndexed { i, r ->
            val y = 58f + i * 35
            text(c, r.first, w / 2 + 176, y + 21, 14f, align = Paint.Align.RIGHT)
            button(c, "o$i", r.second, w / 2 - 176, y, w / 2 - 46, y + 30) { r.third() }
        }
        button(c, "done", "رجوع", w / 2 - 70, 306f, w / 2 + 70, 340f, true) { go(back) }
    }

    private fun help(c: Canvas) {
        panel(c, w / 2 - 270, 20f, w / 2 + 270, 340f)
        text(c, "مساعدة", w / 2, 56f, 24f, GOLD, bold = true)
        listOf("حط إصبعك عالشمال بتطلع عصا المشي، وللسواقة نفسها", "اسحب عاليمين لتدوير الكاميرا، وبإصبعين للتكبير",
            "المس أي شخص أو سيارتك بتمشي لعندها لحالك", "زر الكف: احكي وخد الأغراض وافتح الدكان",
            "زر التليفون: المهمة والشغل والبنك ومحلاتك وسيارتك", "السهم الأصفر وعمود الضو هنّ هدفك",
            "الدواير الحمرا بجوبر يعني حجر نازل، ابعد عنها")
            .forEachIndexed { i, t -> text(c, t, w / 2, 90f + i * 28, 14f) }
        button(c, "done", "رجوع", w / 2 - 70, 296f, w / 2 + 70, 330f, true) { go(Screen.MENU) }
    }

    private fun pause(c: Canvas) {
        rect(c, 0f, 0f, w, h, 0xA0000000.toInt())
        text(c, "إيقاف مؤقت", w - 40, 70f, 22f, GOLD, Paint.Align.RIGHT, true)
        title(c, "p0", "متابعة", w - 40, 130f, 36f) { go(Screen.PLAY) }
        title(c, "p1", "الخريطة", w - 40, 180f, 36f) { back = Screen.PAUSE; go(Screen.MAP) }
        title(c, "p2", "الخيارات", w - 40, 230f, 36f) { back = Screen.PAUSE; go(Screen.OPTIONS) }
        title(c, "p3", "القائمة", w - 40, 280f, 36f) { go(Screen.MENU) }
    }

    /** عناوين مايلة لقائمة الإيقاف */
    private fun title(c: Canvas, id: String, label: String, right: Float, y: Float, size: Float, tap: () -> Unit) {
        c.save(); c.rotate(-3f, right, y)
        text(c, label, right, y, size, if (down(id)) GOLD else Color.WHITE, Paint.Align.RIGHT, true)
        c.restore()
        hit(id, right - 170, y - size, right + 6, y + 10) { tap() }
    }

    private fun cine(c: Canvas) {
        rect(c, 0f, 0f, w, 34f, Color.BLACK)
        rect(c, 0f, h - 34, w, h, Color.BLACK)
        caption?.let { line ->
            val rows = wrap(forHero(line.text, save.female), 16f, w - 120)
            val top = h - 48 - rows.size * 22
            rect(c, 40f, top - 24, w - 40, h - 36, 0x99000000.toInt(), 10f)
            text(c, SPEAKER_NAMES[line.who] ?: "", w / 2, top - 4, 14f, GOLD, bold = true)
            rows.forEachIndexed { i, r -> text(c, r, w / 2, top + 20 + i * 22, 16f) }
        }
        button(c, "skip", "تخطي", 14f, 4f, 90f, 30f) { game.post { game.skipCine() } }
    }

    // ---------- أثناء اللعب ----------
    private fun hud(c: Canvas) {
        val o = over
        if (o == null || o is OCall) {
            minimap(c, 66f, 66f, 52f)
            hit("mini", 14f, 14f, 118f, 118f) { back = Screen.PLAY; go(Screen.MAP) }
            round(c, "pause", "pause", 142f, 30f, 17f) { go(Screen.PAUSE) }
            if (o == null) {
                fun app(name: String) {
                    if (save.mission == 0 && save.stage == 0) toast("لسا ما معك تليفون. روح لعند أم محمد")
                    else { game.busy = true; push(OPhone(name)) }
                }
                round(c, "qjobs", "work", 226f, 30f, 17f) { app("jobs") }
                round(c, "qcar", "car", 268f, 30f, 17f) {
                    if (save.mission == 0 && save.stage == 0) toast("لسا ما معك تليفون. روح لعند أم محمد") else game.post { game.summonCar() }
                }
                round(c, "qtime", "sun", 310f, 30f, 17f) { save.time = (save.time + 1) % 3 }
            }
            round(c, "cam", "camera", 184f, 30f, 17f) {
                game.view = (game.view + 1) % 4
                game.camPitch = if (game.view == 1) 0.12f else 0.22f
                toast("المنظور: ${arrayOf("خلف الظهر", "أول شخص", "وجه الشخصية", "من فوق")[game.view]}")
            }
            if (game.dangerNow()) {
                rect(c, 18f, 126f, 118f, 136f, 0xAA000000.toInt(), 4f)
                rect(c, 18f, 126f, 18f + game.health, 136f, if (game.health > 50) GREEN else RED, 4f)
                text(c, "انتبه! حجار", 68f, 152f, 12f, RED, bold = true)
            }
            if (save.showFps) text(c, "${game.fps.roundToInt()} FPS", 68f, if (game.dangerNow()) 168f else 134f, 13f, GOLD, bold = true)
            status(c)
        }
        when (o) {
            null -> controls(c)
            is OTalk -> dialog(c, o)
            is OChoose -> chooser(c, o)
            is OCall -> { stick(c); ringing(c, o) }
            is OPhone -> phoneScreen(c, o)
            is OShop -> shopPanel(c, o.shop)
            is OReward -> rewardCard(c, o)
        }
    }

    private fun status(c: Canvas) {
        rect(c, w - 170, 10f, w - 10, 44f, 0xB00B1C15.toInt(), 16f)
        icon(c, "coin", w - 28, 27f, 11f, COIN)
        text(c, "${save.money} ل.س", w - 46, 33f, 17f, align = Paint.Align.RIGHT, bold = true)
        level(c, w - 130, 46f, 118f, Paint.Align.RIGHT)
        val goal = game.goal()
        val dist = if (goal != null) "  (${hypot(goal[0] - game.player.x, goal[1] - game.player.z).toInt()} م)" else ""
        val objective = game.objective()
        if (objective.isNotEmpty()) {
            val rows = wrap(forHero(objective, save.female) + dist, 13f, 240f)
            rect(c, w - 266, 72f, w - 10, 80f + rows.size * 18, 0x80101418.toInt(), 8f)
            rows.forEachIndexed { i, r -> text(c, r, w - 18, 88f + i * 18, 13f, align = Paint.Align.RIGHT) }
        }
        val left = game.timeLeft()
        if (left >= 0) {
            rect(c, w / 2 - 40, 10f, w / 2 + 40, 46f, INK, 10f)
            text(c, "%d:%02d".format(left / 60, left % 60), w / 2, 36f, 22f, if (left < 15) RED else GOLD, bold = true)
        }
    }

    private fun controls(c: Canvas) {
        stick(c)
        val x = w - 62
        val y = h - 66
        round(c, "phone", "phone", w - 34, 164f, 24f) {
            if (save.mission == 0 && save.stage == 0) toast("لسا ما معك تليفون. روح لعند أم محمد")
            else { game.busy = true; push(OPhone("home")) }
        }
        if (game.driving) {
            round(c, "carx", "exit", x, y, 38f) { game.post { game.toggleCar() } }
            round(c, "horn", "horn", x - 84, y + 10, 27f) { sound.play("horn") }
            round(c, "light", "light", x - 6, y - 76, 25f, game.lights) { game.lights = !game.lights }
            round(c, "run", "run", x - 76, y - 54, 28f, game.running) { game.running = !game.running }
        } else {
            val action = game.action()
            if (action != null) {
                round(c, "act", when (action) { "shop" -> "shop"; "talk" -> "speaker"; else -> "hand" }, x, y, 38f, true) { game.post { game.interact() } }
            } else round(c, "act", "hand", x, y, 38f) { game.post { game.interact() } }
            round(c, "jump", "jump", x - 84, y + 14, 27f) { game.post { game.jump() } }
            round(c, "run", "run", x - 4, y - 78, 27f, game.running) { game.running = !game.running }
            round(c, "crouch", "crouch", x - 72, y - 56, 25f, game.crouch) { game.crouch = !game.crouch }
            if (game.carNear()) round(c, "car", "steer", x - 150, y + 14, 30f, true) { game.post { game.toggleCar() } }
        }
    }

    /** عصا المشي الدائرية: بتطلع وين ما حطيت إصبعك */
    private fun stick(c: Canvas) {
        val active = padId >= 0
        val x = if (active) padBaseX else 102f
        val y = if (active) padBaseY else h - 90
        fill(if (active) 0x40FFFFFF else 0x22FFFFFF); c.drawCircle(x, y, 56f, p)
        stroke(if (active) 0xCCFFFFFF.toInt() else 0x77FFFFFF, 2.2f); c.drawCircle(x, y, 56f, p)
        var jx = game.joyX
        var jy = game.joyY
        val len = hypot(jx, jy)
        if (len > 1f) { jx /= len; jy /= len }
        fill(0x55000000); c.drawCircle(x + jx * 42, y + jy * 42 + 3, 25f, p)
        fill(if (active) 0xF0FFFFFF.toInt() else 0xA0FFFFFF.toInt()); c.drawCircle(x + jx * 42, y + jy * 42, 24f, p)
        stroke(GOLD, 2.5f); c.drawCircle(x + jx * 42, y + jy * 42, 17f, p)
    }

    private fun next(o: OTalk) {
        if (o.i < o.lines.size - 1) { o.i++; say(o) }
        else {
            sound.voice("")
            val done = o.done
            close(false)
            game.post(done)
        }
    }

    private fun dialog(c: Canvas, o: OTalk) {
        val line = Lines.get(o.lines[o.i], save.female)
        val rows = wrap(forHero(line.text, save.female), 17f, min(520f, w - 80))
        val top = h - 78 - rows.size * 24
        rect(c, 30f, top - 34, w - 30, h - 10, 0xE007130F.toInt(), 16f)
        rect(c, w / 2 - 26, top - 34, w / 2 + 26, top - 30, GOLD, 2f)
        text(c, SPEAKER_NAMES[line.who] ?: "", w / 2, top - 8, 16f, GOLD, bold = true)
        rows.forEachIndexed { i, r -> text(c, r, w / 2, top + 20 + i * 24, 17f) }
        hit("box", 30f, top - 34, w - 30, h - 50) { next(o) }
        button(c, "ok", if (o.i < o.lines.size - 1) "التالي" else "تمام", w / 2 - 64, h - 48, w / 2 + 64, h - 16, true) { next(o) }
    }

    private fun chooser(c: Canvas, o: OChoose) {
        val l = w / 2 - 210
        rect(c, l, 96f, w / 2 + 210, 346f, 0xE80B0F13.toInt(), 16f)
        text(c, o.name, w / 2, 124f, 17f, GOLD, bold = true)
        wrap(forHero(o.text, save.female), 15f, 380f).forEachIndexed { i, r -> text(c, r, w / 2, 150f + i * 20, 15f) }
        o.choices.forEachIndexed { i, choice ->
            val t = 188f + i * 50
            button(c, "ch$i", forHero(choice, save.female), l + 24, t, w / 2 + 186, t + 42) {
                close(false)
                game.post { o.pick(i) }
            }
        }
    }

    private fun answer(o: OCall) {
        close(false)
        game.post(o.accept)
    }

    private fun decline(o: OCall) {
        close(false)
        game.post(o.decline)
    }

    /** صورة مرسومة للمتصل */
    private fun avatar(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        fill(color); c.drawCircle(x, y, r, p)
        fill(0xFFF0D8C0.toInt()); c.drawCircle(x, y - r * 0.18f, r * 0.36f, p)
        fill(0xFFF4F4F0.toInt()); c.drawArc(x - r * 0.66f, y + r * 0.28f, x + r * 0.66f, y + r * 1.5f, 180f, 180f, true, p)
        stroke(GOLD, 2f); c.drawCircle(x, y, r, p)
    }

    private fun device(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        rect(c, l - 8, t - 8, r + 8, b + 8, 0xFF05070A.toInt(), 30f)
        frame(c, l - 8, t - 8, r + 8, b + 8, 0xFF5A646E.toInt(), 30f, 2f)
        rect(c, l, t, r, b, 0xFF111A24.toInt(), 22f)
        rect(c, (l + r) / 2 - 24, t - 4, (l + r) / 2 + 24, t + 8, 0xFF05070A.toInt(), 6f)
    }

    private fun ringing(c: Canvas, o: OCall) {
        val shake = if (System.currentTimeMillis() % 1400 < 500) sin(System.currentTimeMillis() / 18.0).toFloat() * 2.5f else 0f
        val l = w - 210 + shake
        val r = w - 40 + shake
        device(c, l, 82f, r, 344f)
        val mid = (l + r) / 2
        text(c, "اتصال مهم", mid, 112f, 13f, GOLD, bold = true)
        avatar(c, mid, 168f, 36f, 0xFF35506B.toInt())
        wrap(NPCS.getValue(o.npc).name, 17f, 150f).forEachIndexed { i, t -> text(c, t, mid, 232f + i * 22, 17f, bold = true) }
        fill(GREEN); c.drawCircle(mid + 40, 300f, 28f, p)
        icon(c, "call", mid + 40, 300f, 15f)
        hit("answer", mid + 8, 268f, mid + 72, 332f) { answer(o) }
        fill(RED); c.drawCircle(mid - 40, 300f, 28f, p)
        icon(c, "close", mid - 40, 300f, 13f)
        hit("decline", mid - 72, 268f, mid - 8, 332f) { decline(o) }
        stick(c)
    }

    private fun appIcon(c: Canvas, id: String, icon: String, label: String, x: Float, y: Float, color: Int, tap: () -> Unit) {
        rect(c, x - 27, y - 27, x + 27, y + 27, if (down(id)) Color.WHITE else color, 13f)
        icon(c, icon, x, y, 15f, if (down(id)) color else Color.WHITE)
        text(c, label, x, y + 43, 11f, bold = true)
        hit(id, x - 32, y - 30, x + 32, y + 48) { tap() }
    }

    private fun phoneScreen(c: Canvas, o: OPhone) {
        rect(c, 0f, 0f, w, h, 0x66000000)
        val l = w / 2 - 140
        val r = w / 2 + 140
        device(c, l, 18f, r, 342f)
        val mid = w / 2
        val title = when (o.app) { "mission" -> "المهمة"; "jobs" -> "شغل"; "bank" -> "البنك"; "shops" -> "محلاتي"; "friends" -> "الأصحاب"; "daily" -> "تحديات اليوم"; else -> "تليفونك" }
        text(c, title, mid, 48f, 17f, GOLD, bold = true)
        round(c, "pclose", "close", r - 22, 40f, 13f) { close() }
        if (o.app != "home") round(c, "pback", "back", l + 22, 40f, 13f) { o.app = "home" }
        when (o.app) {
            "home" -> {
                val xs = floatArrayOf(mid + 86, mid, mid - 86)
                appIcon(c, "a0", "list", "المهمة", xs[0], 96f, 0xFFC8862A.toInt()) { o.app = "mission" }
                appIcon(c, "a1", "work", "شغل", xs[1], 96f, 0xFF2E7BC4.toInt()) { o.app = "jobs" }
                appIcon(c, "a2", "bank", "البنك", xs[2], 96f, GREEN) { o.app = "bank" }
                appIcon(c, "a3", "shop", "محلاتي", xs[0], 180f, 0xFF9A4FB0.toInt()) { o.app = "shops" }
                appIcon(c, "a4", "person", "الأصحاب", xs[1], 180f, 0xFF2A9D9A.toInt()) { o.app = "friends" }
                appIcon(c, "a5", "map", "الخريطة", xs[2], 180f, 0xFF4A6FD0.toInt()) { close(); back = Screen.PLAY; go(Screen.MAP) }
                appIcon(c, "a6", "car", "جيب سيارتي", xs[0], 264f, RED) { close(); game.post { game.summonCar() } }
                appIcon(c, "a7", "gift", "اليومي", xs[1], 264f, 0xFFD0567A.toInt()) { o.app = "daily" }
                appIcon(c, "a8", "light", "الوقت", xs[2], 264f, 0xFF5A6674.toInt()) { save.time = (save.time + 1) % 3 }
            }
            "mission" -> {
                val m = game.mission()
                if (m == null) text(c, "خلصت القصة كلها", mid, 120f, 16f, bold = true)
                else {
                    text(c, "${save.mission + 1} من ${STORY.size}: ${m.title}", mid, 88f, 15f, bold = true)
                    rect(c, mid - 44, 100f, mid + 44, 124f, if (m.danger) RED else GREEN, 7f)
                    text(c, if (m.danger) "مهمة خطرة" else "مهمة سهلة", mid, 117f, 12f, bold = true)
                    wrap(forHero(game.objective(), save.female), 13f, 240f).forEachIndexed { i, t -> text(c, t, mid, 152f + i * 20, 13f) }
                    text(c, "الجائزة: ${m.reward} ليرة", mid, 232f, 14f, GOLD, bold = true)
                    if (game.step() is Call) button(c, "callnow", "استقبل الاتصال هلأ", l + 30, 270f, r - 30, 310f, true) { close(); game.post { game.callNow() } }
                }
            }
            "jobs" -> {
                JOB_NAMES.forEachIndexed { i, name ->
                    val t = 62f + i * 42
                    rect(c, l + 10, t, r - 10, t + 39, CARD, 9f)
                    frame(c, l + 10, t, r - 10, t + 39, 0x803BD68A.toInt(), 9f, 1f)
                    text(c, name, r - 18, t + 17, 12.5f, align = Paint.Align.RIGHT, bold = true)
                    text(c, forHero(JOB_INFO[i], save.female), r - 18, t + 32, 9f, GRAY, Paint.Align.RIGHT)
                    button(c, "job$i", "ابدأ", l + 16, t + 8, l + 68, t + 32) { close(); game.post { game.startJob(i) } }
                }
                if (game.job != null) button(c, "cancel", "الغي الشغلة الحالية", l + 40, 315f, r - 40, 339f) { close(); game.post { game.cancelJob() } }
            }
            "bank" -> {
                rect(c, l + 16, 70f, r - 16, 148f, 0xFF1F6B45.toInt(), 12f)
                text(c, "رصيدك", mid, 96f, 13f, 0xFFD0F0DC.toInt())
                text(c, "${save.money} ل.س", mid, 130f, 28f, bold = true)
                val step = game.step()
                if (step is Pay) {
                    text(c, "مطلوب: ${step.amount} ليرة للعم سعيد", mid, 182f, 13f, GOLD, bold = true)
                    button(c, "pay", "حوّل ${step.amount} ليرة", l + 30, 200f, r - 30, 242f, true) { close(); game.post { game.transfer(step.npc) } }
                    text(c, "إذا ناقصك، افتح تطبيق الشغل", mid, 270f, 11f, GRAY)
                } else {
                    button(c, "gift", "حوّل 100 ليرة هدية لصاحب", l + 30, 200f, r - 30, 242f) { game.post { game.transfer("abdo") } }
                    text(c, "الهدية بتعطيك خبرة", mid, 270f, 11f, GRAY)
                }
            }
            "shops" -> SHOPS.forEachIndexed { i, shop ->
                val t = 64f + i * 68
                rect(c, l + 12, t, r - 12, t + 62, CARD, 10f)
                text(c, shop.name, r - 22, t + 22, 12.5f, align = Paint.Align.RIGHT, bold = true)
                val owned = save.owns(i)
                text(c, if (owned) "بضاعة ${save.stock(i)}، غلّة ${save.till(i)} ل.س" else "للبيع: ${shop.price} ل.س", r - 22, t + 47, 11f, GOLD, Paint.Align.RIGHT)
                button(c, "shop$i", if (owned) "دير" else "دلّني", l + 20, t + 30, l + 78, t + 56) {
                    if (owned) show(OShop(i))
                    else { close(); game.post { game.waypoint = floatArrayOf(shop.x, shop.z) }; toast("حطّينا لك علامة") }
                }
            }
            "friends" -> listOf("um", "shadi", "abdo", "rima", "saeed").forEachIndexed { i, key ->
                val t = 62f + i * 54
                rect(c, l + 12, t, r - 12, t + 49, CARD, 10f)
                avatar(c, r - 38, t + 25, 18f, 0xFF35506B.toInt())
                text(c, NPCS.getValue(key).name, r - 64, t + 30, 12.5f, align = Paint.Align.RIGHT, bold = true)
                fill(GREEN); c.drawCircle(l + 40, t + 25, 17f, p)
                icon(c, "call", l + 40, t + 25, 9f)
                hit("f$i", l + 12, t, l + 68, t + 49) { show(OTalk(listOf(game.tip(key))) {}) }
            }
            "daily" -> {
                DAILY_NAMES.forEachIndexed { i, name ->
                    val t = 68f + i * 66
                    rect(c, l + 12, t, r - 12, t + 58, CARD, 10f)
                    val v = save.daily(i)
                    val goal = DAILY_GOALS[i]
                    text(c, name, r - 22, t + 23, 13f, align = Paint.Align.RIGHT, bold = true)
                    text(c, if (v >= goal) "خلص، أخدت $DAILY_REWARD" else "$v / $goal", l + 22, t + 23, 11f, if (v >= goal) GREEN else GOLD, Paint.Align.LEFT, true)
                    rect(c, l + 22, t + 38, r - 22, t + 45, 0x66000000, 3f)
                    rect(c, l + 22, t + 38, l + 22 + (r - l - 44) * v / goal, t + 45, GOLD, 3f)
                }
                text(c, "أيام ورا بعض: ${save.streak}", mid, 290f, 15f, GOLD, bold = true)
                text(c, "ارجع بكرا وبتكبر مكافأتك", mid, 314f, 11f, GRAY)
            }
        }
    }

    private fun shopPanel(c: Canvas, i: Int) {
        rect(c, 0f, 0f, w, h, 0x88000000.toInt())
        val l = w / 2 - 220
        val r = w / 2 + 220
        rect(c, l, 30f, r, 334f, 0xF207130F.toInt(), 18f)
        frame(c, l, 30f, r, 334f, GOLD, 18f, 1.2f)
        val shop = SHOPS[i]
        text(c, shop.name, w / 2, 64f, 20f, GOLD, bold = true)
        round(c, "sclose", "close", l + 26, 56f, 14f) { close() }
        text(c, "معك ${save.money} ليرة", r - 20, 92f, 13f, GRAY, Paint.Align.RIGHT)
        if (!save.owns(i)) {
            icon(c, "shop", w / 2, 144f, 36f, GOLD)
            text(c, "اشتريه وعبّيه بضاعة، وبيبيع لحاله حتى وإنت بعيد", w / 2, 214f, 13f)
            button(c, "buyshop", "اشتري المحل بـ ${shop.price} ل.س", l + 90, 250f, r - 90, 296f, true) { game.post { game.buyShop(i) } }
            return
        }
        fun stat(x: Float, label: String, value: String) {
            rect(c, x - 62, 104f, x + 62, 166f, CARD, 10f)
            text(c, value, x, 134f, 20f, bold = true)
            text(c, label, x, 155f, 11f, GRAY)
        }
        stat(w / 2 + 138, "البضاعة", "${save.stock(i)}/60")
        stat(w / 2, "الغلّة ل.س", "${save.till(i)}")
        stat(w / 2 - 138, "المستوى", "${save.upgrade(i)}/3")
        val level = save.priceLevel(i)
        button(c, "price", "السعر: ${PRICE_NAMES[level]} (${sellPrice(i, level)} ل.س)", w / 2 + 6, 184f, r - 20, 224f) { save.setPriceLevel(i, (level + 1) % 3) }
        button(c, "stock", "عبّي 20 قطعة بـ ${20 * shop.unit}", l + 20, 184f, w / 2 - 6, 224f) { game.post { game.restock(i) } }
        button(c, "collect", "لمّ الغلّة", w / 2 + 6, 236f, r - 20, 276f, true) { game.post { game.collect(i) } }
        val cost = if (save.upgrade(i) >= 3) "المحل بأعلى مستوى" else "وسّع المحل بـ ${game.upgradeCost(i)}"
        button(c, "up", cost, l + 20, 236f, w / 2 - 6, 276f) { game.post { game.upgrade(i) } }
        text(c, "السعر الرخيص بيبيع أسرع، والغالي بيربّح أكتر", w / 2, 312f, 12f, GRAY)
    }

    private fun rewardCard(c: Canvas, o: OReward) {
        rect(c, 0f, 0f, w, h, 0x99000000.toInt())
        val l = w / 2 - 190
        val r = w / 2 + 190
        rect(c, l, 66f, r, 300f, 0xF507130F.toInt(), 18f)
        frame(c, l, 66f, r, 300f, GOLD, 18f, 2f)
        text(c, "تمت المهمة", w / 2, 120f, 32f, GOLD, bold = true)
        text(c, o.title, w / 2, 158f, 17f, bold = true)
        icon(c, "coin", w / 2 + 70, 198f, 14f, COIN)
        text(c, "+${o.money} ليرة", w / 2 + 46, 205f, 22f, align = Paint.Align.RIGHT, bold = true)
        text(c, "+${o.xp} خبرة   |   المستوى ${save.level}", w / 2, 236f, 13f, GRAY)
        button(c, "rok", "كفّي", w / 2 - 70, 254f, w / 2 + 70, 290f, true) { close() }
    }

    // ---------- الخرائط ----------
    private fun minimap(c: Canvas, cx: Float, cy: Float, r: Float) {
        val k = r / 55f
        val px = game.player.x
        val pz = game.player.z
        c.save()
        val clip = Path(); clip.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(clip)
        rect(c, cx - r, cy - r, cx + r, cy + r, 0xD0303438.toInt())
        for (d in DISTRICTS) {
            val x = cx + (d.x - px) * k
            val y = cy + (d.z - pz) * k
            rect(c, x - 44 * k, y - 44 * k, x + 44 * k, y + 44 * k, tintOf(d), 3f)
        }
        for (b in game.blocks) {
            if (b.x1 - b.x0 < 3f || b.z1 - b.z0 < 3f || b.x1 < px - 56 || b.x0 > px + 56 || b.z1 < pz - 56 || b.z0 > pz + 56) continue
            rect(c, cx + (b.x0 - px) * k, cy + (b.z0 - pz) * k, cx + (b.x1 - px) * k, cy + (b.z1 - pz) * k, 0xFFB9B2A4.toInt())
        }
        fun dot(x: Float, z: Float, color: Int, size: Float, clamp: Boolean = false) {
            var dx = (x - px) * k
            var dy = (z - pz) * k
            val len = hypot(dx, dy)
            if (len > r - 6) { if (!clamp) return; dx *= (r - 6) / len; dy *= (r - 6) / len }
            fill(color); c.drawCircle(cx + dx, cy + dy, size, p)
        }
        SHOPS.forEachIndexed { i, s -> dot(s.x, s.z, if (save.owns(i)) GREEN else 0xFF8FB8D8.toInt(), 3f) }
        for (n in game.npcs.entries) if (n.key != "villain") dot(n.value.x, n.value.z, Color.WHITE, 2.4f)
        dot(game.car.x, game.car.z, 0xFFE04040.toInt(), 3.8f, true)
        game.goal()?.let { dot(it[0], it[1], GOLD, 5f, true) }
        c.restore()
        stroke(GOLD, 3f); c.drawCircle(cx, cy, r, p)
        stroke(0x99FFFFFF.toInt(), 1f); c.drawCircle(cx, cy, r + 3, p)
        c.save(); c.rotate(180f - Math.toDegrees(game.player.yaw.toDouble()).toFloat(), cx, cy)
        fill(Color.WHITE)
        val a = Path(); a.moveTo(cx, cy - 8); a.lineTo(cx + 6, cy + 6); a.lineTo(cx, cy + 3); a.lineTo(cx - 6, cy + 6); a.close()
        c.drawPath(a, p); c.restore()
    }

    private fun tintOf(d: District) = when (DISTRICTS.indexOf(d)) {
        0 -> 0xFF5C7A52.toInt(); 2 -> 0xFF6E5A4E.toInt(); 3 -> 0xFF4E6E7E.toInt(); 4 -> 0xFF8A7650.toInt()
        7 -> 0xFF86623E.toInt(); 8 -> 0xFF7E5A50.toInt(); else -> 0xFF626A74.toInt()
    }

    private fun map(c: Canvas) {
        rect(c, 0f, 0f, w, h, 0xFF0B1218.toInt())
        if (syria) syriaMap(c) else cityMap(c)
        button(c, "back", "رجوع", 10f, 8f, 76f, 38f) { go(back) }
        button(c, "city", "دمشق", 84f, 8f, 150f, 38f, !syria) { syria = false; picked = -1 }
        button(c, "syria", "سوريا", 156f, 8f, 222f, 38f, syria) { syria = true; picked = -1 }
    }

    /** رسمة صغيرة لمعلم كل منطقة */
    private fun landmark(c: Canvas, i: Int, x: Float, y: Float, r: Float) {
        stroke(Color.WHITE, r * 0.14f)
        fun l(a: Float, b: Float, d: Float, e: Float) = line(c, x + a * r, y + b * r, x + d * r, y + e * r)
        when (i) {
            0 -> { c.drawCircle(x, y - r * 0.35f, r * 0.55f, p); l(0f, 0.2f, 0f, 0.9f) }
            1 -> { l(-0.9f, 0.7f, 0.9f, 0.7f); l(-0.7f, 0.7f, -0.7f, -0.2f); l(0.7f, 0.7f, 0.7f, -0.2f); l(-0.8f, -0.2f, 0f, -0.8f); l(0f, -0.8f, 0.8f, -0.2f); c.drawCircle(x, y + r * 0.1f, r * 0.22f, p) }
            2 -> { l(-0.9f, 0.8f, -0.9f, -0.5f); l(-0.9f, -0.5f, -0.4f, -0.2f); l(-0.4f, -0.2f, -0.1f, -0.8f); l(-0.1f, -0.8f, 0.3f, 0.1f); l(0.3f, 0.1f, 0.9f, -0.1f); l(0.9f, -0.1f, 0.9f, 0.8f); l(-0.9f, 0.8f, 0.9f, 0.8f) }
            // السيف الدمشقي: نصلة وجناحين وقاعدة وحدة
            3 -> {
                stroke(GOLD, r * 0.13f)
                val half = floatArrayOf(0f, -1f, .08f, 0f, .14f, .33f, .25f, .47f, .46f, .55f, .28f, .65f, .16f, .8f, .12f, 1f)
                val path = Path()
                path.moveTo(x, y - r)
                for (k in 1 until half.size / 2) path.lineTo(x + half[k * 2] * r, y + half[k * 2 + 1] * r)
                for (k in half.size / 2 - 1 downTo 1) path.lineTo(x - half[k * 2] * r, y + half[k * 2 + 1] * r)
                path.close()
                c.drawPath(path, p)
                c.drawCircle(x, y + r * 0.57f, r * 0.14f, p)
            }
            4 -> { c.drawArc(x - r * 0.6f, y - r * 0.5f, x + r * 0.6f, y + r * 0.7f, 180f, 180f, false, p); l(-0.6f, 0.1f, -0.6f, 0.8f); l(0.6f, 0.1f, 0.6f, 0.8f); l(-0.6f, 0.8f, 0.6f, 0.8f); l(0.95f, 0.8f, 0.95f, -0.8f); l(0f, -0.5f, 0f, -0.9f) }
            5 -> { l(-0.8f, 0.8f, -0.8f, -0.1f); l(0.8f, 0.8f, 0.8f, -0.1f); c.drawArc(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.6f, 180f, 180f, false, p); l(-0.4f, 0.8f, -0.4f, 0.1f); l(0.4f, 0.8f, 0.4f, 0.1f) }
            6 -> { for (k in -1..1) { val h2 = if (k == 0) -0.9f else -0.4f; l(k * 0.6f - 0.2f, 0.8f, k * 0.6f - 0.2f, h2); l(k * 0.6f + 0.2f, 0.8f, k * 0.6f + 0.2f, h2); l(k * 0.6f - 0.2f, h2, k * 0.6f + 0.2f, h2) } }
            7 -> { for (k in -1..1) l(k * 0.55f, 0.8f, k * 0.55f, -0.35f); l(-0.8f, -0.35f, 0.8f, -0.35f); c.drawArc(x - r * 0.8f, y - r * 0.95f, x + r * 0.8f, y + r * 0.25f, 180f, 180f, false, p) }
            else -> { c.drawArc(x - r * 0.8f, y - r * 0.6f, x + r * 0.8f, y + r * 0.7f, 0f, 180f, false, p); l(-0.9f, 0.05f, 0.9f, 0.05f); l(-0.3f, -0.3f, -0.15f, -0.75f); l(0.25f, -0.3f, 0.4f, -0.75f) }
        }
    }

    private fun cityMap(c: Canvas) {
        val side = min(h - 52, w - 270)
        val ox = (w - 250 - side) / 2
        val oy = 44f
        val k = side / 320f
        fun x(v: Float) = ox + (v + 160) * k
        fun y(v: Float) = oy + (v + 160) * k
        rect(c, ox, oy, ox + side, oy + side, 0xFF2A3036.toInt(), 8f)
        for (r in intArrayOf(-150, -50, 50, 150)) {
            rect(c, x(r - 4f), oy, x(r + 4f), oy + side, 0xFF4A525A.toInt())
            rect(c, ox, y(r - 4f), ox + side, y(r + 4f), 0xFF4A525A.toInt())
        }
        val sel = if (picked < 0) DISTRICTS.indexOf(districtAt(game.player.x, game.player.z)) else picked
        DISTRICTS.forEachIndexed { i, d ->
            val l = x(d.x - 44); val t = y(d.z - 44); val r = x(d.x + 44); val b = y(d.z + 44)
            rect(c, l, t, r, b, tintOf(d), 6f)
            if (i == sel) frame(c, l, t, r, b, GOLD, 6f, 2.5f)
            landmark(c, i, (l + r) / 2, (t + b) / 2 - 8, 15f)
            text(c, d.name, (l + r) / 2, b - 8, 11f, bold = true)
        }
        SHOPS.forEachIndexed { i, s ->
            fill(if (save.owns(i)) GREEN else 0xFF2E7BC4.toInt()); c.drawCircle(x(s.x), y(s.z), 5.5f, p)
            icon(c, "shop", x(s.x), y(s.z), 4f)
        }
        icon(c, "car", x(game.car.x), y(game.car.z), 9f, 0xFFFF6A5A.toInt())
        game.goal()?.let { icon(c, "pin", x(it[0]), y(it[1]) - 7, 10f, GOLD) }
        c.save(); c.rotate(180f - Math.toDegrees(game.player.yaw.toDouble()).toFloat(), x(game.player.x), y(game.player.z))
        fill(Color.WHITE)
        val a = Path(); val px = x(game.player.x); val py = y(game.player.z)
        a.moveTo(px, py - 9); a.lineTo(px + 6, py + 7); a.lineTo(px, py + 3); a.lineTo(px - 6, py + 7); a.close()
        c.drawPath(a, p); c.restore()

        hit("map", ox, oy, ox + side, oy + side) {}
        mapTap = { tx, ty ->
            val wx = (tx - ox) / k - 160
            val wz = (ty - oy) / k - 160
            picked = DISTRICTS.indexOf(districtAt(wx, wz))
        }

        val l = w - 250
        rect(c, l, 8f, w - 10, h - 8, 0xF2141C24.toInt(), 14f)
        val mid = (l + w - 10) / 2
        val d = DISTRICTS[sel]
        text(c, d.name, mid, 40f, 20f, GOLD, bold = true)
        landmark(c, sel, mid, 92f, 30f)
        wrap(d.about, 13f, 210f).forEachIndexed { i, t -> text(c, t, mid, 148f + i * 20, 13f) }
        val here = districtAt(game.player.x, game.player.z) === d
        if (here) text(c, "إنت هون", mid, 204f, 14f, GREEN, bold = true)
        button(c, "mark", "حط علامة", l + 20, 224f, w - 30, 260f) {
            game.post { game.waypoint = floatArrayOf(d.x + 8, d.z + 46) }; toast("حطّينا لك علامة")
        }
        if (!here) button(c, "taxi", "تكسي لهونيك بـ 50 ل.س", l + 20, 270f, w - 30, 310f, true) {
            val i = sel
            game.post { if (game.travel(i)) game.ui.toast("وصلت على ${DISTRICTS[i].name}") }
            go(Screen.PLAY)
        }
        text(c, "المس أي منطقة على الخريطة", mid, h - 20, 11f, GRAY)
    }

    // ---------- خريطة سوريا ----------
    private class Town(val gov: Int, val lon: Float, val lat: Float, val name: String)
    private val shapes = Array(GOV_NAMES.size) { ArrayList<FloatArray>() }
    private val towns = ArrayList<Town>()

    init {
        context.assets.open("map.txt").bufferedReader().forEachLine { row ->
            val f = row.split("|")
            if (f.size < 3) return@forEachLine
            val g = f[1].toInt()
            val n = f[2].split(" ").map { it.toFloat() }
            if (f[0] == "G") shapes[g].add(n.toFloatArray()) else towns.add(Town(g, n[0], n[1], f[3]))
        }
    }

    /** إسقاط الخريطة: مركز (طول، عرض) على نقطة الشاشة بمقياس k */
    private class View2(val lon: Float, val lat: Float, val cx: Float, val cy: Float, val k: Float) {
        fun x(v: Float) = cx + (v - lon) * k
        fun y(v: Float) = cy - (v - lat) * k * 1.22f
    }

    private fun gov(c: Canvas, g: Int, m: View2, color: Int, edge: Int, width: Float) {
        val paths = shapes[g].map { ring ->
            Path().apply {
                for (i in ring.indices step 2) if (i == 0) moveTo(m.x(ring[0]), m.y(ring[1])) else lineTo(m.x(ring[i]), m.y(ring[i + 1]))
                close()
            }
        }
        // الحدود أولًا ثم التعبئة فوقها، فتختفي الخطوط الداخلية بين أجزاء المحافظة
        stroke(edge, width); paths.forEach { c.drawPath(it, p) }
        fill(color); paths.forEach { c.drawPath(it, p) }
    }

    private fun inGov(g: Int, lon: Float, lat: Float) = shapes[g].any { r ->
        var inside = false
        var j = r.size - 2
        for (i in r.indices step 2) {
            if ((r[i + 1] > lat) != (r[j + 1] > lat) && lon < (r[j] - r[i]) * (lat - r[i + 1]) / (r[j + 1] - r[i + 1]) + r[i]) inside = !inside
            j = i
        }
        inside
    }

    private fun syriaMap(c: Canvas) {
        val sel = picked.coerceAtLeast(0)
        val panelRight = w - 250
        val whole = View2(39f, 34.75f, panelRight / 2, h / 2 + 20, min((panelRight - 20) / 6.9f, (h - 56) / 6.3f))
        val order = GOV_NAMES.indices.sortedBy { if (it == 0) 2 else if (it == sel) 1 else 0 }
        for (g in order) gov(c, g, whole, if (g == 0) 0xFFA87B1C.toInt() else if (g % 2 == 0) 0xFF2B353E.toInt() else 0xFF35414B.toInt(),
            if (g == sel) GOLD else 0xFF93A0AA.toInt(), if (g == sel) 5f else 2.2f)
        GOV_NAMES.forEachIndexed { i, name ->
            val town = towns.firstOrNull { it.gov == i } ?: return@forEachIndexed
            val x = whole.x(town.lon) + LABEL_DX[i]
            val y = whole.y(town.lat) + LABEL_DY[i]
            if (i == 0) icon(c, "pin", x, y - 10, 8f, 0xFFFF5A4E.toInt()) else icon(c, "lock", x, y - 9, 4.5f, 0xFFC9D0D6.toInt())
            text(c, name, x, y + 6, 10.5f, if (i == sel) GOLD else Color.WHITE, bold = true)
            if (i != 0 && i != 1) text(c, "قيد التطوير", x, y + 17, 8f, 0xFF93A0AA.toInt())
        }
        hit("map", 0f, 44f, panelRight, h) {}
        mapTap = { tx, ty ->
            val lon = whole.lon + (tx - whole.cx) / whole.k
            val lat = whole.lat - (ty - whole.cy) / (whole.k * 1.22f)
            val damascus = towns.first { it.gov == 0 }
            val near = hypot(tx - whole.x(damascus.lon), ty - whole.y(damascus.lat)) < 12f
            val g = if (near) 0 else GOV_NAMES.indices.firstOrNull { it != 0 && inGov(it, lon, lat) }
            if (g != null) picked = g
        }
        val l = w - 250
        rect(c, l, 8f, w - 10, h - 8, 0xF2141C24.toInt(), 14f)
        val mid = (l + w - 10) / 2
        text(c, "محافظة ${GOV_NAMES[sel]}", mid, 46f, 20f, GOLD, bold = true)
        if (sel == 0) {
            landmark(c, 3, mid, 126f, 48f)
            text(c, "مفتوحة وجاهزة للعب", mid, 206f, 14f, GREEN, bold = true)
            text(c, "${DISTRICTS.size} مناطق و${STORY.size} مهمات", mid, 230f, 13f)
            button(c, "open", "افتح خريطة دمشق", l + 20, 270f, w - 30, 310f, true) { syria = false; picked = -1 }
        } else {
            icon(c, "lock", mid, 122f, 34f, 0xFFC9D0D6.toInt())
            text(c, "قيد التطوير", mid, 206f, 24f, bold = true)
            wrap("عم نشتغل عليها، ورح تنفتح بتحديث جاي", 13f, 210f).forEachIndexed { i, t -> text(c, t, mid, 236f + i * 20, 13f, GRAY) }
        }
        text(c, "الحدود: Natural Earth", mid, h - 18, 10f, GRAY)
    }

    // ---------- اللمس ----------
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        val id = e.getPointerId(i)
        val x = e.getX(i) / s
        val y = e.getY(i) / s
        val free = screen == Screen.PLAY && (over == null || over is OCall)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // أول إصبع على الشاشة: منمسح أي لمسة معلّقة
                if (e.actionMasked == MotionEvent.ACTION_DOWN) dropTouches()
                val target = hits.lastOrNull { x in it.l..it.r && y in it.t..it.b }
                if (target != null) pressed[id] = target
                else if (free && x < w * 0.36f && y > 150f && padId < 0) {
                    padId = id
                    padBaseX = x.coerceIn(70f, w * 0.36f); padBaseY = y.coerceIn(170f, h - 64)
                    downX = x; downY = y; downAt = e.eventTime
                } else if (lookId < 0) { lookId = id; lx = x; ly = y; downX = x; downY = y; downAt = e.eventTime }
                else pinch = 0f
            }
            MotionEvent.ACTION_MOVE -> for (n in 0 until e.pointerCount) {
                val pid = e.getPointerId(n)
                val mx = e.getX(n) / s
                val my = e.getY(n) / s
                if (pid == padId) move(mx, my)
                else if (pid == lookId) {
                    val other = (0 until e.pointerCount).firstOrNull { val o = e.getPointerId(it); o != padId && o != lookId && o !in pressed }
                    if (other != null) {
                        val dist = hypot(mx - e.getX(other) / s, my - e.getY(other) / s)
                        if (pinch > 0f && dist > 0f) game.zoom = (game.zoom * pinch / dist).coerceIn(0.6f, 2.5f)
                        pinch = dist
                    } else {
                        game.camYaw = game.camYaw - (mx - lx) * 0.007f
                        game.camPitch = (game.camPitch + (my - ly) * 0.005f).coerceIn(-0.5f, 1.2f)
                        game.lookIdle = 0f
                    }
                    lx = mx; ly = my
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val quick = e.eventTime - downAt < 300 && hypot(x - downX, y - downY) < 12f
                if (id == padId) {
                    padId = -1; game.joyX = 0f; game.joyY = 0f
                    if (quick) tapWorld(x, y)
                }
                if (id == lookId) { lookId = -1; if (quick) tapWorld(x, y) }
                pinch = 0f
                pressed.remove(id)?.let { if (x in it.l - 8..it.r + 8 && y in it.t - 8..it.b + 8) {
                    if (it.id == "map") mapTap(x, y) else { if (it.id != "horn") sound.play("click"); it.tap(x) }
                } }
            }
            MotionEvent.ACTION_CANCEL -> dropTouches()
        }
        invalidate()
        return true
    }

    private fun tapWorld(x: Float, y: Float) {
        if (screen != Screen.PLAY || over != null) return
        val nx = x / w
        val ny = y / h
        val aspect = w / h
        game.post { game.tap(nx, ny, aspect) }
    }

    private fun move(x: Float, y: Float) {
        var dx = (x - padBaseX) / 46f
        var dy = (y - padBaseY) / 46f
        val len = hypot(dx, dy)
        if (len > 1f) { dx /= len; dy /= len }
        // بالسواقة منقوّي القطر حتى تلف وإنت دعّاس
        val boost = if (game.driving) 1.35f else 1f
        game.joyX = (dx * boost).coerceIn(-1f, 1f)
        game.joyY = (dy * boost).coerceIn(-1f, 1f)
    }
}
