package com.sham.missions

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30 as G
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

const val BONES = 53
const val MODELS = 14

// أرقام الحركات داخل ملفات anim
const val IDLE = 0
const val WALK = 1
const val RUN = 2
const val SIT = 3
const val CROUCH = 4
const val TALK = 5

private const val STRIDE = 44
private const val HEAD_BONE = 6

fun isFemaleModel(m: Int) = m in 4..7 || m >= 12

class Avatar(val parents: IntArray, val trans: FloatArray, val inverse: FloatArray) {
    val vaos = IntArray(3) // الجسم، الرأس، الشعر
    val counts = IntArray(3)
    val color = IntArray(3)
    val normal = IntArray(3)

    /** ارتفاع العينين بوقفة الأساس */
    val eyeY = inverse.let {
        val o = HEAD_BONE * 12
        -(it[o + 1] * it[o + 3] + it[o + 5] * it[o + 7] + it[o + 9] * it[o + 11]) + 0.09f
    }
}

private class Clip(val frames: Int, val speed: Float, val root: FloatArray, val quats: ShortArray) {
    /** طول الخطوة الكاملة بالمتر */
    val stride = speed * (frames - 1) / 30f
}

/** طلب رسم شخص: مصفوفات العظام جاهزة بإحداثيات العالم */
class Body {
    val palette = FloatArray(BONES * 12)
    var model = 0
    var armsOnly = false
    /** موقع كف اليد اليمين بالعالم */
    val hand = FloatArray(3)
}

/** شخصيات وحركات Microsoft Rocketbox (رخصة MIT)، محوّلة بالملف tools/build_chars.py */
object Humans {
    lateinit var avatars: Array<Avatar>
    private lateinit var anims: Array<Array<Clip>>
    private val global = FloatArray(BONES * 12)
    private val local = FloatArray(12)
    private val tmp = FloatArray(12)
    private val rootM = FloatArray(12)
    private val qa = FloatArray(4)
    private val qb = FloatArray(4)
    private val ra = FloatArray(3)
    private val rb = FloatArray(3)

    fun load(assets: AssetManager, step: (Float) -> Unit) {
        anims = arrayOf(anim(assets, "chars/anim_m.bin"), anim(assets, "chars/anim_f.bin"))
        avatars = Array(MODELS) { avatar(assets, it).also { _ -> step((it + 1f) / MODELS) } }
    }

    fun stride(model: Int, clip: Int) = anims[if (isFemaleModel(model)) 1 else 0][clip].stride.coerceAtLeast(0.5f)

    private fun read(assets: AssetManager, name: String) =
        ByteBuffer.wrap(assets.open(name).use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)

    private fun anim(assets: AssetManager, name: String): Array<Clip> {
        val b = read(assets, name)
        val clips = b.getInt()
        val bones = b.getInt()
        return Array(clips) {
            val frames = b.getInt()
            val speed = b.getFloat()
            val root = FloatArray(frames * 3)
            val quats = ShortArray(frames * bones * 4)
            for (f in 0 until frames) {
                for (i in 0..2) root[f * 3 + i] = b.getFloat()
                for (i in 0 until bones * 4) quats[f * bones * 4 + i] = b.getShort()
            }
            Clip(frames, speed, root, quats)
        }
    }

    private fun avatar(assets: AssetManager, index: Int): Avatar {
        val b = read(assets, "chars/$index.bin")
        val bytes = b.array()
        val n = b.getInt()
        val parents = IntArray(n) { b.getInt() }
        val trans = FloatArray(n * 3) { b.getFloat() }
        b.position(b.position() + n * 16)
        val av = Avatar(parents, trans, FloatArray(n * 12) { b.getFloat() })
        for (s in 0..2) {
            val verts = b.getInt()
            val indices = b.getInt()
            av.counts[s] = indices
            if (indices == 0) { b.position(b.position() + verts * STRIDE); continue }
            val vao = IntArray(1)
            val buf = IntArray(2)
            G.glGenVertexArrays(1, vao, 0)
            G.glBindVertexArray(vao[0])
            G.glGenBuffers(2, buf, 0)
            upload(G.GL_ARRAY_BUFFER, buf[0], bytes, b.position(), verts * STRIDE)
            b.position(b.position() + verts * STRIDE)
            upload(G.GL_ELEMENT_ARRAY_BUFFER, buf[1], bytes, b.position(), indices * 2)
            b.position(b.position() + indices * 2)
            attrib(0, 3, G.GL_FLOAT, false, 0)
            attrib(1, 3, G.GL_FLOAT, false, 12)
            attrib(2, 2, G.GL_FLOAT, false, 24)
            attrib(3, 4, G.GL_UNSIGNED_BYTE, false, 32)
            attrib(4, 4, G.GL_UNSIGNED_BYTE, true, 36)
            attrib(5, 1, G.GL_UNSIGNED_BYTE, true, 40)
            G.glBindVertexArray(0)
            av.vaos[s] = vao[0]
        }
        // الشخصيات اللي ما بتنلعب (من 8 وطالع) بصور أصغر لتوفير الذاكرة
        val half = if (index >= 8) 2 else 1
        for ((s, part) in listOf("body", "head").withIndex()) {
            av.color[s] = texture(assets, "chars/${index}_$part.jpg", half, Bitmap.Config.RGB_565)
            av.normal[s] = texture(assets, "chars/${index}_${part}_n.jpg", half, Bitmap.Config.ARGB_8888)
        }
        av.color[2] = texture(assets, "chars/${index}_hair.png", 1, Bitmap.Config.ARGB_8888)
        av.normal[2] = av.normal[1]
        return av
    }

    private fun upload(target: Int, id: Int, bytes: ByteArray, from: Int, size: Int) {
        val d = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        d.put(bytes, from, size)
        d.position(0)
        G.glBindBuffer(target, id)
        G.glBufferData(target, size, d, G.GL_STATIC_DRAW)
    }

    private fun attrib(i: Int, n: Int, type: Int, normalized: Boolean, offset: Int) {
        G.glEnableVertexAttribArray(i)
        G.glVertexAttribPointer(i, n, type, normalized, STRIDE, offset)
    }

    private fun texture(assets: AssetManager, name: String, sample: Int, config: Bitmap.Config): Int {
        val options = BitmapFactory.Options().apply { inPreferredConfig = config; inSampleSize = sample; inPremultiplied = false }
        val bitmap = assets.open(name).use { BitmapFactory.decodeStream(it, null, options) } ?: throw RuntimeException(name)
        val id = IntArray(1)
        G.glGenTextures(1, id, 0)
        G.glBindTexture(G.GL_TEXTURE_2D, id[0])
        GLUtils.texImage2D(G.GL_TEXTURE_2D, 0, bitmap, 0)
        G.glGenerateMipmap(G.GL_TEXTURE_2D)
        G.glTexParameteri(G.GL_TEXTURE_2D, G.GL_TEXTURE_MIN_FILTER, G.GL_LINEAR_MIPMAP_LINEAR)
        G.glTexParameteri(G.GL_TEXTURE_2D, G.GL_TEXTURE_MAG_FILTER, G.GL_LINEAR)
        bitmap.recycle()
        return id[0]
    }

    /** يقرأ دوران عظمة وموقع الجذر من حركة بلحظة معيّنة. للمشي والركض t = نسبة الخطوة، ولغيرها ثواني */
    private fun sample(clip: Clip, t: Float, bone: Int, q: FloatArray, root: FloatArray) {
        val span = clip.frames - 1
        var f = if (clip.speed > 0f) (t - floor(t)) * span else (t * 30f) % span
        if (f < 0f) f += span
        val i = f.toInt().coerceIn(0, span - 1)
        val k = f - i
        val a = (i * BONES + bone) * 4
        val b = a + BONES * 4
        for (j in 0..3) q[j] = (clip.quats[a + j] * (1 - k) + clip.quats[b + j] * k) / 32767f
        if (bone == 0) for (j in 0..2) root[j] = clip.root[i * 3 + j] * (1 - k) + clip.root[i * 3 + 3 + j] * k
    }

    /** r = a × b لمصفوفتين 3×4 */
    private fun mul(a: FloatArray, ao: Int, b: FloatArray, bo: Int, r: FloatArray, ro: Int) {
        for (row in 0..2) {
            val x = a[ao + row * 4]; val y = a[ao + row * 4 + 1]; val z = a[ao + row * 4 + 2]
            for (col in 0..3) r[ro + row * 4 + col] = x * b[bo + col] + y * b[bo + 4 + col] + z * b[bo + 8 + col]
            r[ro + row * 4 + 3] += a[ao + row * 4 + 3]
        }
    }

    /** يدوّر العظمة (وما تحتها) حول محور X للجسم، عند مفصلها */
    private fun bend(i: Int, degrees: Float) {
        val o = i * 12
        val rad = Math.toRadians(degrees.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        for (col in 0..2) {
            val y = global[o + 4 + col]
            val z = global[o + 8 + col]
            global[o + 4 + col] = c * y - s * z
            global[o + 8 + col] = s * y + c * z
        }
    }

    /**
     * يحسب وضعية الجسم: مزج بين حركتين (a ثم b بنسبة blend)، و[root] مصفوفة 4×4 لمكان الشخص.
     * arm و fore لرفع الذراعين بالمنظور الأول.
     */
    fun pose(body: Body, a: Int, ta: Float, b: Int, tb: Float, blend: Float, root: FloatArray,
             arm: Float = 0f, fore: Float = 0f, rightOnly: Boolean = false) {
        val av = avatars[body.model]
        val set = anims[if (isFemaleModel(body.model)) 1 else 0]
        val scale = av.trans[1] / set[IDLE].root[1]
        for (row in 0..2) for (col in 0..3) rootM[row * 4 + col] = root[col * 4 + row]
        for (i in 0 until BONES) {
            sample(set[a], ta, i, qa, ra)
            if (blend > 0.001f) {
                sample(set[b], tb, i, qb, rb)
                val dot = qa[0] * qb[0] + qa[1] * qb[1] + qa[2] * qb[2] + qa[3] * qb[3]
                val sign = if (dot < 0f) -1f else 1f
                for (j in 0..3) qa[j] += (qb[j] * sign - qa[j]) * blend
                if (i == 0) for (j in 0..2) ra[j] += (rb[j] - ra[j]) * blend
            }
            val len = sqrt(qa[0] * qa[0] + qa[1] * qa[1] + qa[2] * qa[2] + qa[3] * qa[3])
            val x = qa[0] / len; val y = qa[1] / len; val z = qa[2] / len; val w = qa[3] / len
            local[0] = 1 - 2 * (y * y + z * z); local[1] = 2 * (x * y - z * w); local[2] = 2 * (x * z + y * w)
            local[4] = 2 * (x * y + z * w); local[5] = 1 - 2 * (x * x + z * z); local[6] = 2 * (y * z - x * w)
            local[8] = 2 * (x * z - y * w); local[9] = 2 * (y * z + x * w); local[10] = 1 - 2 * (x * x + y * y)
            for (j in 0..2) local[j * 4 + 3] = if (i == 0) ra[j] * scale else av.trans[i * 3 + j]
            val parent = av.parents[i]
            if (parent < 0) local.copyInto(global, i * 12) else mul(global, parent * 12, local, 0, global, i * 12)
            if (arm != 0f && ((i == 8 && !rightOnly) || i == 27)) bend(i, arm)
            if (fore != 0f && ((i == 9 && !rightOnly) || i == 28)) bend(i, fore)
        }
        val h = 29 * 12
        for (row in 0..2) body.hand[row] = rootM[row * 4] * global[h + 3] + rootM[row * 4 + 1] * global[h + 7] +
            rootM[row * 4 + 2] * global[h + 11] + rootM[row * 4 + 3]
        for (i in 0 until BONES) {
            mul(global, i * 12, av.inverse, i * 12, tmp, 0)
            mul(rootM, 0, tmp, 0, body.palette, i * 12)
        }
    }
}
