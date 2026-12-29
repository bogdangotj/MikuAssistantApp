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

    /** Все релизы с APK и числовой версией (для списка «что нового»). */
    fun fetchReleases(token: String): Pair<List<Release>, String?> {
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
            if (code == 404) return emptyList<Release>() to "Релиз не найден. Если репозиторий приватный — впиши GitHub-токен для проверки обновлений."
            if (code == 401) return emptyList<Release>() to "GitHub не принял токен (код 401)."
            if (code == 403) {
                val body = try { conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty() } catch (_: Exception) { "" }
                val msg = try { JSONObject(body).optString("message") } catch (_: Exception) { "" }
                return emptyList<Release>() to if (msg.contains("rate limit", ignoreCase = true)) {
                    "GitHub временно ограничил число запросов (код 403)" + (if (token.isBlank()) ". Без токена лимит маленький — подожди час или впиши GitHub-токен." else ". Попробуй позже.")
                } else {
                    "GitHub отказал в доступе (код 403)" + (if (token.isBlank()) "." else ". Проверь GitHub-токен.")
                }
            }
            if (code != 200) return emptyList<Release>() to "GitHub ответил кодом $code."
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(body)
            val out = mutableListOf<Release>()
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
                out.add(Release(tag, url, o.optString("body", "")))
            }
            out.sortWith { a, b -> compareVersions(b.version, a.version) }
            out to null
        } catch (e: Exception) {
            emptyList<Release>() to ("Нет связи с GitHub: " + (e.message ?: "ошибка"))
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** Запасная проверка без API: редирект github.com/.../releases/latest не тратит лимит API. */
    private fun fetchLatestViaRedirect(): Release? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://github.com/$REPO/releases/latest").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "MikuAssistant")
            }
            if (conn.responseCode !in 300..399) return null
            val loc = conn.getHeaderField("Location") ?: return null
            val tag = loc.trimEnd('/').substringAfterLast('/')
            if (!VERSION_TAG.matches(tag)) return null
            val version = tag.removePrefix("v").removePrefix("V")
            Release(version, "https://github.com/$REPO/releases/download/$tag/MikuAssistant-$version.apk", "")
        } catch (_: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** Возвращает (последний релиз, текст ошибки). */
    fun fetchLatest(token: String): Pair<Release?, String?> {
        val (list, err) = fetchReleases(token)
        if (err != null) {
            // Лимит API или сети: пробуем обычную страницу последнего релиза.
            val rel = fetchLatestViaRedirect()
            if (rel != null) return rel to null
            return null to err
        }
        val best = list.firstOrNull() ?: return null to "Не найдено релиза с APK и версией вида 1.0.3."
        return best to null
    }

    /** Лог изменений: версия из запроса или, если не указана, последний релиз. */
    fun changelog(token: String, query: String): Pair<String?, String?> {
        val (list, err) = fetchReleases(token)
        if (err != null) return null to err
        if (list.isEmpty()) return null to "На GitHub пока нет релизов с версией."
        val ver = Regex("(\\d+(?:\\.\\d+)+)").find(query)?.groupValues?.get(1)
        val rel = if (ver != null) {
            list.firstOrNull { compareVersions(it.version, ver) == 0 }
                ?: return null to "Версия $ver не найдена. Доступны: " + list.joinToString(", ") { it.version }
        } else list.first()
        val body = rel.notes.trim().ifBlank { "Для этой версии нет описания изменений." }
        return "Версия ${rel.version}:\n$body" to null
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

    /** Скачать APK в dest. onProgress(скачано байт, всего байт; всего может быть 0). null — успех, иначе текст ошибки. */
    fun download(token: String, url: String, dest: File, onProgress: ((Long, Long) -> Unit)? = null): String? {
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
            val total = conn?.contentLengthLong?.let { if (it > 0) it else 0L } ?: 0L
            var done = 0L
            var lastCall = 0L
            inp.use { i ->
                dest.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (onProgress != null && (now - lastCall > 150 || (total > 0 && done >= total))) {
                            lastCall = now
                            try { onProgress(done, total) } catch (_: Throwable) {}
                        }
                    }
                }
            }
            if (dest.length() < 100000) return "Скачанный файл слишком маленький."
            null
        } catch (e: Exception) {
            "Ошибка скачивания: " + (e.message ?: "ошибка")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}
