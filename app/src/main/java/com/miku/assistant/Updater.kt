package com.miku.assistant

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Проверка обновлений на GitHub и скачивание APK последнего релиза. */
object Updater {
    const val REPO = "bogdangotj/MikuAssistantApp"
    private const val API = "https://api.github.com/repos/$REPO/releases?per_page=15"
    private val VERSION_TAG = Regex("^[vV]?\\d+(\\.\\d+)*$")

    data class Release(val version: String, val apkUrl: String, val notes: String)

    fun currentVersion(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "1.0"
    } catch (_: Exception) { "1.0" }

    /** Возвращает (последний релиз, текст ошибки). */
    fun fetchLatest(token: String): Pair<Release?, String?> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "MikuAssistant")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer ${token.trim()}")
            }
            val code = conn.responseCode
            if (code == 404) return null to "Релиз не найден. Если репозиторий приватный — впиши GitHub-токен для проверки обновлений."
            if (code == 401 || code == 403) return null to "GitHub не принял токен (код $code)."
            if (code != 200) return null to "GitHub ответил кодом $code."
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(body)
            var best: Release? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("draft") || o.optBoolean("prerelease")) continue
                val rawTag = o.optString("tag_name").trim()
                // Берём только релизы с числовой версией (v1.0.3), пропускаем служебные теги вроде build-4.
                if (!VERSION_TAG.matches(rawTag)) continue
                val tag = rawTag.removePrefix("v").removePrefix("V")
                var url = ""
                val assets = o.optJSONArray("assets")
                if (assets != null) for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                        url = a.optString("browser_download_url")
                        break
                    }
                }
                if (url.isBlank()) continue
                val cand = Release(tag, url, o.optString("body", ""))
                if (best == null || compareVersions(cand.version, best.version) > 0) best = cand
            }
            if (best == null) return null to "Не найдено релиза с APK и версией вида 1.0.3."
            best to null
        } catch (e: Exception) {
            null to ("Нет связи с GitHub: " + (e.message ?: "ошибка"))
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** Сравнение версий по числам: 1.0.10 новее 1.0.2. 0 — версии равны. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(s: String) = Regex("\\d+").findAll(s).map { it.value.toIntOrNull() ?: 0 }.toList()
        val pa = parts(a)
        val pb = parts(b)
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** Строго новее: равные версии не считаются обновлением. */
    fun isNewer(remote: String, current: String): Boolean {
        val r = remote.trim().removePrefix("v").removePrefix("V")
        val c = current.trim().removePrefix("v").removePrefix("V")
        if (r.equals(c, ignoreCase = true)) return false
        return compareVersions(r, c) > 0
    }

    /** Скачать APK в dest. Возвращает null при успехе, иначе текст ошибки. */
    fun download(token: String, url: String, dest: File): String? {
        var conn: HttpURLConnection? = null
        return try {
            dest.parentFile?.mkdirs()
            var current = url
            var hops = 0
            var response: java.io.InputStream? = null
            while (hops < 5) {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "MikuAssistant")
                    if (token.isNotBlank() && current.startsWith("https://api.github.com")) {
                        setRequestProperty("Accept", "application/octet-stream")
                        setRequestProperty("Authorization", "Bearer ${token.trim()}")
                    }
                }
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = conn.getHeaderField("Location")
                    if (loc.isNullOrBlank()) return "GitHub не дал ссылку на скачивание."
                    current = if (loc.startsWith("http")) loc else URL(URL(current), loc).toString()
                    hops++
                    continue
                }
                if (code != 200) return "Не удалось скачать APK (код $code)."
                response = conn.inputStream
                break
            }
            val inp = response ?: return "Не удалось скачать APK."
            inp.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            if (dest.length() < 100000) return "Скачанный файл слишком маленький."
            null
        } catch (e: Exception) {
            "Ошибка скачивания: " + (e.message ?: "ошибка")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}
