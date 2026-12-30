package com.sham.missions

import android.opengl.Matrix
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*
import kotlin.random.Random

private const val PIF = PI.toFloat()

class Person(var x: Float, var z: Float, var yaw: Float, var model: Int) {
    /** مكان الخطوة ضمن دورة المشي (من 0 لـ1 وبيتكرر) */
    var phase = 0f
    var walk = 0f
    /** walk بعد التنعيم: 0 واقف، 1 ماشي، 1.3 راكض */
    var gait = 0f
    var talk = false
    var route: FloatArray? = null
    var next = 0

    /** يقدّم الخطوة حسب المسافة حتى ما تتزحلق الأقدام */
    fun stepped(distance: Float) {
        val run = ((gait - 1f) / 0.3f).coerceIn(0f, 1f)
        val stride = Humans.stride(model, WALK) * (1 - run) + Humans.stride(model, RUN) * run
        phase = (phase + distance / stride) % 1f
    }
}

class Car(var type: Int, var color: Int, var x: Float, var z: Float, var yaw: Float) {
    var speed = 0f
    var spin = 0f
    var route: FloatArray? = null
    var next = 0
}

class Rock(val x: Float, val z: Float) { var t = 0f; var done = false }

/** شغلة جانبية: 0 تكسي، 1 توصيلة، 2 نشّال، 3 خبز، 4 سباق، 5 تصوير */
class Job(val kind: Int, var x: Float, var z: Float, var toX: Float, var toZ: Float, val pay: Int) {
    /** للشغل اللي إلو أكتر من محطة */
    var stops = listOf<FloatArray>()
    var names = listOf<String>()
    var at = 0
    var picked = false
    var time = 0f
}

class Actor(val model: Int, var x: Float, var z: Float, val yaw: Float, val talk: Boolean = false,
            val toX: Float = x, val toZ: Float = z) // model = -1 يعني البطل

class Shot(val line: String, val from: FloatArray, val to: FloatArray, val look: FloatArray,
           val actors: List<Actor> = emptyList(), val time: Int = 1)

interface GameUi {
    fun talk(lines: List<String>, done: () -> Unit)
    fun choose(name: String, text: String, choices: List<String>, pick: (Int) -> Unit)
    fun call(npc: String, accept: () -> Unit, decline: () -> Unit)
    fun toast(text: String)
    fun reward(title: String, money: Int, xp: Int)
    fun shop(i: Int)
    fun phone(app: String)
    fun sfx(name: String)
    fun voice(id: String)
    fun subtitle(line: Line?)
    fun cineEnd()
    fun quality()
}

enum class Mode { LOBBY, PLAY, CINE }

private val LOBBY_X = -100f
private val LOBBY_Z = 20f

class Game(val save: Save) {
    lateinit var ui: GameUi
    private val queue = ConcurrentLinkedQueue<() -> Unit>()
    /** أي أمر من الواجهة بيتنفّذ على خيط اللعبة */
    fun post(f: () -> Unit) { queue.add(f) }

    @Volatile var mode = Mode.LOBBY
    @Volatile var paused = false
    /** في نافذة مفتوحة (حكي، تليفون، دكان) */
    @Volatile var busy = false
    /** التليفون عم يرن: اللاعب بيقدر يمشي، بس ما بيفتح حوار تاني */
    private var ringing = false
    @Volatile var joyX = 0f
    @Volatile var joyY = 0f
    @Volatile var running = false
    @Volatile var view = 0 // 0 خلفي، 1 أول شخص، 2 أمامي، 3 علوي
    @Volatile var camYaw = 0f
    @Volatile var camPitch = 0.24f
    @Volatile var zoom = 1f
    @Volatile var lookIdle = 9f
    var time = 0f
    var fps = 60f
    private var slow = 0

    @Volatile var blocks: List<Block> = emptyList()
    private val near = ArrayList<Block>()
    private var nearX = 1e9f
    private var nearZ = 1e9f
    private var nearCount = -1

    val vp = FloatArray(16)
    var focusX = 0f
        private set
    var focusZ = 0f
        private set

    val player = Person(save.px.toFloat(), save.pz.toFloat(), 0f, 0)
    val car = Car(save.car, CAR_COLORS[save.color], 12f, -108f, 0f)
    @Volatile var driving = false
    @Volatile var crouch = false
    @Volatile var lights = false
    var jumpY = 0f
    private var jumpV = 0f

    // اللوبي
    @Volatile var preview = -1
    @Volatile var previewCar = -1
    @Volatile var previewColor = -1
    @Volatile var emote = -1
    @Volatile var showCar = false

    /** التليفون بإيد اللاعب */
    @Volatile var phoneOut = false
    private var talker: Person? = null

    val npcs: Map<String, Person> = NPCS.mapValues { (_, n) -> Person(n.x, n.z, n.yaw, n.model) }
    private val crowd = ArrayList<Person>()
    private val traffic = ArrayList<Car>()
    private val rnd = Random(System.nanoTime())

    // حالة الخطوة الحالية
    private var callDelay = -1f
    var health = 100
        private set
    private var stepTime = 0f
    private var timing = false
    private var point = 0
    private var chaser: Person? = null
    private var chasing = false
    private val rocks = ArrayList<Rock>()
    private var rockClock = 0f
    @Volatile var job: Job? = null
    @Volatile var waypoint: FloatArray? = null
    private var auto: Person? = null
    private var autoCar = false
    private var autoTime = 0f
    private var shopClock = 0f
    private val sales = FloatArray(SHOPS.size)
    private var walked = 0f

    // المشاهد
    private var shots: List<Shot> = emptyList()
    private var shot = 0
    private var shotTime = 0f
    private var shotLength = 1f
    private var cineId = ""
    private val actors = ArrayList<Person>()

    init {
        dress()
        makeCrowd()
        makeTraffic()
        setupStep()
    }

    fun dress() {
        player.model = save.hero.coerceAtLeast(0)
        car.type = save.car
        car.color = CAR_COLORS[save.color]
    }

    /** بعد "لعبة جديدة" */
    fun reload() {
        player.x = 0f; player.z = -112f; player.yaw = 0f; camYaw = 0f
        car.x = 12f; car.z = -108f; car.yaw = 0f; car.speed = 0f
        driving = false; job = null; waypoint = null; busy = false; ringing = false
        talker = null; for (n in npcs.values) n.talk = false
        dress(); setupStep()
    }

    // ---------- الناس والسير ----------
    private fun loop(count: Int, pts: FloatArray, models: IntArray) {
        val n = pts.size / 2
        for (i in 0 until count) {
            val a = i * n / count % n
            val b = (a + 1) % n
            val f = rnd.nextFloat()
            val back = i % 2 == 1 // نص الناس ماشيين بالعكس
            val p = Person(pts[a * 2] + (pts[b * 2] - pts[a * 2]) * f, pts[a * 2 + 1] + (pts[b * 2 + 1] - pts[a * 2 + 1]) * f, 0f, models[rnd.nextInt(models.size)])
            p.route = if (back) FloatArray(pts.size) { pts[(n - 1 - it / 2) * 2 + it % 2] } else pts
            p.next = if (back) (n - 1 - a) % n else b
            crowd.add(p)
        }
    }

    private fun makeCrowd() {
        val models = intArrayOf(0, 1, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13)
        for ((i, d) in DISTRICTS.withIndex()) {
            val e = 43.55f
            loop(if (i == 2) 1 else 5, floatArrayOf(d.x - e, d.z - e, d.x + e, d.z - e, d.x + e, d.z + e, d.x - e, d.z + e), models)
        }
        loop(5, floatArrayOf(-20f, -13f, 19f, -13f, 19f, 2f, -20f, 2f), models)
        loop(7, floatArrayOf(-2.6f, 66f, 2.6f, 66f, 2.6f, 134f, -2.6f, 134f), models)
        loop(5, floatArrayOf(80f, 97f, 120f, 97f, 120f, 103f, 80f, 103f), models)
        loop(4, floatArrayOf(-24f, -74f, 24f, -74f, 24f, -70f, -24f, -70f), models)
    }

    private fun makeTraffic() {
        val colors = intArrayOf(0xC99A1E, 0xD8DADD, 0x16253F, 0x8E0F16, 0x2B5A40, 0x5A6068)
        val types = intArrayOf(TAXI, SEDAN, SUV, TAXI, PICKUP, VAN, CLASSIC, SEDAN, TAXI, SEDAN, SUV)
        val loops = intArrayOf(4, 4, 1, 7, 3, 5, 0, 6, 8, 2, 4)
        for (i in types.indices) {
            val d = DISTRICTS[loops[i]]
            val e = 48.8f
            val pts = floatArrayOf(d.x - e, d.z - e, d.x + e, d.z - e, d.x + e, d.z + e, d.x - e, d.z + e)
            val a = i % 4
            val b = (a + 1) % 4
            val f = 0.2f + rnd.nextFloat() * 0.6f
            val c = Car(types[i], if (types[i] == TAXI) 0xC99A1E else colors[1 + i % 5],
                pts[a * 2] + (pts[b * 2] - pts[a * 2]) * f, pts[a * 2 + 1] + (pts[b * 2 + 1] - pts[a * 2 + 1]) * f, 0f)
            c.route = pts; c.next = b
            traffic.add(c)
        }
    }

    // ---------- المهمات ----------
    fun mission(): Mission? = STORY.getOrNull(save.mission)
    fun step(): Step? = mission()?.steps?.getOrNull(save.stage)

    private fun setupStep() {
        stepTime = 0f; timing = false; point = 0; chaser = null; chasing = false; health = 100
        rocks.clear()
        val s = step()
        callDelay = if (s is Call) 3f else -1f
        if (s is Chase) chaser = Person(s.path[0], s.path[1], 0f, s.model).also { it.next = 1 }
    }

    private fun advance() {
        val m = mission() ?: return
        save.stage = save.stage + 1
        if (save.stage >= m.steps.size) {
            save.mission = save.mission + 1
            save.stage = 0
            complete(m.title, m.reward)
        }
        setupStep()
    }

    private fun complete(title: String, money: Int) {
        val xp = 40 + money / 5
        save.xp = save.xp + xp
        daily(1, 1)
        earn(money)
        busy = true
        ui.reward(title, money, xp)
    }

    private fun earn(amount: Int) {
        save.money = save.money + amount
        daily(2, amount)
    }

    private fun daily(i: Int, amount: Int) {
        val v = save.daily(i)
        val goal = DAILY_GOALS[i]
        if (v >= goal || amount <= 0) return
        save.setDaily(i, min(goal, v + amount))
        if (v + amount >= goal) {
            save.money = save.money + DAILY_REWARD
            ui.sfx("coin")
            ui.toast("خلّصت تحدي اليوم: ${DAILY_NAMES[i]}. أخدت $DAILY_REWARD ليرة")
        }
    }

    /** أول دخول باليوم. يرجّع قيمة المكافأة */
    fun checkDaily(today: Int): Int {
        offline()
        val last = save.day
        if (last == today) return 0
        save.day = today
        for (i in DAILY_GOALS.indices) save.setDaily(i, 0)
        save.streak = if (last == today - 1) save.streak + 1 else 1
        if (last == 0) return 0 // أول يوم: البداية بصفر ليرة
        val reward = 100 * min(save.streak, 7)
        save.money = save.money + reward
        return reward
    }

    fun objective(): String {
        job?.let { j ->
            return when {
                j.kind == 2 -> "الحق النشّال قبل ما يهرب"
                j.kind == 3 -> "وزّع الخبز: البيت ${j.at + 1} من ${j.stops.size}"
                j.kind == 4 -> if (driving) "سباق الحارة: النقطة ${j.at + 1} من ${j.stops.size}" else "اركب سيارتك لسباق الحارة"
                j.kind == 5 -> "صوّر: ${j.names[j.at]} (${j.at + 1} من ${j.stops.size})"
                !j.picked -> if (j.kind == 0) "سوق لعند الزبون" else "روح استلم الغرض"
                else -> if (j.kind == 0) "وصّل الزبون" else "وصّل الغرض"
            }
        }
        return when (val s = step()) {
            is Talk -> "روح احكي مع ${NPCS.getValue(s.npc).name}"
            is Fetch -> "جيب: ${s.label}"
            is Chase -> "الحق ${s.name}"
            is Drive -> if (driving) "وصّل على ${s.label}" else "اركب سيارتك ووصّل على ${s.label}"
            is Pay -> "حوّل ${s.amount} ليرة للعم سعيد من بنك التليفون (معك ${save.money})"
            is Call -> "استنّى اتصال من ${NPCS.getValue(s.npc).name}"
            is Dodge -> "جيب ${s.label} من جوبر. انتبه للحجار"
            is Race -> if (driving) "سباق: النقطة ${point + 1} من ${s.points.size / 2}" else "اركب سيارتك لتبلّش السباق"
            is Cine -> ""
            null -> "خلصت القصة. اشتغل ووسّع تجارتك"
        }
    }

    /** ثواني العداد أو -1 */
    fun timeLeft(): Int {
        job?.let { j -> return if (j.picked && j.kind != 2 && j.kind != 5) ceil(j.time).toInt() else -1 }
        val s = step()
        return when {
            s is Drive && timing && s.seconds > 0 -> ceil(s.seconds - stepTime).toInt()
            s is Race && timing -> ceil(s.seconds - stepTime).toInt()
            else -> -1
        }
    }

    fun dangerNow() = step() is Dodge && hypot(player.x - 100f, player.z + 100f) < 45f

    /** مكان الهدف الحالي */
    fun goal(): FloatArray? {
        job?.let { j ->
            val c = chaser2
            return if (j.kind == 2 && c != null) floatArrayOf(c.x, c.z) else if (j.picked) floatArrayOf(j.toX, j.toZ) else floatArrayOf(j.x, j.z)
        }
        waypoint?.let { return it }
        return storyGoal()
    }

    private fun storyGoal(): FloatArray? = when (val s = step()) {
        is Talk -> NPCS.getValue(s.npc).let { floatArrayOf(it.x, it.z) }
        is Fetch -> floatArrayOf(s.x, s.z)
        is Chase -> chaser?.let { floatArrayOf(it.x, it.z) }
        is Drive -> if (driving) floatArrayOf(s.x, s.z) else floatArrayOf(car.x, car.z)
        is Race -> if (driving) min(point, s.points.size / 2 - 1).let { floatArrayOf(s.points[it * 2], s.points[it * 2 + 1]) } else floatArrayOf(car.x, car.z)
        is Dodge -> floatArrayOf(s.x, s.z)
        else -> null
    }

    private fun dist(x: Float, z: Float) = hypot(player.x - x, player.z - z)

    // ---------- أزرار اللعب ----------
    fun jump() { if (jumpY == 0f && !driving && !busy) { jumpV = 4.2f; crouch = false } }

    fun carNear() = !driving && dist(car.x, car.z) < 3.8f

    fun toggleCar() {
        if (driving) {
            if (abs(car.speed) > 3f) { ui.toast("خفّف السرعة أول"); return }
            // من اليمين أو الشمال، وإذا مسكّرين من ورا أو من قدام
            for ((side, ahead) in listOf(1.9f to 0f, -1.9f to 0f, 0f to -3.2f, 0f to 3.2f)) {
                val x = car.x + cos(car.yaw) * side + sin(car.yaw) * ahead
                val z = car.z - sin(car.yaw) * side + cos(car.yaw) * ahead
                if (free(x, z, 0.35f)) { player.x = x; player.z = z; driving = false; car.speed = 0f; return }
            }
            ui.toast("ما في مجال تنزل هون")
        } else if (carNear()) { driving = true; crouch = false; jumpY = 0f; jumpV = 0f; auto = null; autoCar = false }
    }

    /** يجيب السيارة على أقرب شارع */
    fun summonCar() {
        if (driving) return
        val roads = floatArrayOf(-150f, -50f, 50f, 150f)
        val rx = roads.minByOrNull { abs(it - player.x) }!!
        val rz = roads.minByOrNull { abs(it - player.z) }!!
        if (abs(rx - player.x) < abs(rz - player.z)) { car.x = rx; car.z = player.z; car.yaw = 0f }
        else { car.x = player.x; car.z = rz; car.yaw = PIF / 2 }
        car.speed = 0f
        ui.toast("سيارتك صارت على أقرب شارع")
        ui.sfx("horn")
    }

    /** تكسي من الخريطة لمنطقة */
    fun travel(i: Int): Boolean {
        val s = step()
        if (job != null || chasing || (timing && (s is Drive || s is Race))) { ui.toast("ما بتقدر تسافر وسط مهمة"); return false }
        if (save.money < 50) { ui.toast("أجرة التكسي 50 ليرة، وما معك"); return false }
        save.money = save.money - 50
        val d = DISTRICTS[i]
        driving = false
        player.x = d.x + 3f; player.z = d.z + 44f; player.yaw = PIF; camYaw = PIF
        car.x = d.x + 9f; car.z = d.z + 50f; car.yaw = PIF / 2; car.speed = 0f
        ui.sfx("coin")
        return true
    }

    /** نوع الشي اللي قدامك لزر التفاعل */
    fun action(): String? {
        if (driving || busy) return null
        val s = step()
        if (job == null) {
            if (s is Fetch && dist(s.x, s.z) < 2.6f) return "take"
            if (s is Dodge && dist(s.x, s.z) < 2.6f) return "take"
            if (s is Talk && npcs.getValue(s.npc).let { dist(it.x, it.z) } < 3.2f) return "talk"
        }
        if (SHOPS.indices.any { dist(SHOPS[it].x, SHOPS[it].z) < 3.2f }) return "shop"
        if (npcs.any { (k, p) -> k != "villain" && dist(p.x, p.z) < 3f }) return "talk"
        if (crowd.any { dist(it.x, it.z) < 2.6f }) return "talk"
        return null
    }

    fun interact() {
        if (paused || busy || driving) return
        auto = null
        if (ringing) { ui.toast("رد على التلفون أول"); return }
        val s = step()
        if (job == null) {
            if (s is Fetch && dist(s.x, s.z) < 2.6f) { ui.sfx("coin"); ui.toast("أخدت: ${s.label}"); advance(); return }
            if (s is Dodge && dist(s.x, s.z) < 2.6f) { ui.sfx("coin"); ui.toast("لقيت ${s.label}"); advance(); return }
            if (s is Talk) {
                val p = npcs.getValue(s.npc)
                if (dist(p.x, p.z) < 3.2f) { speak(p, s.lines) { advance() }; return }
            }
        }
        val shop = SHOPS.indices.firstOrNull { dist(SHOPS[it].x, SHOPS[it].z) < 3.2f }
        if (shop != null) { busy = true; ui.shop(shop); return }
        val npc = npcs.entries.firstOrNull { it.key != "villain" && dist(it.value.x, it.value.z) < 3f }
        if (npc != null) {
            if (s is Pay && s.npc == npc.key) { busy = true; ui.phone("bank") } else speak(npc.value, listOf(tip(npc.key))) {}
            return
        }
        val p = crowd.filter { dist(it.x, it.z) < 2.8f }.minByOrNull { dist(it.x, it.z) }
        if (p != null) pedestrian(p) else ui.toast("ما في حدا قريب")
    }

    fun tip(npc: String) = when (npc) { "um" -> "um_tip"; "shadi" -> "sh_tip"; "abdo" -> "ab_tip"; "rima" -> "ri_tip"; else -> "um_tip" }

    private fun face(p: Person) {
        talker = p
        p.talk = true
        p.walk = 0f
        p.yaw = atan2(player.x - p.x, player.z - p.z)
        player.yaw = atan2(p.x - player.x, p.z - player.z)
        player.walk = 0f
    }

    private fun speak(p: Person, lines: List<String>, done: () -> Unit) {
        face(p)
        busy = true
        ui.talk(lines) { busy = false; p.talk = false; talker = null; done() }
    }

    private fun pedestrian(p: Person) {
        val female = isFemaleModel(p.model)
        face(p)
        busy = true
        val hi = if (female) (if (rnd.nextBoolean()) "hiC" else "hiD") else (if (rnd.nextBoolean()) "hiA" else "hiB")
        ui.voice(hi)
        ui.choose(if (female) "صبية من الحارة" else "زلمة من الحارة", Lines.get(hi, save.female).text,
            listOf("وين لازم روح هلأ؟", "بدك مساعدة بشي؟", "يعطيك العافية، بخاطرك")) { i ->
            val say = when (i) { 0 -> if (female) "dirC" else "dirA"; 1 -> if (female) "jobD" else "jobB"; else -> if (female) "byeC" else "byeA" }
            speak(p, listOf(say)) {
                if (i == 0) waypoint = storyGoal()
                if (i == 1 && job == null) startJob(1)
            }
        }
    }

    /** تحويل من البنك */
    fun transfer(npc: String) {
        val s = step()
        if (s is Pay && s.npc == npc) {
            if (save.money < s.amount) { ui.toast("ناقصك مصاري. اشتغل شغلة من التليفون"); return }
            save.money = save.money - s.amount
            ui.sfx("coin")
            ui.toast("تم التحويل: ${s.amount} ليرة")
            advance()
        } else {
            if (save.money < 100) { ui.toast("رصيدك ما بيكفي"); return }
            save.money = save.money - 100
            save.xp = save.xp + 30
            ui.sfx("coin")
            ui.toast("حوّلت 100 ليرة هدية وكسبت خبرة")
        }
    }

    /** زر "اتصل هلأ" بشاشة المهمة */
    fun callNow() { if (step() is Call) callDelay = 0f else ui.toast("ما في اتصال ناطر") }

    // ---------- الشغل الجانبي ----------
    private var chaser2: Person? = null

    private fun spot(): FloatArray {
        repeat(30) {
            val d = DISTRICTS[rnd.nextInt(DISTRICTS.size)]
            val x = d.x + (rnd.nextFloat() - 0.5f) * 60f
            val z = d.z + 50f - 3.2f * if (d.z > 0) 1 else -1
            if (dist(x, z) > 45f && abs(x) < 150f && abs(z) < 150f && free(x, z, 0.4f, blocks)) return floatArrayOf(x, z)
        }
        return floatArrayOf(0f, -50f)
    }

    fun startJob(kind: Int) {
        if (job != null) { ui.toast("خلّص الشغلة اللي معك أول"); return }
        waypoint = null
        if (kind == 2) {
            val d = districtAt(player.x, player.z)
            val x = floatArrayOf(d.x - 50, d.x + 50, d.x + 50, d.x - 50)
            val z = floatArrayOf(d.z - 50, d.z - 50, d.z + 50, d.z + 50)
            val from = (0..3).minByOrNull { abs(hypot(player.x - x[it], player.z - z[it]) - 40f) }!!
            val route = FloatArray(10) { val i = (from + it / 2) % 4; if (it % 2 == 0) x[i] else z[i] }
            chaser2 = Person(x[from], z[from], 0f, 2).apply { this.route = route; next = 1 }
            job = Job(2, x[from], z[from], x[from], z[from], 450)
            ui.toast("نشّال هربان! الحقه")
            return
        }
        if (kind >= 3) { startRound(kind); return }
        val a = spot()
        var b = spot()
        repeat(6) { if (hypot(a[0] - b[0], a[1] - b[1]) < 90f) b = spot() }
        val len = hypot(a[0] - b[0], a[1] - b[1])
        job = Job(kind, a[0], a[1], b[0], b[1], if (kind == 0) 80 + (len * 1.4f).toInt() else 50 + len.toInt())
        ui.toast(if (kind == 0) "زبون ناطرك. اركب سيارتك" else "استلم الغرض ووصّله")
    }

    /** شغل بمحطات: خبز أو سباق أو تصوير */
    private fun startRound(kind: Int) {
        val names = ArrayList<String>()
        val stops: List<FloatArray> = when (kind) {
            3 -> List(3) { spot() }
            4 -> {
                val roads = floatArrayOf(-50f, 50f)
                val all = roads.flatMap { x -> roads.map { z -> floatArrayOf(x, z) } } +
                    listOf(floatArrayOf(-150f, -50f), floatArrayOf(150f, 50f), floatArrayOf(-50f, 150f), floatArrayOf(50f, -150f))
                all.filter { dist(it[0], it[1]) > 30f }.shuffled(rnd).take(4)
            }
            else -> LANDMARKS.filter { dist(it.second, it.third) > 25f }.shuffled(rnd).take(3)
                .map { names.add(it.first); floatArrayOf(it.second, it.third) }
        }
        var len = 0f
        var px = player.x; var pz = player.z
        for (s in stops) { len += abs(s[0] - px) + abs(s[1] - pz); px = s[0]; pz = s[1] }
        val pay = when (kind) { 3 -> 120 + len.toInt(); 4 -> 200 + len.toInt(); else -> 250 + len.toInt() / 2 }
        job = Job(kind, stops[0][0], stops[0][1], stops[0][0], stops[0][1], pay).also {
            it.stops = stops
            it.names = names
            it.picked = true
            it.time = when (kind) { 3 -> len / 3f + 40f; 4 -> len / 9f + 20f; else -> 0f }
        }
        ui.toast(when (kind) { 3 -> "وزّع الخبز على 3 بيوت"; 4 -> "اركب سيارتك ومرّ ع النقاط"; else -> "روح صوّر: ${names[0]}" })
    }

    private fun updateRound(j: Job, dt: Float) {
        if (j.kind != 5) {
            j.time -= dt
            if (j.time <= 0f) { job = null; ui.sfx("fail"); ui.toast("خلص الوقت"); return }
        }
        val here = dist(j.toX, j.toZ)
        if (!(if (j.kind == 4) driving && here < 7f else here < 4.5f)) return
        ui.sfx("click")
        if (j.kind == 5) ui.toast("صوّرت ${j.names[j.at]}")
        j.at++
        if (j.at >= j.stops.size) {
            job = null
            complete(JOB_NAMES[j.kind], j.pay)
            return
        }
        j.toX = j.stops[j.at][0]; j.toZ = j.stops[j.at][1]
    }

    fun cancelJob() { job = null; chaser2 = null }

    private fun updateJob(dt: Float) {
        val j = job ?: return
        if (j.kind >= 3) { updateRound(j, dt); return }
        if (j.kind == 2) {
            val c = chaser2 ?: return
            if (dist(c.x, c.z) < (if (driving) 3f else 1.8f)) {
                job = null; chaser2 = null
                complete("مسكت النشّال", j.pay)
            } else if (follow(c, 3.9f, dt) || dist(c.x, c.z) > 75f) {
                job = null; chaser2 = null
                ui.sfx("fail"); ui.toast("هرب النشّال")
            }
            return
        }
        if (!j.picked) {
            val here = dist(j.x, j.z)
            if (if (j.kind == 0) driving && here < 6f && abs(car.speed) < 4f else here < 2.5f) {
                j.picked = true
                j.time = hypot(j.toX - j.x, j.toZ - j.z) / (if (j.kind == 0) 6f else 2.8f) + 30f
                if (j.kind == 0) ui.voice("taxi")
                ui.sfx("click")
                ui.toast(if (j.kind == 0) "ركب الزبون. لا تتأخر" else "استلمت الغرض")
            }
            return
        }
        j.time -= dt
        val here = dist(j.toX, j.toZ)
        if (if (j.kind == 0) driving && here < 6f && abs(car.speed) < 5f else here < 3f) {
            job = null
            if (j.kind == 0) ui.voice("taxi2")
            complete(if (j.kind == 0) "توصيلة تكسي" else "وصلت الطلبية", j.pay)
        } else if (j.time <= 0f) {
            job = null
            ui.sfx("fail"); ui.toast("خلص الوقت")
        }
    }

    // ---------- الدكاكين ----------
    fun buyShop(i: Int) {
        if (save.owns(i) || save.money < SHOPS[i].price) { ui.toast("ما معك تمن المحل"); return }
        save.money = save.money - SHOPS[i].price
        save.own(i)
        save.xp = save.xp + 100
        ui.sfx("win")
        ui.toast("مبروك! صار عندك ${SHOPS[i].name}. عبّي بضاعة")
    }

    fun restock(i: Int) {
        val cost = 20 * SHOPS[i].unit
        if (save.stock(i) >= 60) { ui.toast("المخزن مليان"); return }
        if (save.money < cost) { ui.toast("ناقصك مصاري للبضاعة"); return }
        save.money = save.money - cost
        save.setStock(i, save.stock(i) + 20)
        ui.sfx("coin")
    }

    fun collect(i: Int) {
        val t = save.till(i)
        if (t <= 0) { ui.toast("الغلة فاضية"); return }
        save.setTill(i, 0)
        earn(t)
        save.xp = save.xp + t / 20
        ui.sfx("coin")
    }

    fun upgradeCost(i: Int) = SHOPS[i].price / 2 * (save.upgrade(i) + 1)

    fun upgrade(i: Int) {
        val cost = upgradeCost(i)
        if (save.upgrade(i) >= 3) return
        if (save.money < cost) { ui.toast("ناقصك مصاري للتحسين"); return }
        save.money = save.money - cost
        save.setUpgrade(i, save.upgrade(i) + 1)
        ui.sfx("win")
    }

    private fun sell(seconds: Float) {
        for (i in SHOPS.indices) {
            if (!save.owns(i) || save.stock(i) == 0) continue
            sales[i] += sellRate(save.priceLevel(i), save.upgrade(i)) * seconds
            val n = min(sales[i].toInt(), save.stock(i))
            if (n == 0) continue
            sales[i] -= n
            save.setStock(i, save.stock(i) - n)
            save.setTill(i, save.till(i) + n * sellPrice(i, save.priceLevel(i)))
        }
    }

    /** بيع المحلات وإنت برّا اللعبة (لحد نص ساعة) */
    private fun offline() {
        val now = (System.currentTimeMillis() / 1000).toInt()
        val away = if (save.lastSeen == 0) 0 else (now - save.lastSeen).coerceIn(0, 1800)
        save.lastSeen = now
        sell(away.toFloat())
    }

    // ---------- التحديث ----------
    private fun free(x: Float, z: Float, pad: Float, list: List<Block> = near) =
        abs(x) < BOUND && abs(z) < BOUND && list.none { it.hit(x, z, pad) }

    private fun refreshNear() {
        val all = blocks
        if (all.size == nearCount && abs(player.x - nearX) < 6f && abs(player.z - nearZ) < 6f) return
        nearX = player.x; nearZ = player.z; nearCount = all.size
        near.clear()
        for (b in all) if (b.x1 > nearX - 32 && b.x0 < nearX + 32 && b.z1 > nearZ - 32 && b.z0 < nearZ + 32) near.add(b)
    }

    private fun turn(from: Float, to: Float, k: Float): Float {
        var d = to - from
        while (d > PI) d -= 2 * PIF
        while (d < -PI) d += 2 * PIF
        return from + d * k.coerceAtMost(1f)
    }

    /** يمشّي الشخص على مساره؛ يرجّع true لما يوصل آخره */
    private fun follow(p: Person, speed: Float, dt: Float, loop: Boolean = false, route: FloatArray? = p.route): Boolean {
        val r = route ?: return false
        val n = r.size / 2
        if (p.next >= n) return true
        val dx = r[p.next * 2] - p.x
        val dz = r[p.next * 2 + 1] - p.z
        val d = hypot(dx, dz)
        if (d < 0.35f) { p.next++; if (loop) p.next %= n; return false }
        val s = min(speed * dt, d)
        p.yaw = turn(p.yaw, atan2(dx, dz), dt * 9)
        p.x += dx / d * s; p.z += dz / d * s
        p.walk = if (speed > 3f) 1.3f else 1f
        p.stepped(s)
        return false
    }

    fun frameRate(value: Float) {
        fps = value
        if (mode != Mode.PLAY || paused || !save.autoQuality) { slow = 0; return }
        val cap = FPS_CAPS[save.fpsCap]
        val limit = if (cap == 0) 32f else min(32f, cap * 0.8f)
        slow = if (value < limit) slow + 1 else 0
        if (slow >= 4 && save.quality > 0) { slow = 0; save.quality = save.quality - 1; ui.quality() }
    }

    fun update(dt: Float) {
        while (true) queue.poll()?.invoke() ?: break
        time += dt
        lookIdle += dt
        if (mode == Mode.CINE) { updateCine(dt); return }
        fun ease(p: Person) { p.gait += (p.walk - p.gait) * (dt * 8f).coerceAtMost(1f) }
        ease(player)
        if (mode != Mode.PLAY || paused) { player.walk = 0f; return }
        refreshNear()

        for (p in crowd) {
            ease(p)
            if (abs(p.x - player.x) > 70f || abs(p.z - player.z) > 70f) continue
            if (p.talk || dist(p.x, p.z) < 1f) { p.walk = 0f; continue }
            follow(p, 1.15f, dt, true)
        }
        for (c in traffic) drive(c, dt)

        if (busy) { player.walk = 0f; car.speed *= 0.9f }
        else {
            if (driving) driveCar(dt) else walk(dt)
            updateStory(dt)
            updateJob(dt)
        }
        if (jumpY > 0f || jumpV > 0f) {
            jumpY = max(0f, jumpY + jumpV * dt)
            jumpV = if (jumpY == 0f) 0f else jumpV - 12f * dt
        }
        waypoint?.let { if (dist(it[0], it[1]) < 5f) waypoint = null }

        shopClock += dt
        if (shopClock >= 2f) {
            sell(shopClock)
            shopClock = 0f
            save.lastSeen = (System.currentTimeMillis() / 1000).toInt()
            save.px = player.x.roundToInt(); save.pz = player.z.roundToInt()
        }
    }

    private fun updateStory(dt: Float) {
        val s = step() ?: return
        if (job != null) return
        when (s) {
            is Cine -> startCine(s.id)
            is Call -> if (callDelay >= 0f) {
                callDelay -= dt
                if (callDelay < 0f) {
                    ringing = true
                    ui.call(s.npc, {
                        ringing = false
                        busy = true
                        ui.talk(s.lines) { busy = false; advance() }
                    }, { ringing = false; callDelay = 25f })
                }
            }
            is Chase -> {
                val c = chaser ?: return
                c.gait += (c.walk - c.gait) * (dt * 8f).coerceAtMost(1f)
                val d = dist(c.x, c.z)
                if (!chasing) {
                    c.walk = 0f
                    if (d < 18f) { chasing = true; c.next = 1; ui.voice(if (s.model == 11) "vi3" else "th1") }
                    return
                }
                if (d < (if (driving) 3f else 1.8f)) {
                    ui.sfx("win")
                    busy = true
                    c.walk = 0f
                    chasing = false
                    ui.talk(s.caught) { busy = false; advance() }
                } else if (follow(c, s.speed, dt, false, s.path) || d > 55f) {
                    ui.sfx("fail"); ui.toast("هرب ${s.name}! ارجع جرّب")
                    setupStep()
                }
            }
            is Drive -> {
                if (driving) timing = true
                if (!timing) return
                stepTime += dt
                if (driving && dist(s.x, s.z) < 9f) {
                    ui.sfx("win"); ui.toast("وصلت الأمانة"); advance()
                } else if (s.seconds > 0 && stepTime > s.seconds) {
                    ui.sfx("fail"); ui.toast("تأخرت! جرّب مرة تانية"); setupStep()
                }
            }
            is Race -> {
                if (timing) stepTime += dt
                if (driving && dist(s.points[point * 2], s.points[point * 2 + 1]) < 6.5f) {
                    timing = true
                    point++
                    ui.sfx("coin")
                    if (point >= s.points.size / 2) { ui.sfx("win"); advance() }
                } else if (timing && stepTime > s.seconds) {
                    ui.sfx("fail"); ui.toast("سبقك أبو الليل. عيد السباق"); setupStep()
                }
            }
            is Dodge -> updateRocks(s, dt)
            else -> {}
        }
    }

    private fun updateRocks(s: Dodge, dt: Float) {
        if (dist(s.x, s.z) < 26f) {
            rockClock -= dt
            if (rockClock <= 0f) {
                rockClock = 0.55f
                val ahead = if (rnd.nextInt(3) == 0) 0f else 6f
                rocks.add(Rock(player.x + sin(player.yaw) * 2f * player.gait + (rnd.nextFloat() - 0.5f) * ahead,
                    player.z + cos(player.yaw) * 2f * player.gait + (rnd.nextFloat() - 0.5f) * ahead))
            }
        }
        for (r in rocks) {
            r.t += dt
            if (!r.done && r.t >= 1.15f) {
                r.done = true
                if (dist(r.x, r.z) < 1.5f && jumpY < 0.5f) { health -= 25; ui.sfx("rock") }
                else if (dist(r.x, r.z) < 9f) ui.sfx("rock")
            }
        }
        rocks.removeAll { it.t > 1.6f }
        if (health <= 0) {
            ui.sfx("fail"); ui.toast("انصبت! ارجع جرّب وانتبه للدواير الحمرا")
            player.x = 100f; player.z = -52f; driving = false; camYaw = PIF
            setupStep()
        }
    }

    private fun unstick() {
        if (free(player.x, player.z, 0.3f)) return
        for (k in 1..30) for (i in 0 until 12) {
            val a = i * PIF / 6
            val x = player.x + sin(a) * k * 0.25f
            val z = player.z + cos(a) * k * 0.25f
            if (free(x, z, 0.32f)) { player.x = x; player.z = z; return }
        }
    }

    private fun walk(dt: Float) {
        unstick()
        // المنظور من قدام للوقفة بس: أول ما تمشي بترجع الكاميرا ورا ظهرك
        if (view == 2 && hypot(joyX, joyY) > 0.1f) view = 0
        val mag = hypot(joyX, joyY).coerceAtMost(1f)
        val dx: Float
        val dz: Float
        val speed: Float
        if (mag >= 0.12f) {
            auto = null; autoCar = false
            dx = sin(camYaw) * -joyY - cos(camYaw) * joyX
            dz = cos(camYaw) * -joyY + sin(camYaw) * joyX
            speed = if (crouch) 1.1f else if (running) 5.2f else if (mag > 0.92f) 3.4f else 2f * mag + 0.2f
        } else {
            // المشي التلقائي للشخص أو السيارة المكبوسين
            val tx = if (autoCar) car.x else auto?.x
            val tz = if (autoCar) car.z else auto?.z
            if (tx == null || tz == null) { player.walk = 0f; return }
            autoTime += dt
            val reach = if (autoCar) 3.2f else 2.1f
            if (dist(tx, tz) < reach || autoTime > 14f) {
                val arrived = dist(tx, tz) < reach
                val wasCar = autoCar
                auto = null; autoCar = false; player.walk = 0f
                if (arrived) { if (wasCar) toggleCar() else interact() }
                return
            }
            dx = tx - player.x
            dz = tz - player.z
            speed = 3.4f
        }
        var heading = atan2(dx, dz)
        val step = speed * dt
        // إذا الطريق مسكّر بالمشي التلقائي منلف حوالين العائق
        if (mag < 0.12f) for (turnBy in floatArrayOf(0f, 0.7f, -0.7f, 1.4f, -1.4f)) {
            if (free(player.x + sin(heading + turnBy) * 0.7f, player.z + cos(heading + turnBy) * 0.7f, 0.3f)) { heading += turnBy; break }
        }
        player.yaw = turn(player.yaw, heading, dt * 12)
        val ox = player.x
        val oz = player.z
        val nx = player.x + sin(heading) * step
        val nz = player.z + cos(heading) * step
        if (free(nx, player.z, 0.3f)) player.x = nx
        if (free(player.x, nz, 0.3f)) player.z = nz
        player.walk = if (speed > 3f && !crouch) (if (speed > 4f) 1.3f else 1.2f) else min(1f, speed / 1.9f)
        val moved = hypot(player.x - ox, player.z - oz)
        player.stepped(moved)
        walked += moved
        if (walked >= 10f) { walked -= 10f; daily(0, 10) }
        // الكاميرا بتلحق ضهرك شوي شوي
        if (lookIdle > 2f && view == 0 && abs(joyX) < 0.6f) camYaw = turn(camYaw, player.yaw, dt * 1.1f)
    }

    private var stuckX = 0f
    private var stuckZ = 0f
    private var stuckTime = 0f

    private fun driveCar(dt: Float) {
        car.speed += -joyY * 10f * dt
        car.speed *= 1f - dt * if (abs(joyY) < 0.1f) 1.3f else 0.25f
        car.speed = car.speed.coerceIn(-6f, if (running) 22f else 14f)
        val oldYaw = car.yaw
        car.yaw -= joyX * dt * 1.9f * (car.speed / 7f).coerceIn(-1f, 1f)
        val nx = car.x + sin(car.yaw) * car.speed * dt
        val nz = car.z + cos(car.yaw) * car.speed * dt
        val before = depth(car.x, car.z, oldYaw)
        fun ok(x: Float, z: Float, yaw: Float): Boolean {
            val d = depth(x, z, yaw)
            return d <= 0f || d < before - 0.001f
        }
        when {
            ok(nx, nz, car.yaw) -> { car.x = nx; car.z = nz }
            // بيزحط على الحيط بدل ما يلزق فيه
            ok(nx, car.z, oldYaw) && abs(nx - car.x) > 0.02f -> { car.x = nx; car.yaw = oldYaw; car.speed *= 0.96f }
            ok(car.x, nz, oldYaw) && abs(nz - car.z) > 0.02f -> { car.z = nz; car.yaw = oldYaw; car.speed *= 0.96f }
            else -> {
                if (abs(car.speed) > 5f) ui.sfx("rock")
                car.speed *= -0.25f
                car.yaw = oldYaw
            }
        }
        car.spin += car.speed * dt * 147f
        // دعسة طويلة والسيارة ما تحركت: منرجّعها على الشارع
        if (abs(joyY) > 0.4f && hypot(car.x - stuckX, car.z - stuckZ) < 0.8f) stuckTime += dt
        else { stuckX = car.x; stuckZ = car.z; stuckTime = 0f }
        if (stuckTime > 2.5f) {
            stuckTime = 0f
            val roads = floatArrayOf(-150f, -50f, 50f, 150f)
            val rx = roads.minByOrNull { abs(it - car.x) }!!
            val rz = roads.minByOrNull { abs(it - car.z) }!!
            if (abs(rx - car.x) < abs(rz - car.z)) { car.x = rx; car.yaw = 0f } else { car.z = rz; car.yaw = PIF / 2 }
            car.speed = 0f
            ui.toast("سيارتك انحشرت، رجّعناها على الشارع")
        }
        player.x = car.x; player.z = car.z; player.yaw = car.yaw
        if (lookIdle > 1.2f && view != 2) camYaw = turn(camYaw, car.yaw, dt * 3.5f)
    }

    /** قدّيش السيارة داخلة بالحيطان أو بالسيارات التانية. صفر = الطريق فاضي */
    private fun depth(x: Float, z: Float, yaw: Float): Float {
        var total = 0f
        for (k in -1..1) {
            val px = x + sin(yaw) * k * 1.45f
            val pz = z + cos(yaw) * k * 1.45f
            for (b in near) if (b.hit(px, pz, 0.95f))
                total += min(min(px - (b.x0 - 0.95f), b.x1 + 0.95f - px), min(pz - (b.z0 - 0.95f), b.z1 + 0.95f - pz))
            for (t in traffic) {
                if (abs(t.x - px) > 4f || abs(t.z - pz) > 4f) continue
                for (j in -1..1) total += max(0f, 1.85f - hypot(t.x + sin(t.yaw) * j * 1.45f - px, t.z + cos(t.yaw) * j * 1.45f - pz))
            }
        }
        return total
    }

    private fun drive(c: Car, dt: Float) {
        val r = c.route ?: return
        if (abs(c.x - player.x) > 130f || abs(c.z - player.z) > 130f) return
        val dx = r[c.next * 2] - c.x
        val dz = r[c.next * 2 + 1] - c.z
        val d = hypot(dx, dz)
        if (d < 1.5f) { c.next = (c.next + 1) % (r.size / 2); return }
        val ax = c.x + dx / d * 4
        val az = c.z + dz / d * 4
        val blocked = (!driving && hypot(player.x - ax, player.z - az) < 2.8f) ||
            (-1..1).any { hypot(car.x + sin(car.yaw) * it * 1.45f - ax, car.z + cos(car.yaw) * it * 1.45f - az) < 2.4f } ||
            traffic.any { it !== c && hypot(it.x - ax, it.z - az) < 2.6f }
        c.speed += ((if (blocked) 0f else if (d < 8f) 4f else 7f) - c.speed) * (dt * 4).coerceAtMost(1f)
        val s = min(c.speed * dt, d)
        c.x += dx / d * s; c.z += dz / d * s
        c.yaw = turn(c.yaw, atan2(dx, dz), dt * 5)
        c.spin += s * 147f
    }

    /** كبسة على شخص أو سيارة بالشاشة: يمشي لعنده لحاله. nx و ny من 0 لـ1 */
    fun tap(nx: Float, ny: Float, aspect: Float) {
        if (mode != Mode.PLAY || busy || driving) return
        val out = FloatArray(4)
        val p = FloatArray(4)
        var best = 0.11f
        var found: Person? = null
        var isCar = false
        fun test(x: Float, y: Float, z: Float): Boolean {
            if (dist(x, z) > 30f) return false
            p[0] = x; p[1] = y; p[2] = z; p[3] = 1f
            Matrix.multiplyMV(out, 0, vp, 0, p, 0)
            if (out[3] <= 0.1f) return false
            val sx = (out[0] / out[3] + 1) / 2
            val sy = (1 - out[1] / out[3]) / 2
            val d = hypot((sx - nx) * aspect, sy - ny)
            if (d >= best) return false
            best = d
            return true
        }
        for ((k, n) in npcs) if (k != "villain" && test(n.x, 1.1f, n.z)) { found = n; isCar = false }
        for (c in crowd) if (test(c.x, 1.1f, c.z)) { found = c; isCar = false }
        if (test(car.x, 0.9f, car.z)) { found = null; isCar = true }
        if (found != null || isCar) {
            auto = found; autoCar = isCar; autoTime = 0f
            ui.sfx("click")
        }
    }

    // ---------- المشاهد ----------
    private fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
    private fun facing(x: Float, z: Float, eye: FloatArray) = atan2(eye[0] - x, eye[2] - z)

    private fun scenes(id: String): List<Shot> = if (id == "intro") listOf(
        Shot("in1", v(40f, 62f, -150f), v(8f, 42f, -86f), v(-20f, 0f, 0f)),
        Shot("in2", v(6f, 2f, -103f), v(3f, 1.7f, -106f), v(0f, 1.1f, -114f), listOf(Actor(-1, 0f, -119f, 0f, false, 0f, -110f))),
        Shot("in3", v(1.8f, 1.7f, 94f), v(0.4f, 1.65f, 92f), v(-1f, 1.45f, 88f), listOf(Actor(9, -1f, 88f, facing(-1f, 88f, v(1f, 0f, 93f)), true))),
        Shot("in4", v(-78f, 3f, 32f), v(-90f, 11f, 24f), v(-100f, 13f, 0f)),
        Shot("in5", v(103f, 1.7f, -92f), v(101.4f, 1.65f, -94f), v(100f, 1.45f, -97f), listOf(Actor(11, 100f, -97f, facing(100f, -97f, v(102f, 0f, -93f)), true)), 2),
        Shot("in6", v(1.6f, 1.6f, -105.5f), v(0.7f, 1.55f, -107.4f), v(0f, 1.3f, -110f), listOf(Actor(-1, 0f, -110f, facing(0f, -110f, v(1f, 0f, -106f))))),
    ) else listOf(
        Shot("end1", v(-97f, 1.7f, 24f), v(-98f, 1.65f, 22.5f), v(-99.3f, 1.45f, 18f), listOf(Actor(9, -99.5f, 18f, facing(-99.5f, 18f, v(-97.5f, 0f, 23f)), true))),
        Shot("end2", v(-100f, 3f, 30f), v(-94f, 2.4f, 26f), v(-100f, 1.2f, 18f), listOf(
            Actor(-1, -100f, 20f, 0f), Actor(9, -100f, 16.5f, 0f, true), Actor(12, -102f, 18.5f, 0.5f), Actor(8, -98f, 18.5f, -0.5f),
            Actor(10, -103.5f, 20.5f, 0.9f), Actor(13, -96.5f, 20.5f, -0.9f))),
        Shot("end3", v(-62f, 24f, 56f), v(-74f, 44f, 78f), v(-100f, 8f, 0f), listOf(Actor(-1, -100f, 20f, 0f))),
    )

    fun startCine(id: String) {
        cineId = id
        shots = scenes(id)
        shot = -1
        mode = Mode.CINE
        nextShot()
    }

    private fun nextShot() {
        shot++
        if (shot >= shots.size) { endCine(); return }
        val s = shots[shot]
        val line = Lines.get(s.line, save.female)
        shotTime = 0f
        shotLength = line.seconds + 0.8f
        actors.clear()
        for (a in s.actors) actors.add(Person(a.x, a.z, a.yaw, if (a.model < 0) player.model else a.model).also { it.talk = a.talk })
        ui.subtitle(line)
        ui.voice(line.id)
    }

    fun skipCine() { if (mode == Mode.CINE) endCine() }

    private fun endCine() {
        mode = Mode.PLAY
        actors.clear()
        ui.subtitle(null)
        ui.voice("")
        if (cineId == "intro") {
            // إعادة المشهد من القائمة ما بتنقل اللاعب من مكانه
            if (!save.introSeen) { player.x = 0f; player.z = -112f; player.yaw = 0f; camYaw = 0f }
            save.introSeen = true
        }
        ui.cineEnd()
        if (cineId == "end") advance()
    }

    private fun updateCine(dt: Float) {
        shotTime += dt
        val s = shots.getOrNull(shot) ?: return
        for ((i, a) in s.actors.withIndex()) {
            val p = actors.getOrNull(i) ?: continue
            if (a.toX == a.x && a.toZ == a.z) continue
            val dx = a.toX - p.x
            val dz = a.toZ - p.z
            val d = hypot(dx, dz)
            p.walk = if (d > 0.1f) 0.8f else 0f
            p.gait += (p.walk - p.gait) * (dt * 8f).coerceAtMost(1f)
            if (d > 0.1f) {
                val step = min(1.6f * dt, d)
                p.x += dx / d * step; p.z += dz / d * step
                p.yaw = atan2(dx, dz)
                p.stepped(step)
            }
        }
        if (shotTime >= shotLength) nextShot()
    }

    // ---------- الكاميرا ----------
    val dayTime: Int get() = if (mode == Mode.CINE) shots.getOrNull(shot)?.time ?: save.time else save.time

    /** وقت الحكي الكاميرا بتصير من ورا الكتف، فما منرسم إيدين المنظور الأول */
    fun firstPerson() = view == 1 && mode == Mode.PLAY && talker == null

    fun fov() = when { mode == Mode.LOBBY -> 46f; mode == Mode.CINE -> 48f; firstPerson() -> 70f; else -> 55f }

    /** يعيد: موقع العين ثم النقطة المنظور إليها */
    fun camera(): FloatArray {
        val c = view()
        focusX = if (mode == Mode.PLAY) player.x else c[3]
        focusZ = if (mode == Mode.PLAY) player.z else c[5]
        return c
    }

    private var camRise = 1f

    private fun view(): FloatArray {
        if (mode == Mode.LOBBY) {
            return if (showCar) floatArrayOf(LOBBY_X + 2.1f, 2.2f, LOBBY_Z + 8f, LOBBY_X + 2.1f, 0.5f, LOBBY_Z)
            else floatArrayOf(LOBBY_X + 0.57f, 1.2f, LOBBY_Z + 3.6f, LOBBY_X + 0.57f, 1.45f, LOBBY_Z)
        }
        if (mode == Mode.CINE) {
            val s = shots.getOrNull(shot)
            if (s != null) {
                val t = (shotTime / shotLength).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
                return floatArrayOf(s.from[0] + (s.to[0] - s.from[0]) * t, s.from[1] + (s.to[1] - s.from[1]) * t,
                    s.from[2] + (s.to[2] - s.from[2]) * t, s.look[0], s.look[1], s.look[2])
            }
        }
        // وقت الحكي: لقطة من فوق الكتف على وجه المتحدث
        talker?.takeIf { !driving }?.let { t ->
            val d = hypot(t.x - player.x, t.z - player.z).coerceAtLeast(0.1f)
            val fx = (t.x - player.x) / d
            val fz = (t.z - player.z) / d
            // من الكتف التاني إذا الأول جوّا حيط
            var side = 0.8f
            fun eyeX() = player.x - fx * 1.1f - fz * side
            fun eyeZ() = player.z - fz * 1.1f + fx * side
            if (!free(eyeX(), eyeZ(), 0.25f)) side = -0.8f
            if (!free(eyeX(), eyeZ(), 0.25f)) side = 0.15f
            return floatArrayOf(eyeX(), if (free(eyeX(), eyeZ(), 0.25f)) 1.75f else 2.7f, eyeZ(),
                t.x - fx * 0.2f, 1.35f, t.z - fz * 0.2f)
        }
        val h = if (driving) 1.3f else 1.5f
        val yaw = camYaw
        if (view == 1) {
            val c = cos(camPitch)
            var x = player.x + sin(yaw) * 0.04f
            var z = player.z + cos(yaw) * 0.04f
            var ey = Humans.avatars[player.model].eyeY + sin(player.phase * 4 * PIF) * 0.022f * player.gait - (if (crouch) 0.55f else 0f) + jumpY
            // بالسيارة: من فوق مقدمتها، حتى ما تفوت الكاميرا بجسمها
            if (driving) {
                val ahead = when (car.type) { VAN -> 2.45f; SUV, PICKUP -> 1.3f; else -> 1.1f }
                x = car.x + sin(car.yaw) * ahead
                z = car.z + cos(car.yaw) * ahead
                ey = if (car.type == SUV || car.type == PICKUP || car.type == VAN) 1.75f else 1.5f
            }
            return floatArrayOf(x, ey, z, x + sin(yaw) * c, ey - sin(camPitch), z + cos(yaw) * c)
        }
        val pitch = if (view == 3) 1.25f else camPitch.coerceAtLeast(-0.05f)
        val dist = zoom * when { view == 2 -> 2.4f; view == 3 -> 20f; driving -> 7.5f; else -> 4.2f }
        val dir = if (view == 2) 1f else -1f
        var flat = dist * cos(pitch)
        var rise = sin(pitch) * dist
        if (view != 3) {
            // لا تخترق الكاميرا الجدران ولا البلكونات
            var reach = 0.2f
            while (reach < flat) {
                val x = player.x + sin(yaw) * dir * (reach + 0.2f)
                val z = player.z + cos(yaw) * dir * (reach + 0.2f)
                if (near.any { it.x1 - it.x0 > 1.5f && it.z1 - it.z0 > 1.5f && it.hit(x, z, if (it.x1 - it.x0 > 5f) 0.7f else 0.25f) }) break
                reach += 0.2f
            }
            if (reach < flat) {
                flat = reach
                // إذا ضاق المكان بترتفع لفوق بدل ما تفوت بالسيارة أو بالشخص
                val keep = if (driving) 6.2f else 3f
                if (flat < keep) rise = max(rise, sqrt(keep * keep - flat * flat))
            }
        }
        // الارتفاع بيتحرك بنعومة
        camRise += (rise - camRise) * 0.18f
        return floatArrayOf(player.x + sin(yaw) * dir * flat, h + camRise + 0.15f,
            player.z + cos(yaw) * dir * flat, player.x, h, player.z)
    }

    // ---------- الرسم ----------
    private val body = Body()
    private val root = FloatArray(16)
    private val shown = ArrayList<Person>()

    private fun rootAt(x: Float, y: Float, z: Float, yaw: Float) {
        Matrix.setIdentityM(root, 0)
        Matrix.translateM(root, 0, x, y, z)
        Matrix.rotateM(root, 0, yaw * 180f / PIF, 0f, 1f, 0f)
    }

    private fun human(scene: Scene3D, p: Person, y: Float = 0f, crouching: Boolean = false, emote: Int = -1, phone: Boolean = false) {
        rootAt(p.x, y, p.z, p.yaw)
        body.model = p.model
        body.armsOnly = false
        val t = time + p.x * 0.7f + p.z
        val g = p.gait
        val arm = if (phone) -22f else 0f
        val fore = if (phone) -115f else 0f
        fun pose(a: Int, ta: Float, b: Int = a, tb: Float = ta, blend: Float = 0f) =
            Humans.pose(body, a, ta, b, tb, blend, root, arm, fore, true)
        when {
            emote == WALK || emote == RUN -> pose(emote, time * if (emote == WALK) 0.92f else 1.3f)
            emote >= 0 -> pose(emote, t)
            crouching -> pose(CROUCH, t, WALK, p.phase, min(g, 1f) * 0.3f)
            p.talk -> pose(TALK, t)
            g > 1f -> pose(WALK, p.phase, RUN, p.phase, min((g - 1f) / 0.3f, 1f))
            else -> pose(IDLE, t, WALK, p.phase, min(g * 1.6f, 1f))
        }
        scene.human(body)
        scene.blob(p.x, 0.09f, p.z, 0.95f, 0.95f, 0f, if (y > 0.2f) 0.5f else 0.85f)
    }

    private fun hands(scene: Scene3D) {
        rootAt(player.x, 1.68f - (if (crouch) 0.55f else 0f) + jumpY, player.z, camYaw)
        Matrix.rotateM(root, 0, camPitch * 180f / PIF * 0.85f, 1f, 0f, 0f)
        Matrix.translateM(root, 0, 0f, -Humans.avatars[player.model].eyeY + 0.19f + sin(player.phase * 2 * PIF) * 0.02f * player.gait, 0.04f)
        body.model = player.model
        body.armsOnly = true
        Humans.pose(body, IDLE, time, IDLE, time, 0f, root, -38f, -68f)
        scene.human(body)
    }

    private fun vehicle(scene: Scene3D, c: Car, type: Int = c.type, color: Int = c.color) {
        scene.car(type, color, c.x, c.z, c.yaw, c.spin)
        scene.blob(c.x, 0.08f, c.z, Cars.half(type) * 2.7f, if (type == VAN) 5.9f else 5.5f, c.yaw * 180f / PIF, 0.9f)
    }

    private fun marker(scene: Scene3D, x: Float, z: Float, y: Float, color: Int = 0xFFC400) {
        scene.prop(PROP_CONE, x, y + sin(time * 3) * 0.12f, z, time * 90, 0.42f, 0.5f, 0.42f, color, WHITE, GLOWS)
    }

    fun draw(scene: Scene3D) {
        if (mode == Mode.LOBBY) { lobby(scene); return }
        val c = camera()
        val fx = c[3] - c[0]
        val fz = c[5] - c[2]
        val len = hypot(fx, fz).coerceAtLeast(0.01f)
        fun inView(x: Float, z: Float, far: Float): Boolean {
            val dx = x - c[0]; val dz = z - c[2]
            val d = hypot(dx, dz)
            return d < far && (d < 6f || (dx * fx + dz * fz) / (d * len) > 0.35f)
        }
        for (a in actors) human(scene, a)
        if (mode == Mode.PLAY) {
            val s = step()
            for ((k, p) in npcs) if (k != "villain" && inView(p.x, p.z, 50f)) human(scene, p)
            if (job == null) {
                if (s is Talk) npcs.getValue(s.npc).let { marker(scene, it.x, it.z, 2.2f) }
                if (s is Fetch) item(scene, s.x, s.z)
                if (s is Dodge) item(scene, s.x, s.z)
                if (s is Chase) chaser?.let { human(scene, it); marker(scene, it.x, it.z, 2.2f, 0xFF3020) }
            }
            job?.let { j ->
                if (j.kind == 2) chaser2?.let { human(scene, it); marker(scene, it.x, it.z, 2.2f, 0xFF3020) }
                else if (j.kind == 3 || j.kind == 5) marker(scene, j.toX, j.toZ, 2.2f, 0x30C070)
                else if (j.kind == 4) scene.prop(PROP_CUBE, j.toX, 0.1f, j.toZ, time * 60, 3f, 0.04f, 3f, 0x30C070, WHITE, GLOWS)
                else if (!j.picked) {
                    if (j.kind == 0) human(scene, Person(j.x, j.z, atan2(player.x - j.x, player.z - j.z), 10)) else item(scene, j.x, j.z)
                }
            }
            for (r in rocks) {
                if (!r.done) {
                    val k = r.t / 1.15f
                    for (i in 0 until 14) {
                        val a = i * PIF / 7
                        scene.prop(PROP_CUBE, r.x + cos(a) * 1.5f, 0.08f, r.z + sin(a) * 1.5f, -a * 180f / PIF, 0.14f, 0.03f, 0.5f, 0xE02018, WHITE, GLOWS)
                    }
                    scene.prop(PROP_CUBE, r.x, 0.07f, r.z, 45f, 1.2f * k + 0.2f, 0.02f, 1.2f * k + 0.2f, 0xD01818, WHITE, GLOWS)
                    scene.prop(PROP_ROCK, r.x, 12f * (1 - k * k) + 0.4f, r.z, r.t * 300f, 1.1f, 1.1f, 1.1f, 0xC0B0A0, RUBBLE)
                } else scene.prop(PROP_ROCK, r.x, 0.2f, r.z, r.x * 40f, 1.3f, 0.6f, 1.2f, 0xC0B0A0, RUBBLE)
            }
            goal()?.let { g ->
                val d = dist(g[0], g[1])
                if (d > 6f) scene.beam(g[0], g[1], if (job != null) 0x40D0FF else 0xFFC400)
                if (s is Race && driving && job == null) scene.prop(PROP_CUBE, g[0], 0.1f, g[1], time * 60, 3f, 0.04f, 3f, 0xFFC400, WHITE, GLOWS)
            }
        }
        // أقرب الناس فقط حتى تبقى اللعبة سلسة
        shown.clear()
        for (p in crowd) if (inView(p.x, p.z, 45f)) shown.add(p)
        shown.sortBy { (it.x - c[0]) * (it.x - c[0]) + (it.z - c[2]) * (it.z - c[2]) }
        val limit = when { mode == Mode.CINE -> 4; save.quality == 0 -> 5; save.quality == 1 -> 8; else -> 11 }
        for (i in 0 until min(limit, shown.size)) human(scene, shown[i])

        for (t in traffic) if (inView(t.x, t.z, if (save.quality == 0) 70f else 100f)) vehicle(scene, t)
        for ((i, shop) in SHOPS.withIndex()) if (!save.owns(i) && inView(shop.x, shop.z, 45f)) {
            val yaw = if (i == 3) 90f else 0f
            scene.prop(PROP_CUBE, shop.x, shop.signY, shop.z, yaw, 1.5f, 0.75f, 0.05f, 0xFFFFFF, SIGN_SALE)
        }
        if (mode != Mode.PLAY) return
        vehicle(scene, car)
        if (driving) return
        if (firstPerson()) { if (free(player.x + sin(camYaw) * 0.75f, player.z + cos(camYaw) * 0.75f, 0.05f)) hands(scene) }
        else {
            human(scene, player, jumpY, crouch || jumpY > 0.25f, phone = phoneOut)
            if (phoneOut) {
                // body لسا فيه وضعية اللاعب
                scene.prop(PROP_CUBE, body.hand[0], body.hand[1] + 0.05f, body.hand[2], player.yaw * 180f / PIF, 0.085f, 0.17f, 0.02f, 0x15171A)
                scene.prop(PROP_CUBE, body.hand[0] - sin(player.yaw) * 0.012f, body.hand[1] + 0.05f, body.hand[2] - cos(player.yaw) * 0.012f,
                    player.yaw * 180f / PIF, 0.07f, 0.14f, 0.006f, 0x70D0FF, WHITE, GLOWS)
            }
        }
    }

    private fun item(scene: Scene3D, x: Float, z: Float) {
        scene.prop(PROP_CUBE, x, 0.55f + sin(time * 2.5f) * 0.08f, z, time * 70, 0.4f, 0.3f, 0.4f, 0xE0B040, WOOD)
        marker(scene, x, z, 1.2f)
    }

    private val show = Person(LOBBY_X, LOBBY_Z, 0f, 0)

    private fun lobby(scene: Scene3D) {
        if (showCar) {
            val type = if (previewCar >= 0) previewCar else save.car
            val color = CAR_COLORS[if (previewColor >= 0) previewColor else save.color]
            scene.car(type, color, LOBBY_X, LOBBY_Z, 1.0f + camYaw, 0f)
            scene.blob(LOBBY_X, 0.09f, LOBBY_Z, Cars.half(type) * 2.7f, 5.5f, (1.0f + camYaw) * 180f / PIF, 0.9f)
        } else {
            show.model = if (preview >= 0) preview else player.model
            show.yaw = camYaw + sin(time * 0.3f) * 0.1f
            human(scene, show, emote = emote)
        }
    }
}
