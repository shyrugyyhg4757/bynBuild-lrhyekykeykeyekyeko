package com.sham.missions

import kotlin.math.*
import kotlin.random.Random

class Block(val x0: Float, val z0: Float, val x1: Float, val z1: Float) {
    fun hit(x: Float, z: Float, pad: Float) = x > x0 - pad && x < x1 + pad && z > z0 - pad && z < z1 + pad
}

class District(val name: String, val x: Float, val z: Float, val about: String)

// الشمال باتجاه -z. المركز هو حي الأموي
val DISTRICTS = listOf(
    District("أبو رمانة", -100f, -100f, "حديقة وبنايات حجر أبيض"),
    District("المرجة", 0f, -100f, "محطة الحجاز وعمود المرجة"),
    District("جوبر", 100f, -100f, "بيوت مدمّرة، منطقة خطرة"),
    District("ساحة الأمويين", -100f, 0f, "نصب السيف الدمشقي ودار الأوبرا"),
    District("الجامع الأموي", 0f, 0f, "صحن الجامع والمآذن والبيوت القديمة"),
    District("باب توما", 100f, 0f, "البوابة الحجرية والحارات"),
    District("المزة", -100f, 100f, "أبراج وشوارع واسعة"),
    District("سوق الحميدية", 0f, 100f, "السوق المسقوف وأعمدة المعبد"),
    District("الميدان", 100f, 100f, "حارة الأكل والحلويات"),
)

fun districtAt(x: Float, z: Float): District =
    DISTRICTS.minByOrNull { max(abs(it.x - x), abs(it.z - z)) }!!

const val CELL = 40f
const val GRID = 10
const val BOUND = 157f

/** مدينة دمشق كاملة: كل المجسمات الثابتة مقسمة على خلايا */
class City {
    val solid = arrayOfNulls<Geo>(GRID * GRID)
    val cut = arrayOfNulls<Geo>(GRID * GRID)
    val far = Geo()
    val farCut = Geo()
    val blocks = ArrayList<Block>()
    private val rnd = Random(2026)

    private fun cell(v: Float) = floor((v + CELL * GRID / 2) / CELL).toInt().coerceIn(0, GRID - 1)
    private fun at(a: Array<Geo?>, x: Float, z: Float): Geo {
        val k = cell(z) * GRID + cell(x)
        return (a[k] ?: Geo().also { a[k] = it }).frame(0f, 0f, 0f)
    }
    /** مجسمات صلبة وشفافة للخلية اللي فيها النقطة، بإحداثيات العالم */
    private fun s(x: Float, z: Float) = at(solid, x, z)
    private fun c(x: Float, z: Float) = at(cut, x, z)
    private fun block(x: Float, z: Float, w: Float, d: Float) = blocks.add(Block(x - w / 2, z - d / 2, x + w / 2, z + d / 2))
    private fun pick(vararg v: Int) = v[rnd.nextInt(v.size)]
    private fun rand(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    private fun night() = if (rnd.nextFloat() < 0.55f) NIGHT else 0

    init {
        ground()
        streets()
        oldCity()
        marjeh()
        umayyadSquare()
        rummaneh()
        jobar()
        babTouma()
        mazzeh()
        hamidiyah()
        midan()
        surroundings()
    }

    // ---------- الأرض والشوارع ----------
    private fun tiled(x0: Float, z0: Float, x1: Float, z1: Float, y: Float, layer: Int, color: Int, tile: Float) {
        var x = x0
        while (x < x1 - 0.01f) {
            val w = min(20f, x1 - x)
            var z = z0
            while (z < z1 - 0.01f) {
                val d = min(20f, z1 - z)
                s(x + w / 2, z + d / 2).floor(x + w / 2, y, z + d / 2, w, d, layer, color, tile)
                z += 20f
            }
            x += 20f
        }
    }

    private fun ground() {
        far.frame(0f, 0f, 0f)
        for (i in -4..3) for (j in -4..3) far.floor(i * 100f + 50, -0.08f, j * 100f + 50, 100f, 100f, SOIL, 0xC9B48E, 6f)
        tiled(-160f, -160f, 160f, 160f, 0f, ASPHALT, 0xD8D8D8, 5f)
    }

    private fun streets() {
        for (r in intArrayOf(-150, -50, 50, 150)) {
            var t = -154f
            while (t < 154f) {
                val nearCross = intArrayOf(-150, -50, 50, 150).any { abs(t - it) < 6f }
                if (!nearCross) {
                    s(r.toFloat(), t).floor(r.toFloat(), 0.015f, t, 0.16f, 2.2f, WHITE, 0xE8C85A)
                    s(t, r.toFloat()).floor(t, 0.016f, r.toFloat(), 2.2f, 0.16f, WHITE, 0xE8C85A)
                }
                t += 5f
            }
        }
        // ممرات مشاة عند التقاطعات
        for (x in intArrayOf(-50, 50)) for (z in intArrayOf(-50, 50)) for (side in intArrayOf(-1, 1)) for (k in -3..3) {
            s(x + k * 1.2f, z + side * 6f).floor(x + k * 1.2f, 0.018f, z + side * 6f, 0.6f, 2.6f, WHITE, 0xE6E6E0)
            s(x + side * 6f, z + k * 1.2f).floor(x + side * 6f, 0.019f, z + k * 1.2f, 2.6f, 0.6f, WHITE, 0xE6E6E0)
        }
        // أرصفة وأعمدة إنارة حوالين كل منطقة
        for (d in DISTRICTS) {
            for ((x0, z0, x1, z1) in listOf(
                floatArrayOf(-45.5f, -45.5f, 45.5f, -43f), floatArrayOf(-45.5f, 43f, 45.5f, 45.5f),
                floatArrayOf(-45.5f, -43f, -43f, 43f), floatArrayOf(43f, -43f, 45.5f, 43f))) {
                tiled(d.x + x0, d.z + z0, d.x + x1, d.z + z1, 0.03f, SIDEWALK, 0xE6DED0, 2.4f)
            }
        }
        for (r in intArrayOf(-150, -50, 50, 150)) for (k in -6..5) {
            val t = 12.5f + 25 * k
            if (intArrayOf(-150, -50, 50, 150).any { abs(t - it) < 8f }) continue
            for (side in intArrayOf(-1, 1)) {
                lamp(r + side * 5.6f, t, -side.toFloat(), 0f)
                lamp(t, r + side * 5.6f, 0f, -side.toFloat())
            }
        }
        // سيارات مركونة
        val colors = intArrayOf(0x8E1018, 0xD9DCDF, 0x1C2C4C, 0x17181A, 0x5A6068, 0x2B5A40, 0xB8A27A)
        for (d in DISTRICTS) for (k in 0..3) {
            val t = rand(-34f, 34f)
            if (abs(t) < 9f) continue
            val x: Float; val z: Float; val yaw: Float
            when (k) {
                0 -> { x = d.x + t; z = d.z - 47f; yaw = 90f }
                1 -> { x = d.x + t; z = d.z + 47f; yaw = -90f }
                2 -> { x = d.x - 47f; z = d.z + t; yaw = 0f }
                else -> { x = d.x + 47f; z = d.z + t; yaw = 180f }
            }
            Cars.parked(s(x, z), x, z, yaw, pick(SEDAN, SEDAN, SUV, CLASSIC, PICKUP, TAXI), colors[rnd.nextInt(colors.size)])
            val across = yaw == 90f || yaw == -90f
            block(x, z, if (across) 4.6f else 1.9f, if (across) 1.9f else 4.6f)
        }
    }

    private fun lamp(x: Float, z: Float, dx: Float, dz: Float) {
        val g = s(x, z)
        g.tube(x, 0f, z, 0.09f, 0.06f, 4.6f, 0x2A2E31, seg = 6, flags = GLOSS, cap = false)
        g.box(x + dx * 0.4f, 4.58f, z + dz * 0.4f, if (dx != 0f) 0.9f else 0.08f, 0.07f, if (dz != 0f) 0.9f else 0.08f, 0x2A2E31)
        g.box(x + dx * 0.85f, 4.5f, z + dz * 0.85f, 0.34f, 0.14f, 0.34f, 0x3A3F44)
        g.floor(x + dx * 0.85f, 4.425f, z + dz * 0.85f, 0.3f, 0.3f, WHITE, 0xFFE0A0, flags = LIT_NIGHT)
        g.box(x + dx * 0.85f, 4.42f, z + dz * 0.85f, 0.28f, 0.03f, 0.28f, 0xFFE0A0, flags = LIT_NIGHT, faces = 63)
        block(x, z, 0.2f, 0.2f)
    }

    private fun interior(d: District, layer: Int, color: Int, tile: Float) =
        tiled(d.x - 43f, d.z - 43f, d.x + 43f, d.z + 43f, 0.03f, layer, color, tile)

    // ---------- الأشجار والمفروشات ----------
    private fun tree(x: Float, z: Float, size: Float = 1f) {
        val g = s(x, z)
        g.tube(x, 0f, z, 0.2f * size, 0.12f * size, 2.8f * size, 0x8A7058, WOOD, 7, 1.5f, cap = false)
        g.box(x, 0.06f, z, 1.3f, 0.12f, 1.3f, 0x9A8066, SOIL, 1f)
        val k = c(x, z)
        val turn = rand(0f, 60f)
        val tint = pick(0xFFFFFF, 0xE8F0D8, 0xD8E8C8, 0xFFF4DC)
        for (i in 0..2) k.card(x, 1.8f * size, z, 4.2f * size, 3.8f * size, turn + i * 60, LEAVES, tint)
        k.floor(x, 3.7f * size, z, 3.6f * size, 3.6f * size, LEAVES, tint)
        block(x, z, 0.45f, 0.45f)
    }

    private fun cypress(x: Float, z: Float, h: Float = 7f) {
        s(x, z).tube(x, 0f, z, 0.14f, 0.1f, 1f, 0x7A6048, WOOD, 6, cap = false)
        val k = c(x, z)
        for (i in 0..2) k.card(x, 0.5f, z, h * 0.34f, h, i * 60f, CYPRESS)
        block(x, z, 0.5f, 0.5f)
    }

    private fun palm(x: Float, z: Float) {
        val g = s(x, z)
        g.tube(x, 0f, z, 0.24f, 0.16f, 5.2f, 0xA08660, WOOD, 7, 0.5f, cap = false)
        val k = c(x, z)
        for (i in 0 until 8) {
            val a = i * PI.toFloat() / 4
            val dx = cos(a); val dz = sin(a)
            val px = -dz * 0.45f; val pz = dx * 0.45f
            k.quad(floatArrayOf(x - px, 5.2f, z - pz, x + dx * 2.4f - px * 0.2f, 4.5f, z + dz * 2.4f - pz * 0.2f,
                x + dx * 2.4f + px * 0.2f, 4.5f, z + dz * 2.4f + pz * 0.2f, x + px, 5.2f, z + pz), 0x9CC060, TUFT, 0,
                floatArrayOf(0f, 1f, 1f, 1f, 1f, 0.2f, 0f, 0.2f))
        }
        block(x, z, 0.5f, 0.5f)
    }

    private fun tuft(x: Float, z: Float, size: Float) {
        val k = c(x, z)
        val a = rand(0f, 90f)
        k.card(x, 0f, z, size, size * 0.7f, a, TUFT)
        k.card(x, 0f, z, size, size * 0.7f, a + 90, TUFT)
    }

    private fun bench(x: Float, z: Float, yaw: Float) {
        val g = s(x, z).frame(x, 0f, z, yaw)
        g.box(0f, 0.45f, 0f, 1.8f, 0.08f, 0.5f, 0xC89060, WOOD, 1f)
        g.box(0f, 0.85f, -0.24f, 1.8f, 0.4f, 0.07f, 0xC89060, WOOD, 1f)
        for (e in intArrayOf(-1, 1)) g.box(e * 0.8f, 0.22f, 0f, 0.1f, 0.44f, 0.44f, 0x2A2C2E)
        val across = abs(yaw % 180f) < 1f
        block(x, z, if (across) 1.8f else 0.6f, if (across) 0.6f else 1.8f)
    }

    /** بسطة مع تندة. [goods] ألوان البضاعة */
    private fun stall(x: Float, z: Float, yaw: Float, cloth: Int, goods: IntArray) {
        val g = s(x, z).frame(x, 0f, z, yaw)
        g.box(0f, 0.5f, 0f, 2.4f, 1f, 1.1f, 0xB88A58, WOOD, 1.2f)
        for (e in intArrayOf(-1, 1)) g.box(e * 1.15f, 1.6f, -0.5f, 0.08f, 2.2f, 0.08f, 0x6A4A30, WOOD)
        for (i in 0 until 9) for (j in 0 until 3) g.ball(-1f + i * 0.25f, 1.08f, -0.3f + j * 0.28f, 0.12f, 0.1f, 0.12f, goods[(i / 3) % goods.size], seg = 6, rings = 3)
        val k = c(x, z).frame(x, 0f, z, yaw)
        k.quad(floatArrayOf(-1.4f, 2.35f, 0.9f, 1.4f, 2.35f, 0.9f, 1.4f, 2.8f, -0.6f, -1.4f, 2.8f, -0.6f), cloth, AWNING)
        k.decal(0f, 2.22f, 0.9f, 2.8f, 0.28f, AWNING, color = cloth, ru = 1f)
        val across = abs(yaw % 180f) < 1f
        block(x, z, if (across) 2.4f else 1.1f, if (across) 1.1f else 2.4f)
    }

    // ---------- البنايات ----------
    /** صف شبابيك على واجهة من واجهات بناية w×d */
    private fun windows(g: Geo, dir: Int, w: Float, d: Float, y: Float, layer: Int, ww: Float, wh: Float, gap: Float) {
        val len = if (dir % 2 == 0) w else d
        val n = max(1, ((len - 0.6f) / gap).toInt())
        val step = len / n
        for (i in 0 until n) {
            val t = -len / 2 + step * (i + 0.5f)
            val x = when (dir) { 1 -> w / 2 + 0.035f; 3 -> -w / 2 - 0.035f; else -> t }
            val z = when (dir) { 0 -> d / 2 + 0.035f; 2 -> -d / 2 - 0.035f; else -> t }
            g.decal(x, y, z, ww, wh, layer, dir, flags = night())
        }
    }

    private fun roofStuff(g: Geo, w: Float, d: Float, h: Float, wall: Int, color: Int) {
        for (e in intArrayOf(-1, 1)) {
            g.box(0f, h + 0.35f, e * (d / 2 - 0.1f), w, 0.7f, 0.2f, color, wall)
            g.box(e * (w / 2 - 0.1f), h + 0.35f, 0f, 0.2f, 0.7f, d - 0.4f, color, wall)
        }
        repeat(1 + rnd.nextInt(3)) {
            val x = rand(-w / 2 + 1, w / 2 - 1); val z = rand(-d / 2 + 1, d / 2 - 1)
            when (rnd.nextInt(4)) {
                0, 1 -> {
                    g.box(x, h + 0.25f, z, 0.8f, 0.5f, 0.8f, 0x55585C)
                    g.tube(x, h + 0.5f, z, 0.45f, 0.45f, 1f, pick(0xB03A2C, 0xE6E4DC, 0x2E5A8C), seg = 8, flags = GLOSS)
                }
                2 -> {
                    g.tube(x, h, z, 0.04f, 0.04f, 0.9f, 0x777777, seg = 5)
                    g.ball(x, h + 1.05f, z, 0.45f, 0.45f, 0.1f, 0xD8D8D8, seg = 8, rings = 4, flags = GLOSS)
                }
                else -> {
                    g.box(x, h + 0.75f, z, 1.8f, 1.5f, 1.6f, color, wall)
                    g.box(x, h + 1.55f, z, 2f, 0.1f, 1.8f, 0x9AA0A6, METAL, 1f)
                }
            }
        }
    }

    /** بيت شامي قديم: أرضي حجر وطابق خشب وطينة بارز */
    private fun oldHouse(g: Geo, k: Geo, w: Float, d: Float) {
        val plaster = pick(0xF0DCB8, 0xE8C8A0, 0xD8DCD0, 0xF2E6D0, 0xE6B898, 0xC8D4D8)
        val wall = pick(PLASTER, PLASTER_OLD, PLASTER)
        val floors = 1 + rnd.nextInt(2)
        val gh = 3.5f
        val h = gh + floors * 2.9f
        g.box(0f, gh / 2, 0f, w, gh, d, 0xF4E8D0, pick(STONE, STONE, ABLAQ), 2.6f, faces = 15)
        val jut = 0.45f
        g.box(0f, gh + (h - gh) / 2, jut / 2, w, h - gh, d + jut, plaster, wall, 4f, faces = 63)
        var bx = -w / 2 + 0.3f
        while (bx < w / 2) { g.box(bx, gh - 0.1f, d / 2 + jut / 2, 0.14f, 0.18f, jut + 0.05f, 0x6A4628, WOOD, 1f, faces = 63); bx += 0.8f }
        g.box(0f, gh, d / 2 + jut - 0.02f, w, 0.16f, 0.12f, 0x7A5030, WOOD, 1f)
        val style = pick(WIN_ARCH, WIN_SHUTTER, WIN_SHUTTER)
        for (f in 0 until floors) {
            val y = gh + f * 2.9f + 1.45f
            windows(g, 0, w, d + jut * 2, y, style, 1.45f, 1.85f, 2.5f)
            windows(g, 2, w, d, y, WIN_SHUTTER, 1.2f, 1.6f, 3.4f)
            if (rnd.nextBoolean()) windows(g, 1, w, d, y, style, 1.2f, 1.6f, 4f)
            if (rnd.nextBoolean()) windows(g, 3, w, d, y, style, 1.2f, 1.6f, 4f)
        }
        if (rnd.nextFloat() < 0.45f) { // مشربية
            val y = gh + 1.5f
            val z = d / 2 + jut
            g.box(0f, y, z + 0.3f, 2.6f, 2.1f, 0.6f, 0xB88858, WOOD, 1f)
            g.decal(0f, y, z + 0.63f, 2.4f, 1.8f, MASHRABIYA, ru = 1.5f)
            for (e in intArrayOf(-1, 1)) g.decal(e * 1.32f, y, z + 0.3f, 0.55f, 1.8f, MASHRABIYA, if (e > 0) 1 else 3, ru = 0.4f)
            g.box(0f, y + 1.15f, z + 0.36f, 2.9f, 0.14f, 0.82f, 0x6A4628, WOOD, 1f, faces = 63)
        }
        val front = d / 2 + 0.035f
        val doorX = if (rnd.nextBoolean()) -w / 4 else w / 4
        g.decal(doorX, 1.45f, front, 2.1f, 2.9f, DOOR)
        g.box(doorX, 0.08f, d / 2 + 0.25f, 1.8f, 0.16f, 0.5f, 0xD8CCB4, STONE_W, 1f)
        if (rnd.nextFloat() < 0.35f) g.decal(-doorX, 1.4f, front, 2.4f, 2.8f, pick(SHOP_SPICE, SHOP_CLOTH, SHOP_CLOSED, SHOP_BOOK), flags = NIGHT)
        else g.decal(-doorX, 1.8f, front, 1.5f, 1.7f, WIN_GRILL, flags = night())
        windows(g, 2, w, d, 1.8f, WIN_GRILL, 1.1f, 1.3f, 4f)
        roofStuff(g, w, d, h, wall, plaster)
        if (rnd.nextFloat() < 0.25f) k.decal(0f, h + 1.1f, 0f, w * 0.8f, 1.6f, LAUNDRY)
    }

    /** بناية سكنية ببلكونات ومحلات أرضية */
    private fun apartment(g: Geo, k: Geo, w: Float, d: Float) {
        val wall = pick(PLASTER, PLASTER, STONE_W, PLASTER_OLD, BRICK)
        val color = if (wall == BRICK) 0xF4E4D4 else pick(0xF4EAD4, 0xE6D4B4, 0xFFF6E8, 0xD8CDBC, 0xEFD9C0, 0xDDE2E0)
        val floors = 3 + rnd.nextInt(3)
        val gh = 3.6f
        val h = gh + floors * 3f
        g.box(0f, gh / 2, 0f, w, gh, d, 0xE0D0B0, STONE, 2.6f, faces = 15)
        g.box(0f, gh + (h - gh) / 2, 0f, w, h - gh, d, color, wall, 4f)
        g.box(0f, gh + 0.05f, 0f, w + 0.25f, 0.22f, d + 0.25f, 0xD8CCB4, CONCRETE, 2f, faces = 63)
        val win = pick(WIN_SHUTTER, WIN_CURTAIN, WIN_CURTAIN)
        val balcony = rnd.nextInt(3)
        val rail = pick(0x404448, 0x808890, 0x6A4A30, 0xE0E0E0)
        val awning = pick(0xC05040, 0x4C7C9C, 0x5C8C5C, 0xD8A050)
        for (f in 0 until floors) {
            val y = gh + f * 3f + 1.5f
            windows(g, 0, w, d, y, win, 1.5f, 1.9f, 2.7f)
            windows(g, 2, w, d, y, win, 1.2f, 1.6f, 3.2f)
            if (f % 2 == 0 || floors < 4) { windows(g, 1, w, d, y, win, 1.2f, 1.6f, 4f); windows(g, 3, w, d, y, win, 1.2f, 1.6f, 4f) }
            if (balcony > 0) {
                val bw = if (balcony == 1) w * 0.92f else w * 0.42f
                val bx = if (balcony == 1) 0f else if (f % 2 == 0) -w * 0.24f else w * 0.24f
                val by = y - 1.15f
                val z = d / 2
                g.box(bx, by, z + 0.5f, bw, 0.14f, 1f, 0xCFC4AC, CONCRETE, 1.5f, faces = 63)
                k.decal(bx, by + 0.55f, z + 0.98f, bw, 0.95f, RAILING, color = rail, ru = bw / 1.3f)
                for (e in intArrayOf(-1, 1)) k.decal(bx + e * bw / 2, by + 0.55f, z + 0.5f, 0.96f, 0.95f, RAILING, if (e > 0) 1 else 3, rail, ru = 0.75f)
                if (rnd.nextFloat() < 0.2f) k.decal(bx, by + 0.35f, z + 1.02f, bw * 0.85f, 1.1f, LAUNDRY)
                if (rnd.nextFloat() < 0.18f) g.box(bx + bw * 0.3f, by + 0.3f, z + 0.65f, 0.4f, 0.45f, 0.4f, 0x6A8C40, WHITE)
                if (rnd.nextFloat() < 0.12f) k.quad(floatArrayOf(bx - bw / 2, y + 0.55f, z + 1.15f, bx + bw / 2, y + 0.55f, z + 1.15f,
                    bx + bw / 2, y + 1.1f, z + 0.04f, bx - bw / 2, y + 1.1f, z + 0.04f), awning, AWNING)
            }
            if (rnd.nextFloat() < 0.4f) {
                val e = if (rnd.nextBoolean()) 1 else -1
                g.box(e * (w / 2 - 0.55f), y - 0.2f, d / 2 + 0.16f, 0.75f, 0.45f, 0.3f, 0xE4E4E0, flags = GLOSS)
            }
        }
        val n = max(1, (w / 3.4f).toInt())
        val step = w / n
        for (i in 0 until n) {
            val x = -w / 2 + step * (i + 0.5f)
            if (i == 0 && n > 1) g.decal(x, 1.45f, d / 2 + 0.035f, 1.9f, 2.9f, DOOR)
            else {
                val shop = pick(SHOP_SPICE, SHOP_SWEET, SHOP_CLOTH, SHOP_JUICE, SHOP_BOOK, SHOP_CLOSED)
                g.decal(x, 1.62f, d / 2 + 0.035f, step - 0.25f, 3.1f, shop, flags = if (shop == SHOP_CLOSED) 0 else NIGHT)
                if (rnd.nextBoolean()) k.quad(floatArrayOf(x - step / 2 + 0.15f, 2.35f, d / 2 + 1.15f, x + step / 2 - 0.15f, 2.35f, d / 2 + 1.15f,
                    x + step / 2 - 0.15f, 2.75f, d / 2 + 0.05f, x - step / 2 + 0.15f, 2.75f, d / 2 + 0.05f), awning, AWNING)
            }
        }
        roofStuff(g, w, d, h, wall, color)
    }

    /** بناية راقية من الحجر الأبيض */
    private fun elegant(g: Geo, k: Geo, w: Float, d: Float) {
        val floors = 3 + rnd.nextInt(2)
        val h = 1f + floors * 3.2f
        val color = pick(0xFFFFFF, 0xF4ECDC, 0xE8E4DC)
        g.box(0f, 0.6f, 0f, w + 0.2f, 1.2f, d + 0.2f, 0xC8B8A0, STONE, 2.4f)
        g.box(0f, h / 2 + 0.5f, 0f, w, h - 1f, d, color, STONE_W, 3f)
        val win = pick(WIN_CURTAIN, WIN_SHUTTER)
        for (f in 0 until floors) {
            val y = 1f + f * 3.2f + 1.7f
            for (dir in 0..3) windows(g, dir, w, d, y, win, 1.25f, 2.2f, 2.6f)
            g.box(0f, 1f + (f + 1) * 3.2f, 0f, w + 0.4f, 0.18f, d + 0.4f, 0xE8E0D0, STONE_W, 2f, faces = 63)
            if (f == 1) {
                g.box(0f, y - 1.25f, d / 2 + 0.55f, w * 0.5f, 0.14f, 1.1f, 0xE8E0D0, STONE_W, 2f, faces = 63)
                k.decal(0f, y - 0.7f, d / 2 + 1.08f, w * 0.5f, 0.95f, RAILING, color = 0x303236, ru = w * 0.4f)
            }
        }
        for (e in intArrayOf(-1, 1)) g.tube(e * 1.4f, 0f, d / 2 + 0.7f, 0.18f, 0.16f, 3.2f, color, STONE_W, 9)
        g.box(0f, 3.35f, d / 2 + 0.55f, 3.6f, 0.3f, 1.3f, 0xE8E0D0, STONE_W, 2f, faces = 63)
        g.decal(0f, 1.6f, d / 2 + 0.115f, 2.2f, 3f, DOOR)
        roofStuff(g, w, d, h, STONE_W, color)
    }

    private fun tower(g: Geo, k: Geo, w: Float, d: Float, floors: Int) {
        val h = 4f + floors * 3f
        val tint = pick(0xFFFFFF, 0xD0E8FF, 0xE8F0E0, 0xFFE8D0)
        g.box(0f, 2f, 0f, w, 4f, d, 0xD8D0C0, MARBLE, 4f, faces = 15)
        g.box(0f, 4f + (h - 4f) / 2, 0f, w - 0.6f, h - 4f, d - 0.6f, tint, GLASSWALL, 12f, GLOSS or NIGHT)
        for (e in intArrayOf(-1, 1)) for (e2 in intArrayOf(-1, 1)) g.box(e * (w / 2 - 0.35f), h / 2 + 0.3f, e2 * (d / 2 - 0.35f), 0.7f, h + 0.6f, 0.7f, 0xE8E4DA, CONCRETE, 3f)
        g.box(0f, h + 0.2f, 0f, w, 0.4f, d, 0xC8C4BC, CONCRETE, 3f, faces = 63)
        g.box(0f, h + 1.4f, 0f, w * 0.4f, 2f, d * 0.4f, 0xB0ACA4, CONCRETE, 3f)
        g.tube(0f, h + 2.4f, 0f, 0.08f, 0.03f, 4f, 0x888888, seg = 5)
        g.ball(0f, h + 6.5f, 0f, 0.14f, 0.14f, 0.14f, 0xFF3030, flags = GLOWS, seg = 6, rings = 4)
        g.box(0f, 3.5f, d / 2 + 1.1f, 5f, 0.22f, 2.2f, 0x9AA0A8, METAL, 1f, faces = 63)
        g.decal(0f, 1.6f, d / 2 + 0.04f, 3.4f, 3f, SHOP_CLOSED, color = 0x8AA8C0, flags = GLOSS)
        k.decal(0f, 4.3f, d / 2 + 0.06f, 4f, 0.6f, AWNING, color = 0x3A5A7A)
    }

    /** بيت مدمر: جدران مكسرة وسقوف مكشوفة وردم */
    private fun ruin(g: Geo, k: Geo, w: Float, d: Float) {
        val wall = pick(PLASTER_OLD, CONCRETE, BRICK, PLASTER_OLD)
        val color = pick(0xE0D4C0, 0xC8BCA8, 0xD8C8B0, 0xB8B0A4)
        val floors = 1 + rnd.nextInt(3)
        val top = floors * 3f
        for (dir in 0..3) {
            val len = if (dir % 2 == 0) w else d
            var t = -len / 2
            var level = rand(top * 0.4f, top + 0.6f)
            while (t < len / 2 - 0.05f) {
                val sw = min(rand(0.9f, 1.8f), len / 2 - t)
                level = (level + rand(-2.2f, 2f)).coerceIn(0.2f, top + 0.8f)
                if (dir == 0 && rnd.nextFloat() < 0.12f) level = 0.25f
                val cx = when (dir) { 1 -> w / 2 - 0.15f; 3 -> -w / 2 + 0.15f; else -> t + sw / 2 }
                val cz = when (dir) { 0 -> d / 2 - 0.15f; 2 -> -d / 2 + 0.15f; else -> t + sw / 2 }
                val bw = if (dir % 2 == 0) sw else 0.3f
                val bd = if (dir % 2 == 0) 0.3f else sw
                g.box(cx, level / 2, cz, bw, level, bd, color, wall, 3f)
                // قطعة مكسورة فوق الجدار
                if (level > 1f && rnd.nextBoolean()) g.box(cx + rand(-0.2f, 0.2f), level + 0.18f, cz, bw * 0.45f, 0.4f, bd * 0.7f, color, BRICK, 1.5f, faces = 63)
                if (level > 1f && rnd.nextFloat() < 0.3f) g.tube(cx, level, cz, 0.018f, 0.018f, rand(0.3f, 0.9f), 0x5A3426, seg = 4, cap = false)
                val wx = when (dir) { 1 -> w / 2 + 0.02f; 3 -> -w / 2 - 0.02f; else -> cx }
                val wz = when (dir) { 0 -> d / 2 + 0.02f; 2 -> -d / 2 - 0.02f; else -> cz }
                var y = 1.6f
                while (y + 1f < level) {
                    if (rnd.nextFloat() < 0.55f) g.decal(wx, y, wz, min(sw, 1.3f), 1.5f, WIN_BROKEN, dir)
                    y += 3f
                }
                t += sw
            }
        }
        for (f in 1 until floors) {
            val part = rand(0.35f, 0.75f)
            g.box(-w / 2 * (1 - part), f * 3f, -d * 0.12f, w * part, 0.22f, d * 0.7f, 0xB8B0A0, CONCRETE, 2f, faces = 63)
            g.box(-w / 2 * (1 - part) + w * part / 2, f * 3f - 0.5f, -d * 0.1f, 1.1f, 0.16f, d * 0.4f, 0xA8A094, CONCRETE, 2f, faces = 63)
        }
        rubble(g, 0f, d * 0.2f, w * 0.35f)
        rubble(g, rand(-w / 3, w / 3), d / 2 + 0.6f, 1.2f)
    }

    private fun rubble(g: Geo, x: Float, z: Float, r: Float) {
        g.ball(x, -0.05f, z, r, r * 0.18f, r * 0.85f, 0xC8BCA8, RUBBLE, 7, 3, true)
        repeat((r * 14).toInt()) {
            val a = rand(0f, 6.28f); val rr = rand(0.2f, 1.25f) * r
            val s = rand(0.12f, 0.4f)
            val y = max(0.06f, r * 0.4f * (1 - rr / r))
            val px = x + cos(a) * rr; val pz = z + sin(a) * rr * 0.85f
            g.quad(floatArrayOf(px - s, y, pz, px, y + rand(0.05f, 0.3f), pz + s, px + s, y + rand(0f, 0.2f), pz, px, y - 0.02f, pz - s),
                pick(0xD0C4B0, 0xA89C8C, 0xC89878, 0x8C8478), pick(CONCRETE, BRICK, PLASTER_OLD))
        }
    }

    private enum class Kind { OLD, APART, ELEGANT, RUIN }

    /**
     * بناية بمكان معين. facing: 0 جنوب، 90 شرق، 180 شمال، 270 غرب
     */
    private fun building(kind: Kind, x: Float, z: Float, w: Float, d: Float, facing: Float) {
        val g = s(x, z).frame(x, 0f, z, facing)
        val k = c(x, z).frame(x, 0f, z, facing)
        when (kind) {
            Kind.OLD -> oldHouse(g, k, w, d)
            Kind.APART -> apartment(g, k, w, d)
            Kind.ELEGANT -> elegant(g, k, w, d)
            Kind.RUIN -> ruin(g, k, w, d)
        }
        val turned = facing == 90f || facing == 270f
        block(x, z, if (turned) d else w, if (turned) w else d)
    }

    /**
     * صف بنايات على طول خط: من (x0) لـ(x1) على محور، مع فتحة دخول بالنص.
     * edge: 0 شمال، 1 جنوب، 2 غرب، 3 شرق (حدود المنطقة)
     */
    private fun row(d: District, edge: Int, kinds: List<Kind>, gap: Boolean = true, line: Float = 43f, span: Float = if (edge < 2) 43f else 31f, depth: Float = 11f) {
        var t = -span
        while (t < span - 5f) {
            var w = rand(6.5f, 11f)
            if (gap && t < 3.5f && t + w > -3.5f) {
                if (-3.5f - t >= 5f) w = -3.5f - t else { t = 3.5f; continue }
            }
            w = min(w, span - t)
            if (w < 5f) break
            val dp = rand(depth - 2.5f, depth)
            val kind = kinds[rnd.nextInt(kinds.size)]
            val off = line - dp / 2 - 0.1f
            val m = t + w / 2
            when (edge) {
                0 -> building(kind, d.x + m, d.z - off, w - 0.15f, dp, 180f)
                1 -> building(kind, d.x + m, d.z + off, w - 0.15f, dp, 0f)
                2 -> building(kind, d.x - off, d.z + m, w - 0.15f, dp, 270f)
                else -> building(kind, d.x + off, d.z + m, w - 0.15f, dp, 90f)
            }
            t += w + if (rnd.nextFloat() < 0.18f) 1.4f else 0f
        }
    }

    // ---------- الجامع الأموي ----------
    private fun column(x: Float, z: Float, h: Float, r: Float = 0.3f, color: Int = 0xF0E4CC) {
        val g = s(x, z)
        g.box(x, 0.15f, z, r * 3, 0.3f, r * 3, color, STONE_W, 1f)
        g.tube(x, 0.3f, z, r, r * 0.85f, h - 0.6f, color, STONE_W, 9, 1.5f, cap = false)
        g.box(x, h - 0.15f, z, r * 3.2f, 0.3f, r * 3.2f, color, STONE, 1f, faces = 63)
        block(x, z, r * 2, r * 2)
    }

    /** قوس أبلق بين نقطتين على محور x (أو z إذا alongZ) */
    private fun arch(cx: Float, cz: Float, y: Float, r: Float, thick: Float, alongZ: Boolean) {
        val g = s(cx, cz)
        val n = 9
        for (i in 0 until n) {
            val a = (i + 0.5f) * PI.toFloat() / n
            val t = cos(a) * r
            val h = y + sin(a) * r * 0.75f
            val color = if (i % 2 == 0) 0xF2E8D0 else 0x6A5C50
            val size = r * PI.toFloat() / n * 1.05f
            g.box(cx + if (alongZ) 0f else t, h, cz + if (alongZ) t else 0f, if (alongZ) thick else size, 0.36f, if (alongZ) size else thick, color, STONE_W, 1f, faces = 63)
        }
    }

    private fun minaretBride(x: Float, z: Float) {
        val g = s(x, z)
        g.box(x, 10f, z, 4f, 20f, 4f, 0xF0DEBC, STONE, 3f)
        for (e in intArrayOf(-1, 1)) for (y in floatArrayOf(8f, 14f)) g.decal(x, y, z + e * 2.04f, 1.4f, 2f, WIN_ARCH, if (e > 0) 0 else 2, flags = NIGHT)
        g.box(x, 20.3f, z, 5.4f, 0.6f, 5.4f, 0xD8C49C, STONE, 2f, faces = 63)
        val k = c(x, z)
        for (dir in 0..3) k.decal(x + floatArrayOf(0f, 2.65f, 0f, -2.65f)[dir], 21.1f, z + floatArrayOf(2.65f, 0f, -2.65f, 0f)[dir], 5.3f, 1f, RAILING, dir, 0xD0B080, ru = 4f)
        g.tube(x, 20.6f, z, 1.5f, 1.5f, 5f, 0xF0DEBC, STONE, 8, 3f)
        for (dir in 0..3) g.decal(x + floatArrayOf(0f, 1.45f, 0f, -1.45f)[dir], 23f, z + floatArrayOf(1.45f, 0f, -1.45f, 0f)[dir], 0.9f, 1.8f, WIN_ARCH, dir, flags = NIGHT)
        g.tube(x, 25.6f, z, 2f, 2f, 0.4f, 0xD8C49C, STONE, 8)
        g.tube(x, 26f, z, 1.1f, 1.1f, 2.6f, 0xF0DEBC, STONE, 8)
        g.tube(x, 28.6f, z, 1.4f, 0.05f, 3.4f, 0x8C9AA0, METAL, 10, 1f, GLOSS)
        g.ball(x, 32.2f, z, 0.25f, 0.4f, 0.25f, 0xF0C040, flags = GLOSS)
        g.floor(x, 20.62f, z, 3.4f, 3.4f, WHITE, 0x70FFB0, flags = LIT_NIGHT)
        block(x, z, 4f, 4f)
    }

    private fun minaretJesus(x: Float, z: Float) {
        val g = s(x, z)
        g.box(x, 13f, z, 4.2f, 26f, 4.2f, 0xFFFFFF, STONE_W, 3f)
        for (e in intArrayOf(-1, 1)) for (y in floatArrayOf(12f, 19f, 23.5f)) {
            g.decal(x, y, z + e * 2.14f, 1.3f, 2f, WIN_ARCH, if (e > 0) 0 else 2, flags = NIGHT)
            g.decal(x + e * 2.14f, y, z, 1.3f, 2f, WIN_ARCH, if (e > 0) 1 else 3, flags = NIGHT)
        }
        g.box(x, 26.3f, z, 5.6f, 0.6f, 5.6f, 0xE0D4BC, STONE_W, 2f, faces = 63)
        g.tube(x, 26.6f, z, 1.6f, 1.6f, 4f, 0xF8F0E0, STONE_W, 8)
        g.tube(x, 30.6f, z, 2.1f, 2.1f, 0.4f, 0xD8C49C, STONE, 8)
        g.tube(x, 31f, z, 1f, 0.8f, 3f, 0xF8F0E0, STONE_W, 8)
        g.ball(x, 34.4f, z, 0.95f, 1.1f, 0.95f, 0x8C9AA0, METAL, flags = GLOSS)
        g.tube(x, 35.3f, z, 0.08f, 0.04f, 2f, 0xF0C040, seg = 5, flags = GLOSS)
        block(x, z, 4.2f, 4.2f)
    }

    private fun mosque() {
        val cx = 0f
        val cz = 0f
        tiled(cx - 27f, cz - 23f, cx + 27f, cz + 27f, 0.05f, MARBLE, 0xFFFFFF, 6f)
        // السور الخارجي مع ثلاث بوابات
        fun wall(x: Float, z: Float, w: Float, d: Float) {
            val g = s(x, z)
            g.box(x, 4f, z, w, 8f, d, 0xF0DCB4, STONE, 3f)
            g.box(x, 8.15f, z, w + 0.3f, 0.3f, d + 0.3f, 0xD8C49C, STONE, 2f, faces = 63)
            var t = -max(w, d) / 2 + 1f
            while (t < max(w, d) / 2 - 0.5f) {
                g.box(x + if (w > d) t else 0f, 8.6f, z + if (w > d) 0f else t, if (w > d) 0.9f else d, 0.6f, if (w > d) d else 0.9f, 0xF0DCB4, STONE, 1f)
                t += 2f
            }
            block(x, z, w, d)
        }
        for (e in intArrayOf(-1, 1)) {
            wall(e * 16f, -23f, 24f, 1.2f)
            wall(e * 28f, -13f, 1.2f, 21f)
            wall(e * 28f, 16f, 1.2f, 23f)
        }
        for (gate in listOf(floatArrayOf(0f, -23f, 0f), floatArrayOf(-28f, 1f, 1f), floatArrayOf(28f, 1f, 1f))) {
            val x = gate[0]; val z = gate[1]; val side = gate[2] > 0
            val g = s(x, z)
            val half = if (side) 3.5f else 4f
            arch(x, z, 4.4f, half, 1.6f, side)
            g.box(x, 8.4f, z, if (side) 1.5f else 8.2f, 2.6f, if (side) 7.2f else 1.5f, 0xF0DCB4, ABLAQ, 3f, faces = 63)
            for (e in intArrayOf(-1, 1)) g.box(x + if (side) 0f else e * half, 2.4f, z + if (side) e * half else 0f, 1.6f, 4.8f, 1.6f, 0xE8D4AC, ABLAQ, 2.4f)
        }
        // الأروقة
        var x = -24f
        while (x <= 24f) {
            if (abs(x) > 3f) column(x, -18f, 4.6f)
            x += 4.5f
        }
        var z = -13.5f
        while (z <= 4.5f) { column(-24f, z, 4.6f); column(24f, z, 4.6f); z += 4.5f }
        x = -21.75f
        while (x < 22f) { arch(x, -18f, 4.6f, 2.1f, 0.5f, false); x += 4.5f }
        z = -15.75f
        while (z < 6f) { arch(-24f, z, 4.6f, 2.1f, 0.5f, true); arch(24f, z, 4.6f, 2.1f, 0.5f, true); z += 4.5f }
        for (e in intArrayOf(-1, 1)) {
            s(e * 26f, -6f).box(e * 25.8f, 6.7f, -6.5f, 4.6f, 0.5f, 24f, 0xD8C49C, STONE, 2f, faces = 63)
            s(e * 14f, -20f).box(e * 13.5f, 6.7f, -20.4f, 21f, 0.5f, 5f, 0xD8C49C, STONE, 2f, faces = 63)
        }
        // حرم الصلاة جنوب الصحن
        for (e in intArrayOf(-1, 1)) {
            val g = s(e * 16f, 16f)
            g.box(e * 17f, 4.5f, 17f, 20f, 9f, 17f, 0xF0DEBA, STONE, 3.2f)
            var t = 9f
            while (t < 26f) {
                g.decal(e * t, 3f, 8.45f, 2.6f, 5f, DOOR, 2)
                g.decal(e * t, 7.3f, 8.45f, 1.6f, 1.9f, WIN_ARCH, 2, flags = NIGHT)
                t += 4f
            }
            // سطح رصاصي مائل
            g.quad(floatArrayOf(e * 17f - 10, 9f, 8.3f, e * 17f - 10, 12f, 17f, e * 17f + 10, 12f, 17f, e * 17f + 10, 9f, 8.3f), 0xA8B0B8, METAL, GLOSS,
                floatArrayOf(0f, 3f, 0f, 0f, 7f, 0f, 7f, 3f))
            g.quad(floatArrayOf(e * 17f - 10, 12f, 17f, e * 17f - 10, 9f, 25.7f, e * 17f + 10, 9f, 25.7f, e * 17f + 10, 12f, 17f), 0xA8B0B8, METAL, GLOSS,
                floatArrayOf(0f, 3f, 0f, 0f, 7f, 0f, 7f, 3f))
        }
        val g = s(0f, 16f)
        g.box(0f, 7f, 16f, 14f, 14f, 19f, 0xF4E2C0, STONE, 3.2f)
        // واجهة الفسيفساء المثلثة
        g.decal(0f, 10f, 6.44f, 13f, 7f, MOSAIC, 2, flags = GLOSS)
        g.quad(floatArrayOf(7f, 14f, 6.5f, -7f, 14f, 6.5f, -0.01f, 18.5f, 6.5f, 0.01f, 18.5f, 6.5f), 0xFFFFFF, MOSAIC, GLOSS,
            floatArrayOf(0f, 1f, 1f, 1f, 0.5f, 0.2f, 0.5f, 0.2f))
        g.decal(0f, 3.4f, 6.4f, 4.4f, 6.4f, DOOR, 2)
        for (e in intArrayOf(-1, 1)) { g.decal(e * 4.6f, 2.8f, 6.4f, 2.8f, 4.6f, DOOR, 2); g.decal(e * 4.6f, 7.6f, 6.41f, 1.7f, 2.1f, WIN_ARCH, 2, flags = NIGHT) }
        g.tube(0f, 14f, 17f, 5.4f, 5.4f, 3.4f, 0xF0DEBA, STONE, 8, 3f)
        for (k in 0..7) {
            val a = k * PI.toFloat() / 4
            g.ball(sin(a) * 5.3f, 15.6f, 17f + cos(a) * 5.3f, 0.5f, 0.9f, 0.5f, 0x2A2018, seg = 6, rings = 4)
        }
        g.ball(0f, 17.4f, 17f, 5.2f, 5.6f, 5.2f, 0x98A8B0, METAL, 18, 7, true, GLOSS)
        g.tube(0f, 22.8f, 17f, 0.12f, 0.06f, 2.2f, 0xF0C040, seg = 6, flags = GLOSS)
        g.ball(0f, 23.8f, 17f, 0.34f, 0.34f, 0.34f, 0xF0C040, flags = GLOSS)
        block(0f, 17f, 54f, 17.6f)
        minaretBride(-9f, -23f)
        minaretJesus(27f, 25f)
        minaretBride(-27f, 25f)
        // قبة الخزنة على أعمدة
        for (k in 0..7) { val a = k * PI.toFloat() / 4; column(-13f + cos(a) * 2.6f, -6f + sin(a) * 2.6f, 3.4f, 0.22f) }
        val t = s(-13f, -6f)
        t.tube(-13f, 3.4f, -6f, 3.2f, 3.2f, 2.6f, 0xFFF0D0, MOSAIC, 8, 3f)
        t.ball(-13f, 6f, -6f, 3.1f, 2.2f, 3.1f, 0x98A8B0, METAL, 12, 5, true, GLOSS)
        // فسقية الوضوء
        val f = s(6f, -6f)
        f.tube(6f, 0f, -6f, 2.4f, 2.4f, 0.55f, 0xF0E4CC, STONE_W, 8, 2f, cap = false)
        f.tube(6f, 0.42f, -6f, 2.3f, 2.3f, 0.01f, 0x60C0C8, seg = 8, flags = WATER)
        f.tube(6f, 0f, -6f, 0.3f, 0.22f, 1.5f, 0xF0E4CC, STONE_W, 8)
        f.ball(6f, 1.6f, -6f, 0.7f, 0.18f, 0.7f, 0xF0E4CC, STONE_W)
        block(6f, -6f, 4.4f, 4.4f)
    }

    private fun oldCity() {
        val d = DISTRICTS[4]
        interior(d, COBBLE, 0xF0E8DC, 4f)
        mosque()
        row(d, 0, listOf(Kind.OLD))
        row(d, 1, listOf(Kind.OLD), depth = 10f)
        row(d, 2, listOf(Kind.OLD), depth = 10f)
        row(d, 3, listOf(Kind.OLD), depth = 10f)
        val spice = intArrayOf(0xD05020, 0xE0A020, 0x708830)
        stall(-9f, -27f, 0f, 0xB05040, spice)
        stall(10f, -27f, 0f, 0x407060, intArrayOf(0xE07818, 0xC02830, 0x88A830))
        for (e in intArrayOf(-1, 1)) { tree(e * 17f, -27f, 0.85f); bench(e * 31f, -12f, 90f); cypress(e * 31f, 14f) }
    }

    // ---------- المرجة ومحطة الحجاز ----------
    private fun marjeh() {
        val d = DISTRICTS[1]
        interior(d, SIDEWALK, 0xF4EADC, 3f)
        val z = d.z - 30f
        val g = s(0f, z).frame(0f, 0f, z)
        val k = c(0f, z).frame(0f, 0f, z)
        val ochre = 0xF0C890
        for (e in intArrayOf(-1, 1)) {
            g.box(e * 14f, 4.5f, 0f, 16f, 9f, 11f, ochre, PLASTER, 4f)
            g.box(e * 14f, 9.2f, 0f, 16.4f, 0.4f, 11.4f, 0xE8DCC0, STONE_W, 2f, faces = 63)
            for (i in 0..4) {
                val x = e * (8.2f + i * 2.9f)
                g.decal(x, 2.4f, 5.55f, 2.2f, 3.8f, WIN_ARCH, flags = NIGHT)
                g.decal(x, 6.6f, 5.55f, 1.6f, 2.2f, WIN_SHUTTER, flags = NIGHT)
                g.decal(x, 6.6f, -5.55f, 1.6f, 2.2f, WIN_SHUTTER, 2)
            }
        }
        g.box(0f, 6f, 0.6f, 12.4f, 12f, 12f, ochre, STONE, 3f)
        g.box(0f, 12.3f, 0.6f, 13f, 0.6f, 12.6f, 0xE8DCC0, STONE_W, 2f, faces = 63)
        for (x in floatArrayOf(-3.8f, 0f, 3.8f)) {
            g.decal(x, 2.8f, 6.65f, 3f, 5.4f, DOOR)
            g.decal(x, 7.6f, 6.65f, 2.4f, 3f, WIN_ARCH, flags = NIGHT)
        }
        g.ball(0f, 10.6f, 6.62f, 1.15f, 1.15f, 0.08f, 0xFFF4DC, seg = 16, rings = 8, flags = LIT_NIGHT)
        g.box(0f, 11f, 6.74f, 0.09f, 0.8f, 0.04f, 0x181818)
        g.box(0.28f, 10.6f, 6.75f, 0.58f, 0.09f, 0.04f, 0x181818)
        block(0f, z, 45f, 11.2f)
        block(0f, z + 0.6f, 12.4f, 12f)
        // القاطرة البخارية القديمة قدام المحطة
        val lz = d.z - 17f
        val l = s(-14f, lz)
        for (e in intArrayOf(-1, 1)) l.box(-14f, 0.08f, lz + e * 0.72f, 13f, 0.14f, 0.1f, 0x6A6460, flags = GLOSS)
        var tie = -20f
        while (tie <= -8f) { l.box(tie, 0.03f, lz, 0.35f, 0.06f, 2.1f, 0x8A6A4A, WOOD, 1f); tie += 0.8f }
        l.ball(-13f, 1.75f, lz, 3.1f, 0.85f, 0.85f, 0x1C1E22, flags = GLOSS, seg = 14, rings = 8)
        l.box(-14f, 1.0f, lz, 6f, 0.35f, 1.5f, 0x8A1C18, flags = GLOSS)
        l.box(-17.2f, 2.1f, lz, 2f, 2.4f, 1.9f, 0x23262B, flags = GLOSS)
        l.box(-17.2f, 3.4f, lz, 2.4f, 0.18f, 2.2f, 0x8A1C18, flags = GLOSS)
        for (e in intArrayOf(-1, 1)) l.decal(-17.2f, 2.5f, lz + e * 0.97f, 1.1f, 0.9f, WIN_CURTAIN, if (e > 0) 0 else 2)
        l.tube(-11f, 2.3f, lz, 0.22f, 0.3f, 1.3f, 0x1C1E22, seg = 10, flags = GLOSS)
        for (x in floatArrayOf(-16.5f, -14.6f, -12.7f, -11f)) for (e in intArrayOf(-1, 1)) {
            l.ball(x, 0.65f, lz + e * 0.8f, 0.6f, 0.6f, 0.09f, 0x8A1C18, seg = 14, rings = 7, flags = GLOSS)
            l.ball(x, 0.65f, lz + e * 0.9f, 0.16f, 0.16f, 0.06f, 0xD8D8D8, flags = GLOSS)
        }
        block(-14f, lz, 9f, 2f)
        // عمود المرجة
        val m = d.z + 6f
        val col = s(0f, m)
        col.tube(0f, 0f, m, 7f, 7f, 0.55f, 0xF0E4CC, STONE_W, 16, 3f, cap = false)
        col.tube(0f, 0.4f, m, 6.8f, 6.8f, 0.01f, 0x50B0C0, seg = 16, flags = WATER)
        col.box(0f, 1f, m, 3.4f, 2f, 3.4f, 0xE8D8B8, STONE, 2f)
        col.box(0f, 2.5f, m, 2.4f, 1f, 2.4f, 0xD8C8A8, STONE_W, 1f)
        col.tube(0f, 3f, m, 0.62f, 0.48f, 11f, 0x584830, METAL, 12, 1f, GLOSS)
        col.box(0f, 14.3f, m, 1.7f, 0.5f, 1.7f, 0x6A5A38, flags = GLOSS, faces = 63)
        col.box(0f, 15f, m, 1.2f, 0.9f, 1.2f, 0x8A7448, flags = GLOSS)
        col.ball(0f, 15.45f, m, 0.6f, 0.65f, 0.6f, 0x9A8450, half = true, flags = GLOSS)
        col.tube(0.6f, 14.5f, m + 0.6f, 0.11f, 0.09f, 2.2f, 0x9A8450, seg = 6, flags = GLOSS)
        block(0f, m, 14f, 14f)
        for (i in 0 until 10) {
            val a = i * PI.toFloat() / 5 + 0.3f
            val x = cos(a) * 11f; val zz = m + sin(a) * 11f
            if (i % 2 == 0) bench(x, zz, if (abs(sin(a)) > 0.7f) 0f else 90f) else palm(x, zz)
        }
        stall(14f, d.z + 22f, 180f, 0xC07030, intArrayOf(0xE07818, 0xF0B820, 0xC02830))
        row(d, 1, listOf(Kind.APART))
        row(d, 2, listOf(Kind.APART, Kind.OLD))
        row(d, 3, listOf(Kind.APART))
    }

    /**
     * نصب السيف الدمشقي: نصلة عالية بتنفتح لجناحين، وقوسين بينزلوا من طرفي الجناحين
     * ليلتقوا بقاعدة وحدة، والزجاج المعشّق بينهم.
     * كل سطر: الارتفاع، نصف العرض الخارجي، نصف عرض الزجاج (كنسبة من الطول). القياسات من صور النصب
     */
    private fun damascusSword(x: Float, z: Float) {
        val h = 30f
        val y0 = 0.9f
        val rows = floatArrayOf(
            0f, .032f, 0f, .03f, .032f, .004f, .06f, .035f, .01f, .1f, .046f, .023f,
            .147f, .075f, .05f, .175f, .106f, .082f, .195f, .138f, .116f, .21f, .168f, .147f,
            .223f, .19f, .166f, .235f, .166f, .147f, .25f, .142f, .12f, .27f, .116f, .095f,
            .29f, .098f, .078f, .336f, .071f, .052f, .4f, .05f, .031f, .46f, .043f, .022f,
            .535f, .037f, .014f, .725f, .027f, .008f, .915f, .016f, .004f, .97f, .009f, 0f,
            1f, .001f, 0f)
        val g = s(x, z)
        g.tube(x, 0f, z, 3.6f, 3.3f, y0, 0xE8DCC0, STONE, 24, 2f)
        g.frame(x, 0f, z, 35f)
        val cream = 0xF6EAD0
        val relief = 0.22f
        fun depth(t: Float) = h * (0.030f * (1 - t) + 0.005f)
        fun u(xx: Float) = xx / 0.40f + 0.5f
        fun tv(t: Float) = if (t <= 0.45f) 0.25f + (0.45f - t) / 0.42f * 0.75f else (1f - t) / 0.55f * 0.25f
        for (i in 0 until rows.size / 3 - 1) {
            val o = i * 3
            val ta = rows[o]; val tb = rows[o + 3]
            val ya = y0 + ta * h; val yb = y0 + tb * h
            val wa = rows[o + 1] * h; val wb = rows[o + 4] * h
            val ga = rows[o + 2] * h; val gb = rows[o + 5] * h
            val da = depth(ta); val db = depth(tb)
            val glass = ga > 0f || gb > 0f
            for (f in intArrayOf(1, -1)) {
                // f=1 الوجه الأمامي، -1 الخلفي (بنعكس x حتى يبقى الترتيب لبرّا)
                for (side in intArrayOf(-1, 1)) {
                    val l0 = if (side < 0) -wa else ga; val r0 = if (side < 0) -ga else wa
                    val l1 = if (side < 0) -wb else gb; val r1 = if (side < 0) -gb else wb
                    g.quad(floatArrayOf(f * l0, ya, f * da, f * r0, ya, f * da, f * r1, yb, f * db, f * l1, yb, f * db), cream, WHITE)
                }
                if (glass) {
                    val za = f * (da - relief); val zb = f * (db - relief)
                    g.quad(floatArrayOf(-f * ga, ya, za, f * ga, ya, za, f * gb, yb, zb, -f * gb, yb, zb), 0xFFFFFF, SWORD_GLASS, LIT_NIGHT or GLOSS,
                        floatArrayOf(u(-f * rows[o + 2]), tv(ta), u(f * rows[o + 2]), tv(ta), u(f * rows[o + 5]), tv(tb), u(-f * rows[o + 5]), tv(tb)))
                    // حواف البرواز حول الزجاج
                    val lo0 = if (f > 0) za else -da; val hi0 = if (f > 0) da else za
                    val lo1 = if (f > 0) zb else -db; val hi1 = if (f > 0) db else zb
                    g.quad(floatArrayOf(ga, ya, lo0, ga, ya, hi0, gb, yb, hi1, gb, yb, lo1), 0xE4D2AC, WHITE)
                    g.quad(floatArrayOf(-ga, ya, hi0, -ga, ya, lo0, -gb, yb, lo1, -gb, yb, hi1), 0xE4D2AC, WHITE)
                }
            }
            // سماكة النصب من الجوانب
            g.quad(floatArrayOf(wa, ya, da, wa, ya, -da, wb, yb, -db, wb, yb, db), cream, WHITE)
            g.quad(floatArrayOf(-wa, ya, -da, -wa, ya, da, -wb, yb, db, -wb, yb, -db), cream, WHITE)
        }
        g.frame(0f, 0f, 0f)
    }

    // ---------- ساحة الأمويين والسيف ----------
    private fun umayyadSquare() {
        val d = DISTRICTS[3]
        interior(d, SIDEWALK, 0xE8E0D4, 3f)
        val x = d.x
        val z = d.z
        fun disc(y: Float, r: Float, layer: Int, color: Int, tile: Float, flags: Int = 0) =
            s(x, z).tube(x, y - 0.01f, z, r, r, 0.01f, color, layer, 40, tile, flags)
        disc(0.05f, 27f, ASPHALT, 0xD8D8D8, 5f)
        disc(0.08f, 17f, GRASSGROUND, 0xFFFFFF, 6f)
        val g = s(x, z)
        g.tube(x, 0f, z, 11f, 11f, 0.7f, 0xF4ECDC, STONE_W, 40, 3f, cap = false)
        g.tube(x, 0f, z, 11.6f, 11.6f, 0.2f, 0xD8CCB4, STONE, 40, 3f)
        disc(0.55f, 10.9f, WHITE, 0x3CA8C0, 4f, WATER)
        damascusSword(x, z)
        block(x, z, 22.5f, 22.5f)
        // نوافير وكشافات
        for (i in 0 until 14) {
            val a = i * PI.toFloat() / 7
            for (k in 1..9) {
                val t = k / 10f
                val r = 9.6f - t * 4.2f
                g.ball(x + cos(a) * r, 0.6f + 4f * t * (1 - t) * 2.6f + t * 0.3f, z + sin(a) * r, 0.09f, 0.14f, 0.09f, 0xE8F8FF, seg = 5, rings = 3, flags = GLOWS)
            }
            g.ball(x + cos(a) * 12.6f, 0.25f, z + sin(a) * 12.6f, 0.25f, 0.2f, 0.25f, 0xFFD870, flags = LIT_NIGHT)
            val b = a + PI.toFloat() / 14
            tuft(x + cos(b) * 14f, z + sin(b) * 14f, 1f)
            s(x, z).ball(x + cos(b) * 15.6f, 0.2f, z + sin(b) * 15.6f, 0.7f, 0.35f, 0.7f, if (i % 2 == 0) 0xD03048 else 0xF0C030, WHITE, 7, 3, true)
        }
        // دار الأوبرا شمال الساحة
        val o = s(x, z - 35f).frame(x, 0f, z - 35f)
        o.box(0f, 5f, 0f, 36f, 10f, 9f, 0xF8F0E0, STONE_W, 4f)
        o.box(0f, 10.4f, 0f, 37f, 0.8f, 10f, 0xE0D4BC, STONE, 2f, faces = 63)
        o.box(0f, 12.5f, -1f, 14f, 3.6f, 7f, 0xF8F0E0, STONE_W, 4f)
        o.ball(0f, 14.3f, -1f, 6f, 3.2f, 3.4f, 0x98A8B0, METAL, 14, 5, true, GLOSS)
        for (i in -7..7) {
            o.tube(i * 2.4f, 0f, 5.2f, 0.28f, 0.24f, 6.4f, 0xFFF8EC, STONE_W, 8)
            if (i < 7) o.decal(i * 2.4f + 1.2f, 3.2f, 4.55f, 1.8f, 5.4f, WIN_ARCH, flags = NIGHT)
        }
        o.box(0f, 6.7f, 5f, 35f, 0.6f, 1.2f, 0xE0D4BC, STONE, 2f, faces = 63)
        block(x, z - 35f, 36f, 11f)
        // المكتبة جنوبها
        val lib = s(x, z + 35f).frame(x, 0f, z + 35f, 180f)
        lib.box(0f, 6f, 0f, 30f, 12f, 9f, 0xE8D4AC, STONE, 3f)
        lib.box(0f, 12.4f, 0f, 31f, 0.8f, 10f, 0xD0BC94, STONE, 2f, faces = 63)
        for (i in -5..5) for (f in 0..2) lib.decal(i * 2.6f, 2.4f + f * 3.6f, 4.55f, 1.5f, 2.6f, WIN_CURTAIN, flags = night())
        block(x, z + 35f, 30f, 9f)
        for (e in intArrayOf(-1, 1)) {
            var t = -36f
            while (t <= 36f) {
                if (abs(t) > 5f) { if ((t.toInt() / 9) % 2 == 0) palm(x + e * 33f, z + t) else cypress(x + e * 33f, z + t, 8f) }
                t += 9f
            }
            bench(x + e * 29f, z + 5f, 90f)
        }
    }

    // ---------- أبو رمانة ----------
    private fun rummaneh() {
        val d = DISTRICTS[0]
        interior(d, SIDEWALK, 0xF0E8E0, 3f)
        for (e in 0..3) row(d, e, listOf(Kind.ELEGANT, Kind.ELEGANT, Kind.APART))
        tiled(d.x - 26f, d.z - 26f, d.x + 26f, d.z + 26f, 0.05f, GRASSGROUND, 0xFFFFFF, 7f)
        tiled(d.x - 26f, d.z - 2f, d.x + 26f, d.z + 2f, 0.07f, COBBLE, 0xF8F0E4, 4f)
        tiled(d.x - 2f, d.z - 26f, d.x + 2f, d.z + 26f, 0.08f, COBBLE, 0xF8F0E4, 4f)
        val g = s(d.x, d.z)
        g.tube(d.x, 0f, d.z, 5f, 5f, 0.6f, 0xF0E4CC, STONE_W, 16, 3f, cap = false)
        g.tube(d.x, 0.45f, d.z, 4.8f, 4.8f, 0.01f, 0x50B0C0, seg = 16, flags = WATER)
        g.tube(d.x, 0f, d.z, 0.5f, 0.3f, 2.2f, 0xF0E4CC, STONE_W, 8)
        g.ball(d.x, 2.3f, d.z, 1.3f, 0.25f, 1.3f, 0xF0E4CC, STONE_W)
        block(d.x, d.z, 9f, 9f)
        for (i in 0 until 26) {
            val x = d.x + rand(-24f, 24f); val z = d.z + rand(-24f, 24f)
            if (abs(x - d.x) < 7f || abs(z - d.z) < 7f) continue
            if (i % 5 == 0) cypress(x, z) else tree(x, z, rand(0.85f, 1.3f))
        }
        repeat(130) {
            val x = d.x + rand(-25f, 25f); val z = d.z + rand(-25f, 25f)
            if (abs(x - d.x) > 3f && abs(z - d.z) > 3f) tuft(x, z, rand(0.4f, 0.9f))
        }
        for (e in intArrayOf(-1, 1)) { bench(d.x + e * 10f, d.z - 3f, 0f); bench(d.x + e * 10f, d.z + 3f, 180f) }
    }

    // ---------- جوبر المدمرة ----------
    private fun jobar() {
        val d = DISTRICTS[2]
        interior(d, SOIL, 0xD8C8B0, 5f)
        for (e in 0..3) row(d, e, listOf(Kind.RUIN, Kind.RUIN, Kind.RUIN, Kind.APART).let { if (e % 2 == 0) it else it.dropLast(1) })
        for (ix in intArrayOf(-1, 1)) for (iz in intArrayOf(-1, 1)) {
            building(Kind.RUIN, d.x + ix * 15f, d.z + iz * 15f, rand(9f, 12f), rand(8f, 10f), if (iz > 0) 180f else 0f)
        }
        repeat(34) {
            val x = d.x + rand(-29f, 29f); val z = d.z + rand(-29f, 29f)
            val r = rand(0.5f, 1.6f)
            if (abs(x - d.x) > 4f || abs(z - d.z) > 9f) rubble(s(x, z), x, z, r)
        }
        // سيارات محروقة
        for ((px, pz, yaw) in listOf(Triple(-6f, -20f, 40f), Triple(20f, 4f, 110f), Triple(-22f, 8f, 200f))) {
            val x = d.x + px; val z = d.z + pz
            val g = s(x, z).frame(x, -0.1f, z, yaw)
            Cars.body(g, if (px > 0) PICKUP else SEDAN, 0x3A2C24)
            block(x, z, 3.2f, 3.2f)
        }
        // شوادر وأعمدة مكسورة
        repeat(10) {
            val x = d.x + rand(-28f, 28f); val z = d.z + rand(-28f, 28f)
            val g = s(x, z)
            g.tube(x, 0f, z, 0.12f, 0.1f, rand(1.2f, 4f), 0x9A9488, CONCRETE, 6)
            tuft(x + 0.5f, z + 0.4f, 0.7f)
        }
        val k = c(d.x, d.z)
        k.quad(floatArrayOf(d.x - 6f, 2.4f, d.z + 24f, d.x - 1f, 1.8f, d.z + 25f, d.x - 1f, 2.6f, d.z + 21f, d.x - 6f, 3f, d.z + 20f), 0x3C6CA0, AWNING)
    }

    // ---------- باب توما ----------
    private fun babTouma() {
        val d = DISTRICTS[5]
        interior(d, COBBLE, 0xECE4D8, 4f)
        for (e in 0..3) row(d, e, listOf(Kind.OLD), depth = 10.5f)
        // البوابة الحجرية
        val x = d.x - 24f
        val z = d.z
        val g = s(x, z)
        for (e in intArrayOf(-1, 1)) {
            g.box(x, 4.5f, z + e * 6.2f, 4.5f, 9f, 5f, 0xF0DCB0, STONE, 2.6f)
            g.decal(x - 2.29f, 6f, z + e * 6.2f, 1f, 1.6f, WIN_ARCH, 3, flags = NIGHT)
            for (i in -1..1) { g.box(x - 1.8f, 9.4f, z + e * 6.2f + i * 1.7f, 0.8f, 0.8f, 0.9f, 0xF0DCB0, STONE, 1f); g.box(x + 1.8f, 9.4f, z + e * 6.2f + i * 1.7f, 0.8f, 0.8f, 0.9f, 0xF0DCB0, STONE, 1f) }
            block(x, z + e * 6.2f, 4.5f, 5f)
        }
        g.box(x, 6.9f, z, 3.6f, 2.6f, 7.4f, 0xF0DCB0, STONE, 2.6f, faces = 63)
        arch(x - 1.85f, z, 3.2f, 3.4f, 0.3f, true)
        arch(x + 1.85f, z, 3.2f, 3.4f, 0.3f, true)
        for (i in -2..2) g.box(x, 8.6f, z + i * 1.6f, 3.6f, 0.8f, 0.8f, 0xF0DCB0, STONE, 1f)
        // كنيسة وبرج الجرس
        val cx = d.x + 14f
        val cz = d.z - 13f
        val h = s(cx, cz)
        h.box(cx, 4f, cz, 11f, 8f, 16f, 0xF4E4C4, STONE, 3f)
        h.quad(floatArrayOf(cx - 6f, 8f, cz + 8.3f, cx, 11.5f, cz + 8.3f, cx, 11.5f, cz - 8.3f, cx - 6f, 8f, cz - 8.3f), 0xD07858, ROOF)
        h.quad(floatArrayOf(cx, 11.5f, cz + 8.3f, cx + 6f, 8f, cz + 8.3f, cx + 6f, 8f, cz - 8.3f, cx, 11.5f, cz - 8.3f), 0xD07858, ROOF)
        for (e in intArrayOf(-1, 1)) h.quad(floatArrayOf(cx - 5.5f * e, 8f, cz + 8f * e, cx + 5.5f * e, 8f, cz + 8f * e, cx + 0.01f * e, 11.2f, cz + 8f * e, cx - 0.01f * e, 11.2f, cz + 8f * e), 0xF4E4C4, STONE)
        for (i in -1..1) for (e in intArrayOf(-1, 1)) h.decal(cx + e * 5.54f, 4.2f, cz + i * 4.6f, 1.6f, 3.6f, WIN_ARCH, if (e > 0) 1 else 3, flags = NIGHT)
        h.decal(cx, 2.4f, cz + 8.04f, 2.6f, 4.6f, DOOR)
        h.box(cx - 7.6f, 7.5f, cz + 6f, 3.6f, 15f, 3.6f, 0xF4E4C4, STONE, 2.6f)
        for (e in intArrayOf(-1, 1)) h.decal(cx - 7.6f, 12.4f, cz + 6f + e * 1.84f, 1.6f, 2.6f, WIN_ARCH, if (e > 0) 0 else 2, flags = NIGHT)
        h.box(cx - 7.6f, 15.2f, cz + 6f, 4.2f, 0.4f, 4.2f, 0xD8C49C, STONE, 2f, faces = 63)
        h.tube(cx - 7.6f, 15.4f, cz + 6f, 2.2f, 0.05f, 3f, 0xD07858, ROOF, 4)
        h.box(cx - 7.6f, 19.2f, cz + 6f, 0.14f, 1.6f, 0.14f, 0xF0C040, flags = GLOSS)
        h.box(cx - 7.6f, 19.4f, cz + 6f, 0.8f, 0.14f, 0.14f, 0xF0C040, flags = GLOSS)
        block(cx, cz, 11f, 16f)
        block(cx - 7.6f, cz + 6f, 3.6f, 3.6f)
        // قهوة بطاولات
        for (i in 0..2) for (j in 0..1) {
            val tx = d.x + 4f + i * 4.2f; val tz = d.z + 12f + j * 4.5f
            val t = s(tx, tz)
            t.tube(tx, 0f, tz, 0.06f, 0.06f, 0.74f, 0x2A2C2E, seg = 6, cap = false)
            t.tube(tx, 0.74f, tz, 0.6f, 0.6f, 0.05f, 0xE8E0D0, STONE_W, 10)
            t.tube(tx, 0.79f, tz, 0.045f, 0.06f, 0.09f, 0xF0F0F0, seg = 7)
            for (e in intArrayOf(-1, 1)) {
                t.box(tx + e * 0.95f, 0.45f, tz, 0.45f, 0.07f, 0.45f, 0xC09060, WOOD, 1f, faces = 63)
                t.box(tx + e * 1.15f, 0.72f, tz, 0.06f, 0.55f, 0.42f, 0xC09060, WOOD, 1f, faces = 63)
                for (f in intArrayOf(-1, 1)) t.box(tx + e * 0.95f, 0.21f, tz + f * 0.18f, 0.4f, 0.42f, 0.05f, 0x6A4A30)
            }
            if ((i + j) % 2 == 0) {
                t.tube(tx, 0.74f, tz, 0.035f, 0.035f, 1.6f, 0x808890, seg = 5, cap = false)
                c(tx, tz).tube(tx, 2.1f, tz, 1.5f, 0.05f, 0.55f, 0xC05848, AWNING, 10, 1f)
            }
            block(tx, tz, 1.1f, 1.1f)
        }
        for (i in 0..3) cypress(d.x - 8f + i * 3f, d.z - 27f, 7f)
        tree(d.x - 14f, d.z + 18f); tree(d.x + 24f, d.z + 3f); tree(d.x - 6f, d.z - 12f, 0.9f)
    }

    // ---------- المزة ----------
    private fun mazzeh() {
        val d = DISTRICTS[6]
        interior(d, SIDEWALK, 0xDCDCDC, 4f)
        tiled(d.x - 43f, d.z - 5f, d.x + 43f, d.z + 5f, 0.05f, ASPHALT, 0xD8D8D8, 5f)
        for (e in intArrayOf(-1, 1)) for (f in intArrayOf(-1, 1)) {
            val x = d.x + e * 26f; val z = d.z + f * 25f
            val w = rand(13f, 17f); val dp = rand(12f, 15f)
            tower(s(x, z).frame(x, 0f, z, if (f < 0) 0f else 180f), c(x, z).frame(x, 0f, z, if (f < 0) 0f else 180f), w, dp, 8 + rnd.nextInt(7))
            block(x, z, w, dp)
        }
        for (f in intArrayOf(-1, 1)) building(Kind.APART, d.x, d.z + f * 33f, 14f, 11f, if (f < 0) 0f else 180f)
        for (i in -4..4) if (i != 0) { palm(d.x + i * 9f, d.z - 9f); palm(d.x + i * 9f, d.z + 9f) }
        val colors = intArrayOf(0x8E1018, 0xD9DCDF, 0x1C2C4C, 0x17181A, 0x5A6068)
        for (i in 0..5) {
            val x = d.x - 12f + i * 4.6f; val z = d.z - 17f
            Cars.parked(s(x, z), x, z, 0f, if (i % 3 == 0) SUV else SEDAN, colors[i % colors.size])
            block(x, z, 1.9f, 4.6f)
        }
    }

    // ---------- سوق الحميدية ----------
    private fun hamidiyah() {
        val d = DISTRICTS[7]
        interior(d, COBBLE, 0xE0D4C4, 4f)
        val z0 = d.z - 36f
        val unit = 5f
        for (i in 0 until 15) {
            val z = z0 + i * unit + unit / 2
            for (side in intArrayOf(-1, 1)) {
                val x = d.x + side * 10f
                val g = s(x, z).frame(x, 0f, z, if (side < 0) 90f else 270f)
                val color = pick(0xF0DCB4, 0xE8CCA0, 0xF4E8CC, 0xD8C8B0)
                g.box(0f, 4.6f, 0f, unit, 9.2f, 8f, color, pick(STONE, STONE, PLASTER), 3f)
                val shop = pick(SHOP_SPICE, SHOP_SWEET, SHOP_CLOTH, SHOP_JUICE, SHOP_BOOK, SHOP_SPICE, SHOP_CLOTH)
                g.decal(0f, 1.85f, 4.04f, 4.3f, 3.5f, shop, flags = NIGHT)
                for (e in intArrayOf(-1, 1)) g.decal(e * 1.15f, 5.9f, 4.04f, 1.5f, 2.3f, WIN_ARCH, flags = night())
                g.box(0f, 3.8f, 4.1f, unit, 0.22f, 0.22f, 0x7A5030, WOOD, 1f)
                g.box(-unit / 2 + 0.12f, 4.6f, 4.05f, 0.24f, 9.2f, 0.2f, 0xB89870, STONE, 1f)
                if (i % 2 == 0) c(x, z).frame(x, 0f, z, if (side < 0) 90f else 270f).decal(1.4f, 3.2f, 4.5f, 1.6f, 1.2f, LAUNDRY)
                if (i % 3 == 1) for (k in 0..2) g.ball(-1.5f + k * 1.5f, 0.3f, 4.6f, 0.34f, 0.3f, 0.34f, intArrayOf(0xD05020, 0xE0A020, 0x708830)[k], seg = 8, rings = 4)
                block(x, z, 8f, unit)
            }
            // السقف الحديدي المقوّس وفيه فتحات ضو
            val seg = 12
            for (k in 0 until seg) {
                val a = PI.toFloat() * k / seg; val b = PI.toFloat() * (k + 1) / seg
                val xa = d.x + cos(a) * 6.1f; val ya = 8.4f + sin(a) * 4.2f
                val xb = d.x + cos(b) * 6.1f; val yb = 8.4f + sin(b) * 4.2f
                val za = z - unit / 2; val zb = z + unit / 2
                val g = s(d.x, z)
                g.quad(floatArrayOf(xb, yb, zb, xa, ya, zb, xa, ya, za, xb, yb, za), 0x8A8078, METAL, 0, floatArrayOf(0f, k * 0.4f, 0f, k * 0.4f + 0.4f, 2f, k * 0.4f + 0.4f, 2f, k * 0.4f))
                g.quad(floatArrayOf(xa, ya, zb, xb, yb, zb, xb, yb, za, xa, ya, za), 0xB8B0A8, METAL, GLOSS, floatArrayOf(0f, k * 0.4f, 0f, k * 0.4f + 0.4f, 2f, k * 0.4f + 0.4f, 2f, k * 0.4f))
                repeat(2) {
                    val t = rand(0.2f, 0.8f); val zz = rand(za + 0.3f, zb - 0.3f)
                    val px = xa + (xb - xa) * t; val py = ya + (yb - ya) * t
                    val in0 = 0.985f
                    g.ball(d.x + (px - d.x) * in0, 8.4f + (py - 8.4f) * in0, zz, 0.07f, 0.07f, 0.07f, 0xFFF4D0, seg = 4, rings = 3, flags = GLOWS)
                }
            }
            if (i % 3 == 0) for (k in -4..4) s(d.x, z).ball(d.x + k * 1.2f, 7.6f - (16 - k * k) * 0.05f, z, 0.09f, 0.12f, 0.09f, pick(0xFFD070, 0xFF9060, 0xFFF0C0), seg = 5, rings = 3, flags = LIT_NIGHT)
        }
        // أعمدة المعبد والقوس المكسور عند مدخل السوق
        val z = d.z - 41f
        for (x in floatArrayOf(-8f, -5f, 5f, 8f)) column(d.x + x, z, 9f, 0.55f, 0xE8D4A8)
        val g = s(d.x, z)
        for (e in intArrayOf(-1, 1)) {
            g.box(d.x + e * 6.5f, 9.4f, z, 5f, 0.8f, 1.8f, 0xE8D4A8, STONE, 2f, faces = 63)
            g.box(d.x + e * 5.2f, 10.2f, z, 2.2f, 0.8f, 1.6f, 0xE8D4A8, STONE, 2f, faces = 63)
        }
        for (e in intArrayOf(-1, 1)) { // بيوت خلف السوق
            row(d, if (e < 0) 2 else 3, listOf(Kind.OLD, Kind.APART), line = 43f, depth = 10f)
        }
        row(d, 1, listOf(Kind.OLD))
        for (e in intArrayOf(-1, 1)) for (i in -2..2) stall(d.x + e * 22f, d.z + i * 11f, if (e < 0) 90f else 270f,
            pick(0xB05040, 0x407060, 0xC09030, 0x506098), intArrayOf(pick(0xD05020, 0x2080C0, 0xC02830), 0xE0A020, pick(0x708830, 0x804890)))
    }

    // ---------- الميدان ----------
    private fun midan() {
        val d = DISTRICTS[8]
        interior(d, SIDEWALK, 0xE8D8C4, 3f)
        for (e in 0..3) row(d, e, listOf(Kind.APART, Kind.OLD, Kind.OLD))
        val food = arrayOf(intArrayOf(0xA04820, 0x804020, 0xC07030), intArrayOf(0xE0B060, 0xC89040, 0xF0D090),
            intArrayOf(0xE07818, 0xF0B820, 0xC02830), intArrayOf(0x88A830, 0xD02830, 0xF0E0B0))
        for (i in -3..3) {
            val x = d.x + i * 7.5f
            stall(x, d.z - 7f, 0f, pick(0xC04838, 0x2F7058, 0xD89830, 0x3C609C), food[(i + 3) % 4])
            stall(x, d.z + 7f, 180f, pick(0xC04838, 0x2F7058, 0xD89830, 0x3C609C), food[(i + 5) % 4])
            val g = s(x, d.z)
            for (e in intArrayOf(-1, 1)) g.tube(x + 3.7f, 0f, d.z + e * 9f, 0.07f, 0.06f, 4.6f, 0x3A3C40, seg = 6)
            for (k in 0..11) {
                val t = k / 11f
                g.ball(x + 3.7f, 4.5f - 4 * t * (1 - t) * 0.9f, d.z - 9f + t * 18f, 0.09f, 0.12f, 0.09f, intArrayOf(0xFFD070, 0xFF7060, 0x80E0A0, 0x80C0FF)[(k + i + 3) % 4], seg = 5, rings = 3, flags = LIT_NIGHT)
            }
        }
        for (i in -2..2) {
            building(Kind.OLD, d.x + i * 12f, d.z - 22f, 9f, 8f, 0f)
            building(Kind.OLD, d.x + i * 12f, d.z + 22f, 9f, 8f, 180f)
        }
    }

    // ---------- المحيط: مدينة بعيدة وجبل قاسيون ----------
    private fun surroundings() {
        far.frame(0f, 0f, 0f)
        var x = -250f
        while (x <= 250f) {
            var z = -184f
            while (z <= 250f) {
                val out = max(abs(x), abs(z))
                if (out > 164f) {
                    val h = rand(5f, 16f)
                    val w = rand(7f, 12f)
                    val col = pick(0xF0E4CC, 0xE0CCAC, 0xD8D4CC, 0xF4E8D8, 0xD8B898)
                    far.box(x + rand(-2f, 2f), h / 2, z + rand(-2f, 2f), w, h, rand(7f, 11f), col,
                        pick(WIN_SHUTTER, WIN_CURTAIN, WIN_CURTAIN), 3f, NIGHT, 15)
                    far.floor(x, h + 0.02f, z, w, 9f, ROOF, col, 4f)
                }
                z += 15f
            }
            x += 14f
        }
        // جبل قاسيون شمال المدينة
        val nx = 56
        val nz = 18
        fun height(px: Float, pz: Float): Float {
            val t = ((-205f - pz) / 160f).coerceIn(0f, 1f)
            val rise = t * t * (3 - 2 * t)
            val ridge = 1f + 0.22f * sin(px * 0.021f) + 0.13f * sin(px * 0.057f + 1.7f) + 0.06f * sin(px * 0.16f + pz * 0.07f) + 0.04f * sin(pz * 0.19f + px * 0.05f)
            return rise * 96f * ridge * (1f - 0.4f * ((-pz - 320f) / 130f).coerceIn(0f, 1f))
        }
        val base = far.verts
        for (j in 0..nz) for (i in 0..nx) {
            val px = -420f + i * 840f / nx
            val pz = -205f - j * 250f / nz
            val h = height(px, pz)
            val ex = height(px + 4, pz) - height(px - 4, pz)
            val ez = height(px, pz + 4) - height(px, pz - 4)
            val l = sqrt(ex * ex + 64f + ez * ez)
            far.vert(px, h - 0.05f, pz, -ex / l, 8f / l, -ez / l, px / 34f, (pz - h) / 34f, if (h < 30f) 0xE8D4B4 else 0xF0DCC0, ROCK, 0)
        }
        for (j in 0 until nz) for (i in 0 until nx) {
            val a = base + j * (nx + 1) + i
            far.tri(a, a + 1, a + nx + 2); far.tri(a, a + nx + 2, a + nx + 1)
        }
        repeat(380) {
            val px = rand(-260f, 260f); val pz = rand(-262f, -208f)
            val h = height(px, pz)
            val s = rand(2.2f, 4.5f)
            far.box(px, h + s * 0.3f, pz, s, s, s, pick(0xF0E4CC, 0xE0CCAC, 0xD8B898, 0xC8D0D4), WIN_SHUTTER, s, NIGHT, 15)
            far.floor(px, h + s * 0.8f + 0.02f, pz, s, s, ROOF, 0xD8C8B0)
        }
        repeat(220) {
            val px = rand(-280f, 280f); val pz = rand(-330f, -222f)
            far.ball(px, height(px, pz) + 1f, pz, 0.6f, 0.6f, 0.6f, pick(0xFFC870, 0xFFF0C0, 0x90E0B0), seg = 4, rings = 2, flags = LIT_NIGHT)
        }
        for (i in -5..5) if (abs(i) > 0) {
            val px = i * 29f; val pz = -176f
            far.tube(px, 0f, pz, 0.3f, 0.2f, 2f, 0x7A6048, WOOD, 5)
            farCut.frame(0f, 0f, 0f)
            for (k in 0..1) farCut.card(px, 1f, pz, 4f, 9f, k * 90f, CYPRESS)
        }
        // حدود المدينة
        block(0f, -BOUND - 5f, 340f, 8f); block(0f, BOUND + 5f, 340f, 8f)
        block(-BOUND - 5f, 0f, 8f, 340f); block(BOUND + 5f, 0f, 8f, 340f)
    }
}
