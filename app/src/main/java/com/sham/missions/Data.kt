package com.sham.missions

import android.content.SharedPreferences

// ---------- الكلام المسجّل (assets/lines.txt) ----------
class Line(val id: String, val who: String, val seconds: Float, val text: String)

object Lines {
    private val map = HashMap<String, Line>()
    fun load(text: String) {
        map.clear()
        text.lineSequence().forEach {
            val f = it.split("|")
            if (f.size >= 4) map[f[0]] = Line(f[0], f[1], f[2].toFloat(), f[3])
        }
    }
    /** نسخة المؤنث إن وجدت */
    fun get(id: String, female: Boolean): Line =
        (if (female) map["${id}_f"] else null) ?: map[id] ?: Line(id, "", 2f, id)
}

/** شخصيات القصة: الاسم ورقم المجسّم ومكانها */
class Npc(val name: String, val model: Int, val x: Float, val z: Float, val yaw: Float)

val NPCS = mapOf(
    "um" to Npc("أم محمد", 12, 4f, -116f, 0f),
    "shadi" to Npc("الحكواتي أبو شادي", 8, -4f, -8f, 3.14f),
    "abdo" to Npc("النحّاس أبو عبدو", 10, -4.6f, 88f, 1.57f),
    "rima" to Npc("ريما", 13, -94f, -94f, 0f),
    "saeed" to Npc("العم سعيد", 9, -92f, 108f, 3.14f),
    "villain" to Npc("أبو الليل", 11, -80f, 4f, 1.57f),
)
val SPEAKER_NAMES = mapOf(
    "nar" to "الراوي", "jiddo" to "جدّك أبو الخير", "um" to "أم محمد", "shadi" to "الحكواتي أبو شادي",
    "abdo" to "أبو عبدو", "rima" to "ريما", "saeed" to "العم سعيد", "villain" to "أبو الليل", "thief" to "الحرامي",
    "manA" to "زلمة شامي", "manB" to "شب من الحارة", "womanA" to "صبية", "womanB" to "ست البيت",
)

// ---------- المهمات ----------
sealed class Step
class Talk(val npc: String, val lines: List<String>) : Step()
class Fetch(val x: Float, val z: Float, val label: String) : Step()
/** مطاردة: يركض الهدف على المسار (x,z,x,z,...) ولازم تلحقه */
class Chase(val path: FloatArray, val speed: Float, val name: String, val model: Int, val caught: List<String>) : Step()
/** seconds = 0 يعني بلا وقت */
class Drive(val x: Float, val z: Float, val seconds: Int, val label: String) : Step()
class Pay(val npc: String, val amount: Int) : Step()
class Call(val npc: String, val lines: List<String>) : Step()
/** منطقة خطرة بتوقع فيها الحجار */
class Dodge(val x: Float, val z: Float, val label: String) : Step()
class Race(val points: FloatArray, val seconds: Int) : Step()
class Cine(val id: String) : Step()

class Mission(val title: String, val danger: Boolean, val reward: Int, val steps: List<Step>)

val STORY = listOf(
    Mission("وصلت الشام", false, 150, listOf(
        Talk("um", listOf("um1", "um2")),
        Talk("shadi", listOf("sh1", "sh2")))),
    Mission("صرّة البهارات", false, 250, listOf(
        Call("abdo", listOf("ab0")),
        Fetch(3f, 130f, "صرّة البهارات"),
        Talk("abdo", listOf("ab1", "ab2")))),
    Mission("المخطوطة المسروقة", true, 500, listOf(
        Call("shadi", listOf("sh3")),
        Chase(floatArrayOf(94f, 1f, 76f, 0f, 58f, 0f, 50f, -3f, 50f, -50f, 20f, -50f, -10f, -50f, -50f, -50f, -50f, -10f, -50f, 30f),
            3.9f, "الحرامي", 2, listOf("th2", "sh4")))),
    Mission("دوا لسِتّ ريما", false, 450, listOf(
        Talk("rima", listOf("ri1", "ri2")),
        Drive(100f, 100f, 90, "بيت الجدة بالميدان"),
        Call("rima", listOf("ri3")))),
    Mission("الخريطة القديمة", false, 700, listOf(
        Call("saeed", listOf("sa0")),
        Pay("saeed", 300),
        Call("saeed", listOf("sa1")),
        Talk("saeed", listOf("sa2")))),
    Mission("الغِمد تحت الردم", true, 900, listOf(
        Dodge(103f, -99f, "غمد السيف"))),
    Mission("سباق أبو الليل", true, 1200, listOf(
        Call("villain", listOf("vi1")),
        Race(floatArrayOf(50f, -50f, 50f, 50f, -50f, 50f, -50f, 150f, -150f, 150f, -150f, -50f, -50f, -50f), 110),
        Call("villain", listOf("vi2")))),
    Mission("المطاردة الأخيرة", true, 1500, listOf(
        Chase(floatArrayOf(8f, -80f, 0f, -72f, 0f, -50f, -30f, -50f, -50f, -50f, -50f, -20f, -50f, 0f, -68f, 0f, -82f, 3f),
            4.15f, "أبو الليل", 11, listOf("vi4")))),
    Mission("سيف الشام", false, 3000, listOf(
        Fetch(-86f, 0f, "حط القطع عند النصب"),
        Cine("end"))),
    // ---------- الفصل التاني: رسايل الشام ----------
    Mission("فرح بنت الجيران", false, 600, listOf(
        Call("um", listOf("um3")),
        Fetch(96f, 96f, "صينية الحلو"),
        Talk("um", listOf("um4")))),
    Mission("زبونة المزّة", false, 700, listOf(
        Call("saeed", listOf("sa3")),
        Drive(-50f, 100f, 0, "المزّة"),
        Talk("saeed", listOf("sa4")))),
    Mission("صندوق النحاس", true, 1400, listOf(
        Call("abdo", listOf("ab3")),
        Chase(floatArrayOf(-50f, 30f, -50f, 50f, -20f, 50f, 20f, 50f, 50f, 50f, 50f, 20f, 50f, 0f), 4.0f, "السارق", 3, listOf("th3")),
        Talk("abdo", listOf("ab4")))),
    Mission("رسالة تحت الردم", true, 1600, listOf(
        Call("shadi", listOf("sh5")),
        Dodge(103f, -99f, "رسالة جدّك"),
        Talk("shadi", listOf("sh6")))),
    Mission("رالي الشام", true, 2500, listOf(
        Call("rima", listOf("ri4")),
        Race(floatArrayOf(-50f, -50f, -150f, -50f, -150f, 50f, -50f, 50f, 50f, 50f, 150f, 50f, 150f, -50f, 50f, -50f), 115),
        Call("rima", listOf("ri5")))),
    Mission("سهرة الحارة", false, 5000, listOf(
        Fetch(-12f, -16f, "فانوس السهرة"),
        Talk("shadi", listOf("sh7")))),
)

/** عدد مهمات الفصل الأول */
const val CHAPTER = 9
fun chapterName(mission: Int) = if (mission < CHAPTER) "سرّ السيف الدمشقي" else "رسايل الشام"

// ---------- شغل جانبي ----------
val JOB_NAMES = listOf("توصيلة تكسي", "توصيل طلبية", "الحق النشّال", "توزيع الخبز", "سباق الحارة", "صوّر معالم الشام")
val JOB_INFO = listOf("سوق زبون لمنطقة تانية. بدك سيارة", "وصّل الغرض قبل ما يخلص الوقت", "خطرة: نشّال هربان، الحقه", "3 بيوت قبل ما يبرد الخبز", "4 نقاط بالسيارة قبل الوقت", "صوّر 3 معالم من الشام، على مهلك")

/** معالم بتتصوّر: الاسم والمكان */
val LANDMARKS = listOf(
    Triple("السيف الدمشقي", -100f, 20f), Triple("صحن الجامع الأموي", -12f, -16f), Triple("سوق الحميدية", 0f, 68f),
    Triple("ساحة المرجة", -6f, -76f), Triple("باب توما", 66f, 1f), Triple("أبراج المزّة", -134f, 100f),
)

val FPS_CAPS = intArrayOf(30, 45, 60, 0) // 0 يعني أقصى شي بتقدر عليه الشاشة
val FPS_NAMES = listOf("30", "45", "60", "الأقصى")

// ---------- الدكاكين ----------
class Shop(val name: String, val price: Int, val unit: Int, val x: Float, val z: Float, val signY: Float)

val SHOPS = listOf(
    Shop("بسطة عصير بالمرجة", 500, 5, 14f, -80.2f, 3.3f),
    Shop("دكان بهارات بالقيمرية", 2000, 15, -9f, -29f, 3.3f),
    Shop("محل حلويات بالميدان", 5000, 35, 100f, 95f, 3.3f),
    Shop("محل أقمشة بالحميدية", 9000, 80, 4.8f, 101f, 3.6f),
)
val PRICE_NAMES = listOf("رخيص", "وسط", "غالي")
private val PRICE_MULT = floatArrayOf(1.5f, 2.0f, 2.7f)
private val SELL_RATE = floatArrayOf(0.3f, 0.19f, 0.1f) // قطعة بالثانية

fun sellPrice(shop: Int, level: Int) = (SHOPS[shop].unit * PRICE_MULT[level]).toInt()
fun sellRate(level: Int, upgrade: Int) = SELL_RATE[level] * (1f + 0.5f * upgrade)

// ---------- الشخصيات والسيارات ----------
/** رقم الشخصية بالقائمة هو نفسه رقم مجسّمها */
class Hero(val name: String, val price: Int, val look: String)

val HEROES = listOf(
    Hero("سامر", 0, "قميص سماوي"), Hero("كريم", 500, "جاكيت رمادي"), Hero("يزن", 800, "كنزة بقبّوعة"), Hero("مجد", 1000, "كنزة بنّية"),
    Hero("هبة", 0, "حجاب وفستان طويل"), Hero("سارة", 0, "بلوزة وجينز"), Hero("لين", 500, "جاكيت غامق"), Hero("رنا", 800, "بليزر رمادي"),
)

val CAR_MODELS = listOf("سيدان", "تكسي", "دفع رباعي", "بيك أب", "سرفيس", "كلاسيك")
val CAR_PRICES = intArrayOf(0, 800, 2500, 1500, 3000, 4000)
val CAR_COLORS = intArrayOf(0x8E0F16, 0xD8DADD, 0x16253F, 0x141518, 0x1F4D33, 0xC99A1E)

// ---------- الحفظ ----------
class Save(private val p: SharedPreferences) {
    fun reset() {
        val seen = accepted
        p.edit().clear().apply()
        accepted = seen
    }
    /** -1 لسا ما اختار شخصية */
    var hero get() = get("hero", -1); set(v) = put("hero", v)
    val female get() = hero >= 0 && isFemaleModel(hero)
    var accepted get() = get("accepted", 0) == 1; set(v) = put("accepted", if (v) 1 else 0)
    var introSeen get() = get("intro", 0) == 1; set(v) = put("intro", if (v) 1 else 0)
    var car get() = get("car", 0); set(v) = put("car", v)
    var color get() = get("color", 0); set(v) = put("color", v)
    var money get() = get("money", 0); set(v) = put("money", v)
    var xp get() = get("xp", 0); set(v) = put("xp", v)
    val level get() = 1 + xp / 300
    var mission get() = get("mission", 0); set(v) = put("mission", v)
    var stage get() = get("stage", 0); set(v) = put("stage", v)
    var quality get() = get("quality", 1); set(v) = put("quality", v)
    var autoQuality get() = get("auto", 1) == 1; set(v) = put("auto", if (v) 1 else 0)
    var showFps get() = get("showfps", 0) == 1; set(v) = put("showfps", if (v) 1 else 0)
    var fpsCap get() = get("fpscap", 2); set(v) = put("fpscap", v)
    /** 0 نهار، 1 مغرب، 2 ليل */
    var time get() = get("time", 1); set(v) = put("time", v)
    var voice get() = get("voice", 1) == 1; set(v) = put("voice", if (v) 1 else 0)
    var music get() = get("music", 1) == 1; set(v) = put("music", if (v) 1 else 0)

    fun ownsHero(i: Int) = HEROES[i].price == 0 || get("own_hero$i", 0) == 1
    fun buyHero(i: Int) = put("own_hero$i", 1)
    fun ownsCar(i: Int) = i == 0 || get("own_car$i", 0) == 1
    fun buyCar(i: Int) = put("own_car$i", 1)

    // الدكاكين
    fun owns(i: Int) = get("shop$i", 0) == 1
    fun own(i: Int) = put("shop$i", 1)
    fun stock(i: Int) = get("stock$i", 0)
    fun setStock(i: Int, v: Int) = put("stock$i", v)
    fun till(i: Int) = get("till$i", 0)
    fun setTill(i: Int, v: Int) = put("till$i", v)
    fun priceLevel(i: Int) = get("price$i", 1)
    fun setPriceLevel(i: Int, v: Int) = put("price$i", v)
    fun upgrade(i: Int) = get("up$i", 0)
    fun setUpgrade(i: Int, v: Int) = put("up$i", v)
    var px get() = get("px", 0); set(v) = put("px", v)
    var pz get() = get("pz", -112); set(v) = put("pz", v)
    /** آخر وقت اشتغلت فيه اللعبة (ثواني) */
    var lastSeen get() = get("seen", 0); set(v) = put("seen", v)

    // المكافأة اليومية والتحديات
    var day get() = get("day", 0); set(v) = put("day", v)
    var streak get() = get("streak", 0); set(v) = put("streak", v)
    fun daily(i: Int) = get("daily$i", 0)
    fun setDaily(i: Int, v: Int) = put("daily$i", v)

    private fun get(k: String, d: Int) = p.getInt(k, d)
    private fun put(k: String, v: Int) = p.edit().putInt(k, v).apply()
}

val DAILY_NAMES = listOf("امشي 600 متر", "خلّص مهمتين", "اكسب 800 ليرة")
val DAILY_GOALS = intArrayOf(600, 2, 800)
const val DAILY_REWARD = 250

// ---------- صيغة المؤنث لنصوص الواجهة ----------
private val FEMININE = mapOf(
    "روح" to "روحي", "احكي" to "احكي", "جيب" to "جيبي", "الحق" to "الحقي", "الحقه" to "الحقيه", "اركب" to "اركبي",
    "ووصّل" to "ووصّلي", "وصّل" to "وصّلي", "حوّل" to "حوّلي", "استنّى" to "استنّي", "انتبه" to "انتبهي", "وانتبه" to "وانتبهي",
    "اشتغل" to "اشتغلي", "ووسّع" to "ووسّعي", "سوق" to "سوقي", "استلم" to "استلمي", "خلّص" to "خلّصي", "وارجع" to "وارجعي",
    "ارجع" to "ارجعي", "جرّب" to "جرّبي", "خفّف" to "خفّفي", "عيد" to "عيدي", "لقيت" to "لقيتي", "أخدت" to "أخدتي",
    "استلمت" to "استلمتي", "وصلت" to "وصلتي", "حوّلت" to "حوّلتي", "انصبت" to "انصبتي", "خلّصت" to "خلّصتي",
    "كسبت" to "وكسبتي", "وكسبت" to "وكسبتي", "مسكت" to "مسكتي", "تأخرت" to "تأخرتي", "وإنت" to "وإنتي", "إنت" to "إنتي",
    "ابعد" to "ابعدي", "المس" to "المسي", "اسحب" to "اسحبي", "حط" to "حطي", "وزّع" to "وزّعي", "صوّر" to "صوّري", "صوّرت" to "صوّرتي", "وزّعت" to "وزّعتي", "اكبس" to "اكبسي", "افتح" to "افتحي",
)

fun forHero(text: String, female: Boolean): String {
    if (!female) return text
    return text.split(" ").joinToString(" ") { word ->
        val core = word.trimEnd('.', '!', '،', ':', '؟')
        (FEMININE[core] ?: core) + word.substring(core.length)
    }
}
