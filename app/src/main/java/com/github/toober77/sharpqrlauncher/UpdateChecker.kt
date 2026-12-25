package com.github.toober77.sharpqrlauncher

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** GitHub 最新 release 的資訊。 */
data class ReleaseInfo(
    val tag: String,
    val notes: String,
    val apkUrl: String?,
    val apkSize: Long = -1L,
) {
    /** 顯示用版本號，例如 v1.1.0。 */
    val display: String get() = "v" + UpdateChecker.stripV(tag)
}

/**
 * 不打擾的 GitHub Releases 手動檢查更新。
 * 只由設定頁的「檢查更新」按鈕呼叫；啟動 QR 掃描的流程完全不會用到這裡。
 */
object UpdateChecker {
    const val LATEST_URL = "https://api.github.com/repos/toober77/SharpQRLauncher/releases/latest"
    const val USER_AGENT = "SharpQRLauncher"
    private const val TIMEOUT_MS = 10_000
    private const val MAX_REDIRECTS = 5

    fun stripV(s: String): String = s.trim().let { if (it.startsWith("v") || it.startsWith("V")) it.substring(1) else it }

    /** 解析成數字段；無法解析回傳 null。忽略 - 或 + 之後的後綴。 */
    fun parseVersion(s: String?): List<Long>? {
        if (s == null) return null
        val core = stripV(s).substringBefore('-').substringBefore('+').trim()
        if (core.isEmpty()) return null
        return core.split('.').map { p ->
            if (p.isEmpty() || !p.all { it.isDigit() }) return null
            p.toLongOrNull() ?: return null
        }
    }

    /** 數字語意比較：1.0.10 > 1.0.9；缺少的段視為 0（1.1 == 1.1.0）。任一方無法解析視為相等。 */
    fun compare(a: String?, b: String?): Int {
        val pa = parseVersion(a) ?: return 0
        val pb = parseVersion(b) ?: return 0
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0L }
            val y = pb.getOrElse(i) { 0L }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    fun isNewer(latest: String?, current: String?): Boolean =
        parseVersion(latest) != null && parseVersion(current) != null && compare(latest, current) > 0

    /** 解析 GitHub release JSON；格式不對回傳 null。APK 取 assets 中第一個 .apk。 */
    fun parseRelease(json: String): ReleaseInfo? = try {
        val o = JSONObject(json)
        val tag = o.optString("tag_name", "").trim().takeIf { it.isNotEmpty() && parseVersion(it) != null }
        if (tag == null) null else {
            val notes = if (o.isNull("body")) "" else o.optString("body", "").trim()
            var url: String? = null
            var size = -1L
            val assets = o.optJSONArray("assets")
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val u = a.optString("browser_download_url", "")
                val name = a.optString("name", "")
                if (!u.startsWith("https://")) continue
                if (name.endsWith(".apk", true) || u.substringBefore('?').endsWith(".apk", true)) {
                    url = u; size = a.optLong("size", -1L); break
                }
            }
            ReleaseInfo(tag, notes, url, size)
        }
    } catch (_: Exception) { null }

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val c = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc == null) throw IOException("redirect without location")
                current = URL(URL(current), loc).toString()
                if (!current.startsWith("https://")) throw IOException("non-https redirect")
            } else return c
        }
        throw IOException("too many redirects")
    }

    /** 查詢最新 release（背景執行緒呼叫）。失敗丟例外。 */
    fun fetchLatest(): ReleaseInfo {
        val c = open(LATEST_URL)
        try {
            c.setRequestProperty("Accept", "application/vnd.github+json")
            val code = c.responseCode
            if (code == 403 || code == 429) throw IOException("rate limited ($code)")
            if (code != 200) throw IOException("HTTP $code")
            val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseRelease(body) ?: throw IOException("bad release json")
        } finally { c.disconnect() }
    }

    /** 下載 APK 到 dest（背景執行緒呼叫）。progress 回報 0..100，總長度未知時回報 -1。 */
    fun download(url: String, dest: File, cancelled: () -> Boolean, progress: (Int) -> Unit) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".part")
        val c = open(url)
        try {
            val code = c.responseCode
            if (code != 200) throw IOException("HTTP $code")
            val total = c.contentLengthLong
            var done = 0L
            var last = -2
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        if (cancelled()) throw IOException("cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                        if (pct != last) { last = pct; progress(pct) }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("incomplete download")
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) throw IOException("rename failed")
        } finally {
            c.disconnect()
            if (tmp.exists()) tmp.delete()
        }
    }
}
