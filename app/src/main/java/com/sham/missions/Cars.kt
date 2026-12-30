package com.sham.missions

import kotlin.math.*

const val SEDAN = 0
const val TAXI = 1
const val SUV = 2
const val PICKUP = 3
const val VAN = 4
const val CLASSIC = 5
const val CAR_TYPES = 6

private const val GLASS_COLOR = 0x0A1118
private const val CHROME = 0xC9CED4

/** هياكل سيارات ثلاثية الأبعاد بمقاطع ناعمة. المقدمة باتجاه +z */
object Cars {
    const val WHEEL_R = 0.39f
    fun axle(type: Int) = if (type == VAN) 1.6f else 1.45f
    fun half(type: Int) = if (type == SUV || type == VAN) 0.98f else 0.93f

    // الهيكل السفلي: z، الأسفل، خط الخصر
    private fun lower(type: Int): Array<FloatArray> = when (type) {
        SUV -> arrayOf(s(-2.32f, .5f, 1.1f), s(-2.24f, .4f, 1.18f), s(1.15f, .4f, 1.16f), s(2.12f, .42f, 1.04f), s(2.3f, .5f, .92f))
        PICKUP -> arrayOf(s(-2.55f, .52f, 1.1f), s(-2.45f, .44f, 1.12f), s(1.1f, .42f, 1.12f), s(2.12f, .44f, 1.02f), s(2.32f, .52f, .9f))
        VAN -> arrayOf(s(-2.45f, .52f, 1.2f), s(-2.37f, .4f, 1.24f), s(2.05f, .4f, 1.2f), s(2.36f, .42f, 1.0f), s(2.45f, .52f, .86f))
        CLASSIC -> arrayOf(s(-2.35f, .48f, .96f), s(-2.27f, .38f, 1.04f), s(.72f, .34f, 1.03f), s(2.25f, .36f, .98f), s(2.34f, .46f, .9f))
        else -> arrayOf(s(-2.32f, .48f, .94f), s(-2.22f, .36f, 1.06f), s(-1.45f, .32f, 1.07f), s(.98f, .32f, 1.0f), s(1.9f, .34f, .9f), s(2.24f, .38f, .82f), s(2.32f, .48f, .72f))
    }

    // القمرة: أسفل الزجاج الأمامي، أول السقف، آخر السقف، أسفل الزجاج الخلفي، ارتفاع السقف
    private fun cabin(type: Int) = when (type) {
        SUV -> floatArrayOf(1.12f, .55f, -1.95f, -2.2f, 1.9f)
        PICKUP -> floatArrayOf(1.12f, .55f, -.5f, -.6f, 1.82f)
        VAN -> floatArrayOf(2.08f, 1.45f, -2.32f, -2.4f, 2.2f)
        CLASSIC -> floatArrayOf(.72f, .38f, -.9f, -1.18f, 1.54f)
        else -> floatArrayOf(.98f, .24f, -.74f, -1.45f, 1.5f)
    }

    private fun s(z: Float, b: Float, belt: Float) = floatArrayOf(z, b, belt)

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** ارتفاع الأسفل وخط الخصر عند z */
    private fun at(c: Array<FloatArray>, z: Float): FloatArray {
        var k = 0
        while (k < c.size - 2 && z > c[k + 1][0]) k++
        val t = ((z - c[k][0]) / (c[k + 1][0] - c[k][0])).coerceIn(0f, 1f)
        return floatArrayOf(lerp(c[k][1], c[k + 1][1], t), lerp(c[k][2], c[k + 1][2], t))
    }

    fun body(g: Geo, type: Int, color: Int) {
        val ctrl = lower(type)
        val axle = axle(type)
        val hw = half(type)
        val back = ctrl.first()[0]
        val front = ctrl.last()[0]
        fun width(z: Float): Float { val e = abs(z) / (front + 0.15f); return hw * (1f - 0.13f * e * e * e * e) }
        val zs = ArrayList<Float>()
        ctrl.forEach { zs.add(it[0]) }
        for (side in intArrayOf(-1, 1)) for (k in -5..5) zs.add(side * axle + k * 0.09f)
        zs.sort()
        val z = zs.filterIndexed { i, v -> (i == 0 || v - zs[i - 1] > 0.015f) && v >= back && v <= front }
        // مقطع العرض: نسبة العرض والارتفاع، بحواف حادة متل صاج السيارة
        val sections = z.map { v ->
            val h = at(ctrl, v)
            var bottom = h[0]
            for (w in floatArrayOf(-axle, axle)) {
                val d = v - w
                if (abs(d) < 0.46f) bottom = max(bottom, WHEEL_R + sqrt(0.46f * 0.46f - d * d))
            }
            val top = max(h[1], bottom + 0.1f)
            val w = width(v)
            floatArrayOf(0f, bottom, w * 0.9f, bottom, w, min(bottom + 0.12f, top - 0.04f), w, max(top - 0.14f, bottom + 0.06f), w * 0.93f, top, 0f, top + 0.035f)
        }
        for (i in 0 until z.size - 1) for (p in 0 until 5) {
            val a = sections[i]; val b = sections[i + 1]
            val c = if (p == 0) 0x0D0D0E else color
            val f = if (p == 0) 0 else GLOSS
            fun q(e: FloatArray, k: Int, side: Int, zz: Float) = floatArrayOf(e[k * 2] * side, e[k * 2 + 1], zz)
            g.quad(q(a, p, 1, z[i]) + q(a, p + 1, 1, z[i]) + q(b, p + 1, 1, z[i + 1]) + q(b, p, 1, z[i + 1]), c, WHITE, f)
            g.quad(q(a, p, -1, z[i]) + q(b, p, -1, z[i + 1]) + q(b, p + 1, -1, z[i + 1]) + q(a, p + 1, -1, z[i]), c, WHITE, f)
        }
        for ((end, dir) in listOf(0 to -1f, z.size - 1 to 1f)) {
            val e = sections[end]
            val m = g.vert(0f, (e[1] + e[11]) / 2, z[end], 0f, 0f, dir, 0.5f, 0.5f, color, WHITE, GLOSS)
            for (side in intArrayOf(-1, 1)) for (p in 0 until 5) {
                val a = g.vert(e[p * 2] * side, e[p * 2 + 1], z[end], 0f, 0f, dir, 0.5f, 0.5f, color, WHITE, GLOSS)
                val b = g.vert(e[p * 2 + 2] * side, e[p * 2 + 3], z[end], 0f, 0f, dir, 0.5f, 0.5f, color, WHITE, GLOSS)
                if (side * dir > 0) g.tri(m, a, b) else g.tri(m, b, a)
            }
        }
        greenhouse(g, type, color, ctrl, hw)
        details(g, type, color, ctrl, hw, axle)
    }

    /** القمرة: زجاج غامق وفوقه العواميد والسقف بلون السيارة */
    private fun greenhouse(g: Geo, type: Int, color: Int, ctrl: Array<FloatArray>, hw: Float) {
        val (zc, zf, zr, zb, roof) = cabin(type)
        val yc = at(ctrl, zc)[1] + 0.02f
        val yb = at(ctrl, zb)[1] + 0.02f
        val wb = hw * 0.91f
        val wt = hw * (if (type == VAN || type == SUV) 0.83f else 0.73f)
        // زجاج أمامي وخلفي
        g.quad(floatArrayOf(-wb, yc, zc, wb, yc, zc, wt, roof, zf, -wt, roof, zf), GLASS_COLOR, WHITE, GLOSS)
        g.quad(floatArrayOf(wb, yb, zb, -wb, yb, zb, -wt, roof, zr, wt, roof, zr), GLASS_COLOR, WHITE, GLOSS)
        for (side in intArrayOf(-1, 1)) {
            // u من قدام لورا، و v من خط الخصر للسقف
            fun pt(u: Float, v: Float, out: Float): FloatArray {
                val x = lerp(wb, wt, v) + out
                val y = lerp(lerp(yc, yb, u), roof, v)
                val zz = lerp(lerp(zc, zb, u), lerp(zf, zr, u), v)
                return floatArrayOf(x * side, y, zz)
            }
            fun panel(u0: Float, u1: Float, v0: Float, v1: Float, c: Int, out: Float = 0.012f) {
                val a = pt(u0, v0, out); val b = pt(u1, v0, out); val d = pt(u1, v1, out); val e = pt(u0, v1, out)
                g.quad(if (side > 0) a + b + d + e else b + a + e + d, c, WHITE, GLOSS)
            }
            panel(0f, 1f, 0f, 1f, GLASS_COLOR, 0f)
            panel(0f, 0.045f, 0f, 1f, color)
            panel(0f, 1f, 0.9f, 1f, color, 0.015f)
            panel(0f, 1f, 0f, 0.055f, 0x0C0C0D, 0.018f)
            when (type) {
                VAN -> { panel(0.24f, 1f, 0f, 1f, color, 0.02f); panel(0.32f, 0.58f, 0.3f, 0.84f, GLASS_COLOR, 0.028f); panel(0.63f, 0.9f, 0.3f, 0.84f, GLASS_COLOR, 0.028f) }
                SUV -> { panel(0.32f, 0.37f, 0f, 1f, color, 0.02f); panel(0.65f, 0.69f, 0f, 1f, color, 0.02f); panel(0.93f, 1f, 0f, 1f, color, 0.02f) }
                PICKUP -> panel(0.9f, 1f, 0f, 1f, color, 0.02f)
                else -> { panel(0.45f, 0.5f, 0f, 1f, 0x0E0E10, 0.02f); panel(0.82f, 1f, 0f, 1f, color, 0.02f) }
            }
            // إطار جانبي للزجاج الأمامي
            val x0 = wb * side; val x1 = wt * side
            val a = floatArrayOf(x0, yc + 0.012f, zc + 0.008f); val b = floatArrayOf(x0 - 0.06f * side, yc + 0.012f, zc + 0.008f)
            val d = floatArrayOf(x1 - 0.06f * side, roof + 0.012f, zf + 0.008f); val e = floatArrayOf(x1, roof + 0.012f, zf + 0.008f)
            g.quad(if (side > 0) b + a + e + d else a + b + d + e, color, WHITE, GLOSS)
        }
        // السقف، مقبّب شوي
        val crown = roof + 0.055f
        g.quad(floatArrayOf(-wt, roof, zf, 0f, crown, zf - 0.05f, 0f, crown, zr + 0.05f, -wt, roof, zr), color, WHITE, GLOSS)
        g.quad(floatArrayOf(0f, crown, zf - 0.05f, wt, roof, zf, wt, roof, zr, 0f, crown, zr + 0.05f), color, WHITE, GLOSS)
        g.box(0f, roof - 0.015f, zf, wt * 2, 0.06f, 0.1f, color, flags = GLOSS)
        g.box(0f, roof - 0.015f, zr, wt * 2, 0.06f, 0.1f, color, flags = GLOSS)
        // مسّاحات
        for (x in floatArrayOf(-0.35f, 0.25f)) g.box(x, yc + 0.035f, zc - 0.02f, 0.45f, 0.018f, 0.03f, 0x08080A)
    }

    private fun details(g: Geo, type: Int, color: Int, ctrl: Array<FloatArray>, hw: Float, axle: Float) {
        val back = ctrl.first()[0]
        val front = ctrl.last()[0]
        val c = cabin(type)
        val nose = front + 0.012f
        val tail = back - 0.012f
        val noseTop = ctrl.last()[2]
        val tailTop = ctrl.first()[2]
        // الأضوية الأمامية: بيت أسود وعدسة
        for (side in intArrayOf(-1, 1)) {
            val x = side * hw * 0.6f
            g.box(x, noseTop - 0.07f, nose, 0.42f, 0.15f, 0.04f, 0x0C0C0E, flags = GLOSS)
            g.box(x + side * 0.05f, noseTop - 0.07f, nose + 0.024f, 0.27f, 0.1f, 0.012f, 0xEAF4FF, flags = LIT_NIGHT or GLOSS)
            g.box(x - side * 0.14f, noseTop - 0.07f, nose + 0.024f, 0.08f, 0.09f, 0.012f, 0xF0A020, flags = GLOSS)
            // الخلفية
            g.box(x, tailTop - 0.11f, tail, 0.46f, 0.17f, 0.04f, 0x6A0608, flags = GLOSS)
            g.box(x + side * 0.06f, tailTop - 0.11f, tail - 0.024f, 0.3f, 0.11f, 0.012f, 0xE01818, flags = LIT_NIGHT or GLOSS)
            g.box(x - side * 0.15f, tailTop - 0.11f, tail - 0.024f, 0.09f, 0.1f, 0.012f, 0xF4F4F4, flags = GLOSS)
            // المرايا
            val mz = c[0] - 0.12f
            val my = at(ctrl, mz)[1] + 0.1f
            g.box(side * (hw + 0.02f), my - 0.03f, mz, 0.1f, 0.04f, 0.05f, 0x101012)
            g.box(side * (hw + 0.12f), my + 0.02f, mz, 0.15f, 0.13f, 0.1f, color, flags = GLOSS)
            g.box(side * (hw + 0.12f), my + 0.02f, mz - 0.053f, 0.12f, 0.09f, 0.008f, 0x9FB4C4, flags = GLOSS)
            // خطوط الأبواب ومسكاتها
            val seams = if (type == PICKUP) floatArrayOf(c[0] - 0.08f, c[2]) else floatArrayOf(c[0] - 0.08f, (c[1] + c[2]) / 2, c[2] - 0.12f)
            for ((k, sz) in seams.withIndex()) {
                val h = at(ctrl, sz)
                val low = max(h[0] + 0.12f, if (abs(abs(sz) - axle) < 0.47f) 0.88f else 0f)
                g.box(side * (hw * (1f - 0.13f * (abs(sz) / (front + 0.15f)).pow(4)) + 0.002f), (low + h[1] - 0.12f) / 2, sz, 0.006f, h[1] - 0.12f - low, 0.014f, 0x050506)
                if (k > 0) g.box(side * (hw + 0.008f), h[1] - 0.2f, sz + 0.18f, 0.022f, 0.035f, 0.17f, CHROME, flags = GLOSS)
            }
            // عتبة سفلية وإطار أقواس العجلات
            g.box(side * hw * 0.985f, at(ctrl, 0f)[0] + 0.06f, 0f, 0.05f, 0.13f, axle * 2 - 1.0f, 0x111113, flags = GLOSS)
            for (wz in floatArrayOf(-axle, axle)) {
                val x = side * (hw * (1f - 0.13f * (axle / (front + 0.15f)).pow(4)) + 0.008f)
                for (k in 0 until 10) {
                    fun p(r: Float, i: Int): FloatArray {
                        val a = PI.toFloat() * (0.04f + 0.92f * i / 10f)
                        return floatArrayOf(x, WHEEL_R + r * sin(a), wz + r * cos(a))
                    }
                    val a = p(0.45f, k); val b = p(0.52f, k); val d = p(0.52f, k + 1); val e = p(0.45f, k + 1)
                    g.quad(if (side > 0) a + b + d + e else a + e + d + b, 0x141416, WHITE, 0)
                }
                g.box(side * (hw - 0.34f), 0.52f, wz, 0.34f, 0.5f, 0.86f, 0x060606)
            }
        }
        // الشبك
        val gy = noseTop - 0.09f
        g.box(0f, gy, nose, 0.55f, 0.17f, 0.035f, CHROME, flags = GLOSS)
        g.box(0f, gy, nose + 0.012f, 0.5f, 0.13f, 0.03f, 0x08080A)
        for (k in -1..1) g.box(0f, gy + k * 0.038f, nose + 0.03f, 0.48f, 0.011f, 0.008f, CHROME, flags = GLOSS)
        // الصدامات ولوحات الأرقام
        val fy = ctrl.last()[1] + 0.05f
        val by = ctrl.first()[1] + 0.07f
        g.box(0f, fy, front - 0.02f, hw * 1.78f, 0.19f, 0.13f, 0x151618, flags = GLOSS)
        g.box(0f, by, back + 0.02f, hw * 1.8f, 0.19f, 0.13f, 0x151618, flags = GLOSS)
        g.box(0f, fy - 0.05f, front + 0.047f, 0.7f, 0.06f, 0.01f, 0x050506)
        for (side in intArrayOf(-1, 1)) g.box(side * hw * 0.62f, fy, front + 0.05f, 0.17f, 0.07f, 0.012f, 0xFFF2C8, flags = LIT_NIGHT or GLOSS)
        g.box(0f, fy + 0.03f, front + 0.055f, 0.44f, 0.1f, 0.012f, 0xF2F2F2)
        g.box(0f, tailTop - 0.13f, tail - 0.02f, 0.46f, 0.12f, 0.012f, 0xF2F2F2)
        g.box(hw * 0.55f, by - 0.11f, back + 0.02f, 0.11f, 0.08f, 0.14f, CHROME, flags = GLOSS)
        when (type) {
            TAXI -> {
                g.box(0f, c[4] + 0.14f, -0.2f, 0.52f, 0.17f, 0.22f, 0xFFD028, flags = LIT_NIGHT or GLOSS)
                for (side in intArrayOf(-1, 1)) for (k in -6..6) if (k % 2 == 0) g.box(side * (hw + 0.006f), 0.72f, k * 0.15f, 0.008f, 0.08f, 0.15f, 0x101010)
            }
            PICKUP -> {
                for (side in intArrayOf(-1, 1)) g.box(side * (hw - 0.06f), 1.24f, -1.55f, 0.09f, 0.24f, 1.85f, color, flags = GLOSS)
                g.box(0f, 1.24f, -2.45f, hw * 1.85f, 0.24f, 0.09f, color, flags = GLOSS)
                for (k in 0..2) g.box(-0.4f + k * 0.4f, 1.3f, -1.4f - (k % 2) * 0.4f, 0.36f, 0.36f, 0.42f, 0xA47A48, WOOD, 1f)
            }
            SUV, VAN -> for (side in intArrayOf(-1, 1)) g.box(side * 0.55f, c[4] + 0.08f, -0.5f, 0.05f, 0.05f, 1.7f, 0x202022, flags = GLOSS)
            CLASSIC -> {
                g.box(0f, noseTop - 0.09f, front + 0.03f, 0.75f, 0.2f, 0.03f, CHROME, flags = GLOSS)
                for (k in -3..3) g.box(k * 0.1f, noseTop - 0.09f, front + 0.048f, 0.025f, 0.17f, 0.008f, 0x101012)
                for (side in intArrayOf(-1, 1)) g.box(side * (hw + 0.006f), 0.8f, 0f, 0.012f, 0.035f, 4.2f, CHROME, flags = GLOSS)
            }
        }
    }

    /** عجلة حول المحور x، وجهها الخارجي باتجاه +x */
    fun wheel(g: Geo) {
        val seg = 18
        fun revolve(profile: FloatArray, color: Int, flags: Int) {
            val rows = profile.size / 2
            val base = g.verts
            for (r in 0 until rows) {
                val a = max(r - 1, 0); val b = min(r + 1, rows - 1)
                val dx = profile[b * 2] - profile[a * 2]; val dr = profile[b * 2 + 1] - profile[a * 2 + 1]
                val l = sqrt(dx * dx + dr * dr).coerceAtLeast(1e-6f)
                for (k in 0..seg) {
                    val t = k * 2 * PI.toFloat() / seg
                    val c = cos(t); val s = sin(t)
                    g.vert(profile[r * 2], c * profile[r * 2 + 1], s * profile[r * 2 + 1], -dr / l, c * dx / l, s * dx / l, 0.5f, 0.5f, color, WHITE, flags)
                }
            }
            for (r in 0 until rows - 1) for (k in 0 until seg) {
                val a = base + r * (seg + 1) + k
                val b = a + seg + 1
                g.tri(a, b + 1, b); g.tri(a, a + 1, b + 1)
            }
        }
        revolve(floatArrayOf(-0.11f, 0.22f, -0.135f, 0.33f, -0.1f, WHEEL_R, 0.1f, WHEEL_R, 0.135f, 0.33f, 0.11f, 0.245f), 0x121214, 0)
        revolve(floatArrayOf(0.1f, 0.25f, 0.125f, 0.24f, 0.07f, 0.215f, 0.035f, 0.19f, 0.035f, 0.001f), 0x8E959C, GLOSS)
        for (k in 0 until 5) {
            val a = k * 2 * PI.toFloat() / 5
            val c = cos(a); val s = sin(a)
            fun p(r: Float, t: Float) = floatArrayOf(c * r - s * t, s * r + c * t)
            val q = arrayOf(p(0.04f, -0.035f), p(0.23f, -0.022f), p(0.23f, 0.022f), p(0.04f, 0.035f))
            val ids = IntArray(4) { g.vert(0.11f, q[it][0], q[it][1], 1f, 0f, 0f, 0.5f, 0.5f, CHROME, WHITE, GLOSS) }
            g.tri(ids[0], ids[1], ids[2]); g.tri(ids[0], ids[2], ids[3])
        }
        g.ball(0.115f, 0f, 0f, 0.03f, 0.065f, 0.065f, 0x3A3F45, flags = GLOSS, seg = 8, rings = 5)
    }

    /** سيارة كاملة ثابتة (مركونة) داخل المخزن [g] */
    fun parked(g: Geo, x: Float, z: Float, yaw: Float, type: Int, color: Int) {
        g.frame(x, 0f, z, yaw)
        body(g, type, color)
        val a = yaw * PI.toFloat() / 180
        val axle = axle(type)
        val hw = half(type) - 0.14f
        for (side in intArrayOf(-1, 1)) for (end in intArrayOf(-1, 1)) {
            val lx = side * hw; val lz = end * axle
            g.frame(x + lx * cos(a) + lz * sin(a), WHEEL_R, z - lx * sin(a) + lz * cos(a), yaw + if (side < 0) 180f else 0f)
            wheel(g)
        }
    }
}
