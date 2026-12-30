package com.sham.missions

import kotlin.math.*

// طبقات الخامات (نفس أسماء ملفات assets/tex)
const val WHITE = 0
const val STONE = 1
const val STONE_W = 2
const val ABLAQ = 3
const val PLASTER = 4
const val PLASTER_OLD = 5
const val BRICK = 6
const val CONCRETE = 7
const val ASPHALT = 8
const val SIDEWALK = 9
const val MARBLE = 10
const val COBBLE = 11
const val SOIL = 12
const val GRASSGROUND = 13
const val METAL = 14
const val WOOD = 15
const val ROOF = 16
const val RUBBLE = 17
const val AWNING = 18
const val GLASSWALL = 19
const val MOSAIC = 20
const val ROCK = 21
const val WIN_SHUTTER = 22
const val WIN_CURTAIN = 23
const val WIN_ARCH = 24
const val WIN_GRILL = 25
const val WIN_BROKEN = 26
const val DOOR = 27
const val SHOP_SPICE = 28
const val SHOP_SWEET = 29
const val SHOP_CLOTH = 30
const val SHOP_JUICE = 31
const val SHOP_BOOK = 32
const val SHOP_CLOSED = 33
const val RAILING = 34
const val LEAVES = 35
const val CYPRESS = 36
const val MASHRABIYA = 37
const val LAUNDRY = 38
const val CLOUD = 39
const val BLOB = 40
const val SIGN_SALE = 41
const val TUFT = 42
const val STEEL = 43
const val SWORD_GLASS = 44
const val LAYERS = 45

// خصائص الرأس
const val GLOWS = 1     // يضيء دائمًا (مصابيح، علامات)
const val GLOSS = 2     // يعكس السما (دهان، زجاج، معدن)
const val WATER = 4
const val NIGHT = 8     // شباك يضيء بالليل حسب شفافية الخامة
const val LIT_NIGHT = 16 // يضيء بالليل فقط

private const val STRIDE = 8

/** يجمّع المثلثات بمخزن واحد. الإحداثيات محلية حسب [frame] */
class Geo {
    var v = IntArray(STRIDE * 256)
    var verts = 0
    var i = IntArray(512)
    var indices = 0
    val min = floatArrayOf(1e9f, 1e9f, 1e9f)
    val max = floatArrayOf(-1e9f, -1e9f, -1e9f)
    private var ox = 0f
    private var oy = 0f
    private var oz = 0f
    private var c = 1f
    private var s = 0f

    fun frame(x: Float, y: Float, z: Float, yawDeg: Float = 0f): Geo {
        ox = x; oy = y; oz = z
        val a = yawDeg * PI.toFloat() / 180
        c = cos(a); s = sin(a)
        return this
    }

    private fun byte(f: Float) = (f * 127).toInt().coerceIn(-127, 127) and 255

    fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, w: Float, color: Int, layer: Int, flags: Int): Int {
        if ((verts + 1) * STRIDE > v.size) v = v.copyOf(v.size * 2)
        val px = ox + x * c + z * s
        val py = oy + y
        val pz = oz - x * s + z * c
        var o = verts * STRIDE
        v[o++] = px.toRawBits(); v[o++] = py.toRawBits(); v[o++] = pz.toRawBits()
        v[o++] = byte(nx * c + nz * s) or (byte(ny) shl 8) or (byte(-nx * s + nz * c) shl 16)
        v[o++] = u.toRawBits(); v[o++] = w.toRawBits()
        // اللون محفوظ بترتيب RGBA
        v[o++] = (color shr 16 and 255) or (color and 0xFF00) or ((color and 255) shl 16) or (255 shl 24)
        v[o] = layer or (flags shl 8)
        if (px < min[0]) min[0] = px; if (py < min[1]) min[1] = py; if (pz < min[2]) min[2] = pz
        if (px > max[0]) max[0] = px; if (py > max[1]) max[1] = py; if (pz > max[2]) max[2] = pz
        return verts++
    }

    fun tri(a: Int, b: Int, d: Int) {
        if (indices + 3 > i.size) i = i.copyOf(i.size * 2)
        i[indices++] = a; i[indices++] = b; i[indices++] = d
    }

    /** رباعي حر، النقاط عكس عقارب الساعة كما تُرى من الخارج، و uv لكل نقطة */
    fun quad(p: FloatArray, color: Int, layer: Int, flags: Int = 0, uv: FloatArray = UNIT) {
        // من القطرين، حتى يبقى الناظم صح لو انطبقت نقطتين (رباعي صار مثلث)
        val ux = p[6] - p[0]; val uy = p[7] - p[1]; val uz = p[8] - p[2]
        val wx = p[9] - p[3]; val wy = p[10] - p[4]; val wz = p[11] - p[5]
        var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
        val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        nx /= l; ny /= l; nz /= l
        val base = verts
        for (k in 0..3) vert(p[k * 3], p[k * 3 + 1], p[k * 3 + 2], nx, ny, nz, uv[k * 2], uv[k * 2 + 1], color, layer, flags)
        tri(base, base + 1, base + 2); tri(base, base + 2, base + 3)
    }

    /**
     * صندوق مركزه (x,y,z). الخامة بتتكرر كل [tile] متر.
     * [faces]: 1 أمام(+z)، 2 خلف، 4 يمين(+x)، 8 شمال، 16 فوق، 32 تحت
     */
    fun box(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, color: Int, layer: Int = WHITE,
            tile: Float = 3f, flags: Int = 0, faces: Int = 31) {
        val x0 = x - w / 2; val x1 = x + w / 2
        val y0 = y - h / 2; val y1 = y + h / 2
        val z0 = z - d / 2; val z1 = z + d / 2
        fun face(p: FloatArray, a: Float, b: Float, e: Float, f: Float) =
            quad(p, color, layer, flags, floatArrayOf(a / tile, f / tile, b / tile, f / tile, b / tile, e / tile, a / tile, e / tile))
        if (faces and 1 != 0) face(floatArrayOf(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1), x0, x1, -y1, -y0)
        if (faces and 2 != 0) face(floatArrayOf(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0), -x1, -x0, -y1, -y0)
        if (faces and 4 != 0) face(floatArrayOf(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1), -z1, -z0, -y1, -y0)
        if (faces and 8 != 0) face(floatArrayOf(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0), z0, z1, -y1, -y0)
        if (faces and 16 != 0) face(floatArrayOf(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0), x0, x1, z0, z1)
        if (faces and 32 != 0) face(floatArrayOf(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1), x0, x1, z0, z1)
    }

    /**
     * صورة مسطحة (شباك، باب، لافتة) مركزها (x,y,z).
     * [dir]: 0 تواجه +z، 1 تواجه +x، 2 تواجه -z، 3 تواجه -x
     */
    fun decal(x: Float, y: Float, z: Float, w: Float, h: Float, layer: Int, dir: Int = 0, color: Int = 0xFFFFFF,
              flags: Int = 0, ru: Float = 1f, rv: Float = 1f) {
        val rx = when (dir) { 0 -> 1f; 2 -> -1f; else -> 0f } * w / 2
        val rz = when (dir) { 1 -> -1f; 3 -> 1f; else -> 0f } * w / 2
        quad(floatArrayOf(x - rx, y - h / 2, z - rz, x + rx, y - h / 2, z + rz, x + rx, y + h / 2, z + rz, x - rx, y + h / 2, z - rz),
            color, layer, flags, floatArrayOf(0f, rv, ru, rv, ru, 0f, 0f, 0f))
    }

    /** صورة أفقية على الأرض أو سطح */
    fun floor(x: Float, y: Float, z: Float, w: Float, d: Float, layer: Int, color: Int = 0xFFFFFF, tile: Float = 0f, flags: Int = 0) {
        val x0 = x - w / 2; val x1 = x + w / 2; val z0 = z - d / 2; val z1 = z + d / 2
        val uv = if (tile > 0f) floatArrayOf(x0 / tile, z1 / tile, x1 / tile, z1 / tile, x1 / tile, z0 / tile, x0 / tile, z0 / tile) else UNIT
        quad(floatArrayOf(x0, y, z1, x1, y, z1, x1, y, z0, x0, y, z0), color, layer, flags, uv)
    }

    /** أسطوانة أو مخروط قاعدتها عند y */
    fun tube(x: Float, y: Float, z: Float, r0: Float, r1: Float, h: Float, color: Int, layer: Int = WHITE, seg: Int = 10,
             tile: Float = 3f, flags: Int = 0, cap: Boolean = true) {
        val base = verts
        val slope = (r0 - r1) / h
        val around = max(1f, floor(2 * PI.toFloat() * max(r0, r1) / tile + 0.5f))
        for (k in 0..seg) {
            val a = k * 2 * PI.toFloat() / seg
            val cx = cos(a); val cz = sin(a)
            vert(x + cx * r0, y, z + cz * r0, cx, slope, cz, k * around / seg, 0f, color, layer, flags)
            vert(x + cx * r1, y + h, z + cz * r1, cx, slope, cz, k * around / seg, -h / tile, color, layer, flags)
        }
        for (k in 0 until seg) {
            val a = base + k * 2
            tri(a, a + 1, a + 3); tri(a, a + 3, a + 2)
        }
        if (cap && r1 > 0.02f) {
            val m = vert(x, y + h, z, 0f, 1f, 0f, 0.5f, 0.5f, color, layer, flags)
            val first = verts
            for (k in 0..seg) {
                val a = k * 2 * PI.toFloat() / seg
                vert(x + cos(a) * r1, y + h, z + sin(a) * r1, 0f, 1f, 0f, 0.5f + cos(a) * r1 / tile, 0.5f + sin(a) * r1 / tile, color, layer, flags)
            }
            for (k in 0 until seg) tri(m, first + k + 1, first + k)
        }
    }

    /** كرة أو قبة (half) مركزها (x,y,z) */
    fun ball(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, color: Int, layer: Int = WHITE,
             seg: Int = 10, rings: Int = 6, half: Boolean = false, flags: Int = 0) {
        val base = verts
        for (j in 0..rings) {
            val t = if (half) j.toFloat() / rings * PI.toFloat() / 2 else (j.toFloat() / rings - 0.5f) * PI.toFloat()
            val cy = sin(t); val cr = cos(t)
            for (k in 0..seg) {
                val a = k * 2 * PI.toFloat() / seg
                val nx = cos(a) * cr; val nz = sin(a) * cr
                vert(x + nx * rx, y + cy * ry, z + nz * rz, nx / rx, cy / ry, nz / rz, k * 3f / seg, -j.toFloat() / rings, color, layer, flags)
            }
        }
        for (j in 0 until rings) for (k in 0 until seg) {
            val a = base + j * (seg + 1) + k
            val b = a + seg + 1
            tri(a, b, b + 1); tri(a, b + 1, a + 1)
        }
    }

    /** بطاقة عمودية شفافة (أشجار، عشب) قاعدتها عند y */
    fun card(x: Float, y: Float, z: Float, w: Float, h: Float, deg: Float, layer: Int, color: Int = 0xFFFFFF) {
        val a = deg * PI.toFloat() / 180
        val rx = cos(a) * w / 2; val rz = -sin(a) * w / 2
        quad(floatArrayOf(x - rx, y, z - rz, x + rx, y, z + rz, x + rx, y + h, z + rz, x - rx, y + h, z - rz),
            color, layer, 0, floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f))
    }

    companion object {
        val UNIT = floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f)
    }
}
