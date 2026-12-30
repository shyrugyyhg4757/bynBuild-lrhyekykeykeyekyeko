package com.sham.updates

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

const val GAME_PACKAGE = "com.sham.missions"

class Update(val code: Long, val name: String, val size: Long, val sha256: String, val notes: String, val tag: String)
class Published(val id: Long, val tag: String, val draft: Boolean, val downloads: Int)

/** خطأ رسالته جاهزة للعرض */
class Failure(message: String) : IOException(message)

fun megabytes(bytes: Long) = String.format("%.1f ميغا", bytes / 1048576.0)

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun copy(input: InputStream, output: OutputStream, start: Long, progress: (Long) -> Unit) {
    val buffer = ByteArray(65536)
    var done = start
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        output.write(buffer, 0, n)
        done += n
        progress(done)
    }
}

/** السيرفر هو صفحة Releases بمستودع GitHub عام: القراءة بلا تسجيل، والنشر بمفتاح المطوّر */
class Releases(
    private val repo: String,
    private val token: String = "",
    private val api: String = "https://api.github.com",
    private val web: String = "https://github.com",
    private val uploads: String = "https://uploads.github.com",
) {
    private fun open(url: String, method: String = "GET"): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent", "SyriaMissions")
        if (token.isNotEmpty() && !url.startsWith("$web/")) {
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/vnd.github+json")
        }
        return c
    }

    private fun check(c: HttpURLConnection): HttpURLConnection {
        val code = c.responseCode
        if (code < 300) return c
        val body = c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
        throw Failure(when {
            code == 401 -> "المفتاح غلط أو منتهي"
            code == 403 || code == 429 -> "GitHub رفض الطلب: تأكد من صلاحية المفتاح، أو جرّب بعد شوي"
            code == 404 -> "المستودع مو موجود، أو المفتاح ما إله صلاحية عليه"
            "empty" in body -> "المستودع فاضي: ضيف له ملف README من موقع GitHub"
            else -> "خطأ من السيرفر ($code)"
        })
    }

    private fun text(c: HttpURLConnection) = check(c).inputStream.bufferedReader().use { it.readText() }

    private fun send(url: String, method: String, body: JSONObject): JSONObject {
        val c = open(url, method)
        val bytes = body.toString().toByteArray()
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setFixedLengthStreamingMode(bytes.size)
        c.outputStream.use { it.write(bytes) }
        return JSONObject(text(c))
    }

    /** آخر نسخة منشورة، أو null إذا لسا ما انتشر شي */
    fun latest(): Update? {
        val c = open("$web/$repo/releases/latest/download/update.json")
        if (c.responseCode == 404) return null
        val j = JSONObject(text(c))
        return Update(j.getLong("code"), j.getString("name"), j.getLong("size"), j.getString("sha256"),
            j.optString("notes"), j.getString("tag"))
    }

    /** بيكمّل من وين وقف إذا انقطع النت */
    fun download(update: Update, folder: File, progress: (Long) -> Unit): File {
        val done = File(folder, "game-${update.code}.apk")
        if (done.exists() && sha256(done) == update.sha256) return done
        folder.listFiles()?.filter { it.name.startsWith("game-") && it.name != "game-${update.code}.part" }?.forEach { it.delete() }
        val part = File(folder, "game-${update.code}.part")
        if (part.length() > update.size) part.delete()
        if (part.length() < update.size) {
            var start = part.length()
            val c = open("$web/$repo/releases/download/${update.tag}/game.apk")
            if (start > 0) c.setRequestProperty("Range", "bytes=$start-")
            check(c)
            if (c.responseCode != 206) start = 0
            c.inputStream.use { input -> FileOutputStream(part, start > 0).use { copy(input, it, start, progress) } }
        }
        if (part.length() < update.size) throw Failure("انقطع التنزيل، كبّس مرة تانية ليكمّل")
        if (sha256(part) != update.sha256) {
            part.delete()
            throw Failure("الملف نزل ناقص أو خربان، جرّب مرة تانية")
        }
        if (!part.renameTo(done)) throw Failure("ما قدرت أحفظ الملف، تأكد من المساحة")
        return done
    }

    fun isPublic() = !JSONObject(text(open("$api/repos/$repo"))).getBoolean("private")

    fun list(): List<Published> {
        val all = JSONArray(text(open("$api/repos/$repo/releases?per_page=100")))
        return (0 until all.length()).map { i ->
            val r = all.getJSONObject(i)
            val assets = r.getJSONArray("assets")
            var downloads = 0
            for (k in 0 until assets.length()) {
                val a = assets.getJSONObject(k)
                if (a.getString("name") == "game.apk") downloads = a.getInt("download_count")
            }
            Published(r.getLong("id"), r.getString("tag_name"), r.getBoolean("draft"), downloads)
        }
    }

    fun delete(release: Published) {
        check(open("$api/repos/$repo/releases/${release.id}", "DELETE"))
        // الوسم ما بينحذف مع النسخة، وممكن ما يكون انعمل أصلًا
        open("$api/repos/$repo/git/refs/tags/${release.tag}", "DELETE").responseCode
    }

    private fun upload(release: Long, name: String, type: String, size: Long, body: () -> InputStream, progress: (Long) -> Unit) {
        val c = open("$uploads/repos/$repo/releases/$release/assets?name=$name", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", type)
        c.setFixedLengthStreamingMode(size)
        body().use { input -> c.outputStream.use { copy(input, it, 0, progress) } }
        check(c).inputStream.close()
    }

    /** بيرفع النسخة الجديدة، وبس تصير ظاهرة للناس بيحذف القديمة */
    fun publish(apk: File, code: Long, name: String, notes: String, progress: (Long) -> Unit) {
        val old = list()
        val newest = old.filter { !it.draft }.mapNotNull { it.tag.removePrefix("v").toLongOrNull() }.maxOrNull()
        if (newest != null && code <= newest) throw Failure("هالملف مو أحدث من المنشور. ابنِ نسخة جديدة")
        val tag = "v$code"
        val release = send("$api/repos/$repo/releases", "POST", JSONObject()
            .put("tag_name", tag).put("name", name).put("body", notes).put("draft", true)).getLong("id")
        try {
            val size = apk.length()
            upload(release, "game.apk", "application/vnd.android.package-archive", size, { apk.inputStream() }, progress)
            val info = JSONObject().put("code", code).put("name", name).put("size", size)
                .put("sha256", sha256(apk)).put("notes", notes).put("tag", tag).toString().toByteArray()
            upload(release, "update.json", "application/json", info.size.toLong(), { info.inputStream() }) {}
            send("$api/repos/$repo/releases/$release", "PATCH", JSONObject().put("draft", false).put("make_latest", "true"))
        } catch (e: Exception) {
            runCatching { delete(Published(release, tag, true, 0)) }
            throw e
        }
        for (r in old) runCatching { delete(r) }
    }
}
