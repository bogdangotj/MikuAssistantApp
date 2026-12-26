package com.miku.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Файловые операции через Shizuku (uid 2000) или root:
 * список, просмотр, запись/правка, переименование, удаление, создание папки, zip/unzip, скачивание из интернета.
 * Вызывать из фонового потока. Параметры — JSON в setup: {"op":"...", "path":"...", ...}.
 */
object FileManager {
    private const val READ_LIMIT = 20000
    private const val MAX_FILE_BYTES = 300L * 1024 * 1024
    private const val MAX_UNPACK_BYTES = 500L * 1024 * 1024
    private const val MAX_ENTRIES = 2000
    private const val MAX_DOWNLOAD_BYTES = 500L * 1024 * 1024

    data class Result(val ok: Boolean, val text: String)

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun validPath(p: String): Boolean {
        if (p.isBlank() || !p.startsWith("/") || p.contains("\n") || p.contains("\u0000") || p.length > 400) return false
        return p.split("/").none { it == ".." }
    }

    /** Пути, которые нельзя удалять целиком. */
    private fun dangerousToDelete(p: String): Boolean {
        val n = p.trimEnd('/')
        val bad = setOf(
            "", "/sdcard", "/storage", "/storage/emulated", "/storage/emulated/0", "/sdcard/Download",
            "/system", "/system/bin", "/system/etc", "/system/app", "/data", "/data/data", "/data/local",
            "/data/local/tmp", "/data/user", "/data/user/0", "/vendor", "/proc", "/sys", "/root", "/etc", "/mnt", "/sbin"
        )
        if (n in bad) return true
        // Корневые папки /system, /data, /vendor ... удалять нельзя.
        val parts = n.split("/").filter { it.isNotEmpty() }
        if (parts.size <= 1) return true
        if (parts.size == 2 && parts[0] in setOf("system", "data", "vendor", "sdcard", "storage")) return true
        return false
    }

    private fun mode(prefs: PrefsManager): String? = when {
        prefs.rootEnabled && RootShell.available() -> "root"
        ShizukuShell.ready() && ShizukuShell.hasPermission() -> "shizuku"
        else -> null
    }

    private fun start(m: String, script: String): Process? = try {
        if (m == "root") ProcessBuilder("su", "-c", script).start()
        else ShizukuShell.startProcess(script)
    } catch (_: Throwable) { null }

    private fun waitExit(p: Process, sec: Long): Boolean {
        val deadline = System.currentTimeMillis() + sec * 1000
        while (true) {
            try {
                p.exitValue()
                return true
            } catch (_: IllegalThreadStateException) {
            } catch (e: IllegalArgumentException) {
                if (e.message?.contains("hasn") != true) return false
            } catch (_: Throwable) {
                return false
            }
            if (System.currentTimeMillis() >= deadline) return false
            try { Thread.sleep(40) } catch (_: InterruptedException) { return false }
        }
    }

    /** Выполнить короткую команду и вернуть (успех, вывод). */
    private fun sh(m: String, cmd: String, timeoutSec: Long = 40): Result {
        val p = start(m, cmd) ?: return Result(false, "Нет доступа к shell")
        try { p.outputStream.close() } catch (_: Throwable) {}
        var out = ""
        var err = ""
        val t1 = Thread { try { out = p.inputStream.bufferedReader().readText() } catch (_: Throwable) {} }
        val t2 = Thread { try { err = p.errorStream.bufferedReader().readText() } catch (_: Throwable) {} }
        t1.start(); t2.start()
        val done = waitExit(p, timeoutSec)
        if (!done) { try { p.destroy() } catch (_: Throwable) {} }
        t1.join(1500); t2.join(1500)
        val code = if (done) try { p.exitValue() } catch (_: Throwable) { -1 } else -1
        val text = (out + (if (err.isNotBlank()) (if (out.isNotBlank()) "\n" else "") + err else "")).trim()
        return Result(done && code == 0, text)
    }

    /** Скачать файл с телефона в локальный файл cache (до maxBytes). */
    private fun pull(m: String, path: String, dest: File, maxBytes: Long): Result {
        val p = start(m, "cat ${q(path)}") ?: return Result(false, "Нет доступа к shell")
        try { p.outputStream.close() } catch (_: Throwable) {}
        var err = ""
        val t2 = Thread { try { err = p.errorStream.bufferedReader().readText() } catch (_: Throwable) {} }
        t2.start()
        var total = 0L
        try {
            p.inputStream.use { inp ->
                dest.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        val room = maxBytes - total
                        if (room <= 0) break
                        val w = minOf(n.toLong(), room).toInt()
                        o.write(buf, 0, w)
                        total += w
                        if (w < n) break
                    }
                }
            }
        } catch (e: Exception) {
            try { p.destroy() } catch (_: Throwable) {}
            return Result(false, "Ошибка чтения файла: ${e.message ?: "ошибка"}")
        }
        waitExit(p, 2)
        try { p.destroy() } catch (_: Throwable) {}
        t2.join(1000)
        val e = err.trim()
        if (total == 0L && e.isNotBlank()) return Result(false, "Не удалось прочитать $path: ${e.lines().last().take(200)}")
        return Result(true, "")
    }

    /** Записать локальный файл на телефон по пути path. */
    private fun push(m: String, path: String, src: File): Result {
        if (!validPath(path)) return Result(false, "Неверный путь: $path")
        val dir = path.substringBeforeLast('/', "/").ifBlank { "/" }
        val p = start(m, "mkdir -p ${q(dir)} && cat > ${q(path)}") ?: return Result(false, "Нет доступа к shell")
        var err = ""
        var out = ""
        val t2 = Thread { try { err = p.errorStream.bufferedReader().readText() } catch (_: Throwable) {} }
        t2.start()
        try {
            src.inputStream().use { inp -> p.outputStream.use { o -> inp.copyTo(o, 64 * 1024) } }
        } catch (e: Exception) {
            try { p.destroy() } catch (_: Throwable) {}
            return Result(false, "Ошибка записи: ${e.message ?: "ошибка"}")
        }
        try { out = p.inputStream.bufferedReader().readText() } catch (_: Throwable) {}
        val done = waitExit(p, 120)
        t2.join(1500)
        val code = if (done) try { p.exitValue() } catch (_: Throwable) { -1 } else -1
        if (!done || code != 0) {
            val msg = (err.trim().ifBlank { out.trim() }).lines().lastOrNull()?.take(200) ?: "команда не выполнена"
            return Result(false, "Не удалось записать $path: $msg")
        }
        return Result(true, "")
    }

    private fun localTemp(ctx: Context, name: String): File = File(ctx.cacheDir, name).also { if (it.exists()) it.delete() }

    private fun fmtSize(b: Long): String = when {
        b >= 1048576L -> String.format(java.util.Locale.US, "%.1f МБ", b / 1048576.0)
        b >= 1024L -> "${b / 1024} КБ"
        else -> "$b Б"
    }

    fun run(ctx: Context, prefs: PrefsManager, setupJson: String): Result {
        val o = try { JSONObject(setupJson) } catch (_: Exception) { return Result(false, "Нужен setup с полями op и path") }
        val op = o.optString("op").trim().lowercase().ifBlank { "list" }
        val m = mode(prefs) ?: return Result(
            false,
            if (ShizukuShell.ready()) "Нужно разрешение Shizuku. Скажи «разреши Shizuku» или подтверди запрос разрешения, потом повтори."
            else "Shizuku или root не включён. Запусти Shizuku (или включи root-режим) в настройках."
        )
        val path = o.optString("path").trim()
        val to = o.optString("to").trim().ifBlank { o.optString("target").trim() }
        val text = o.optString("text").ifBlank { o.optString("content") }

        return when (op) {
            "list" -> {
                val p = path.ifBlank { "/sdcard" }
                if (!validPath(p)) return Result(false, "Неверный путь: $p")
                val r = sh(m, "ls -lA ${q(p)} 2>&1")
                if (!r.ok || r.text.isBlank()) return Result(false, "Не удалось открыть папку $p: ${r.text.lines().lastOrNull()?.take(200) ?: "ошибка"}")
                Result(true, "Содержимое $p:\n" + r.text.take(4500))
            }
            "read" -> {
                if (!validPath(path)) return Result(false, "Нужен полный путь к файлу в path")
                val tmp = localTemp(ctx, "fm_read.tmp")
                val r = pull(m, path, tmp, READ_LIMIT.toLong() + 1)
                if (!r.ok) return r
                val bytes = tmp.readBytes()
                tmp.delete()
                if (bytes.isEmpty()) return Result(true, "Файл $path пустой.")
                val part = if (bytes.size > READ_LIMIT) bytes.copyOf(READ_LIMIT) else bytes
                val binary = part.take(4000).any { it == 0.toByte() }
                if (binary) return Result(true, "Файл $path — двоичный (${fmtSize(bytes.size.toLong())}), текстом не показываю.")
                val txt = String(part, charset("UTF-8"))
                val cut = if (bytes.size > READ_LIMIT) "\n… (показаны первые ${READ_LIMIT / 1024} КБ)" else ""
                Result(true, "Файл $path:\n$txt$cut")
            }
            "write" -> {
                if (!validPath(path)) return Result(false, "Нужен полный путь к файлу в path")
                if (text.isEmpty()) return Result(false, "Пустой текст. Передай содержимое в поле text.")
                val tmp = localTemp(ctx, "fm_write.tmp")
                tmp.writeText(text, charset("UTF-8"))
                val r = push(m, path, tmp)
                tmp.delete()
                if (r.ok) Result(true, "Файл сохранён: $path (${fmtSize(text.toByteArray().size.toLong())})") else r
            }
            "rename", "move" -> {
                if (!validPath(path) || !validPath(to)) return Result(false, "Нужны полные пути в path и to")
                val r = sh(m, "mv -f ${q(path)} ${q(to)} 2>&1")
                if (r.ok) Result(true, "Готово: $path → $to") else Result(false, "Не удалось переименовать: ${r.text.take(200)}")
            }
            "mkdir" -> {
                if (!validPath(path)) return Result(false, "Нужен полный путь в path")
                val r = sh(m, "mkdir -p ${q(path)} 2>&1")
                if (r.ok) Result(true, "Папка создана: $path") else Result(false, "Не удалось создать папку: ${r.text.take(200)}")
            }
            "delete" -> {
                if (!validPath(path)) return Result(false, "Нужен полный путь в path")
                if (dangerousToDelete(path)) return Result(false, "Эту папку удалять нельзя: $path")
                val r = sh(m, "rm -rf ${q(path)} 2>&1")
                if (!r.ok) return Result(false, "Не удалось удалить: ${r.text.take(200)}")
                val check = sh(m, "test -e ${q(path)} && echo yes || echo no")
                if (check.text.trim() == "yes") Result(false, "Удалить не получилось: $path") else Result(true, "Удалено: $path")
            }
            "unzip" -> unzip(ctx, m, path, to)
            "zip" -> zip(ctx, m, o, path, to)
            "download" -> download(ctx, m, o, path, text)
            else -> Result(false, "Неизвестная операция «$op». Доступны: list, read, write, rename, move, mkdir, delete, unzip, zip, download.")
        }
    }

    private fun unzip(ctx: Context, m: String, archive: String, to: String): Result {
        if (!validPath(archive)) return Result(false, "Нужен полный путь к архиву в path")
        val dest = to.ifBlank { archive.removeSuffix(".zip") }.trimEnd('/')
        if (!validPath(dest)) return Result(false, "Неверная папка назначения: $dest")
        val tmpZip = localTemp(ctx, "fm_archive.zip")
        val pr = pull(m, archive, tmpZip, MAX_FILE_BYTES)
        if (!pr.ok) { tmpZip.delete(); return pr }
        val created = sh(m, "mkdir -p ${q(dest)} 2>&1")
        if (!created.ok) { tmpZip.delete(); return Result(false, "Не удалось создать папку $dest: ${created.text.take(200)}") }
        var count = 0
        var totalBytes = 0L
        try {
            ZipInputStream(tmpZip.inputStream().buffered()).use { zin ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val e: ZipEntry = zin.nextEntry ?: break
                    val name = e.name.replace('\\', '/').trimStart('/')
                    if (name.isBlank() || name.split("/").any { it == ".." }) continue
                    val outPath = "$dest/$name"
                    if (e.isDirectory) { sh(m, "mkdir -p ${q(outPath)} 2>&1"); continue }
                    if (++count > MAX_ENTRIES) return Result(false, "В архиве слишком много файлов (больше $MAX_ENTRIES).")
                    val one = localTemp(ctx, "fm_entry.tmp")
                    one.outputStream().use { o ->
                        while (true) {
                            val n = zin.read(buf)
                            if (n < 0) break
                            totalBytes += n
                            if (totalBytes > MAX_UNPACK_BYTES) { one.delete(); return Result(false, "Архив слишком большой после распаковки.") }
                            o.write(buf, 0, n)
                        }
                    }
                    val wr = push(m, outPath, one)
                    one.delete()
                    if (!wr.ok) return wr
                }
            }
        } catch (e: Exception) {
            return Result(false, "Ошибка распаковки: ${e.message ?: "ошибка"}")
        } finally {
            tmpZip.delete()
        }
        return Result(true, "Распаковано в $dest: файлов $count (${fmtSize(totalBytes)})")
    }

    private fun zip(ctx: Context, m: String, o: JSONObject, path: String, to: String): Result {
        val sources = mutableListOf<String>()
        val arr: JSONArray? = o.optJSONArray("paths")
        if (arr != null) for (i in 0 until arr.length()) arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { sources.add(it) }
        if (sources.isEmpty() && path.isNotBlank()) sources.add(path)
        if (sources.isEmpty()) return Result(false, "Укажи path (файл или папку) или paths (список путей).")
        if (sources.any { !validPath(it) }) return Result(false, "Неверный путь в path/paths")
        val outPath = to.ifBlank { sources.first().trimEnd('/') + ".zip" }.let { if (it.startsWith("/")) it else "${sources.first().substringBeforeLast('/', "/")}/$it" }
        if (!validPath(outPath)) return Result(false, "Неверный путь архива: $outPath")
        val tmpZip = localTemp(ctx, "fm_pack.zip")
        var files = 0
        try {
            ZipOutputStream(tmpZip.outputStream().buffered()).use { zout ->
                val buf = ByteArray(64 * 1024)
                for (src in sources) {
                    val base = src.trimEnd('/')
                    val baseName = base.substringAfterLast('/')
                    val listing = sh(m, "if [ -d ${q(base)} ]; then find ${q(base)} -type f 2>/dev/null; else echo ${q(base)}; fi")
                    if (!listing.ok) return Result(false, "Не удалось прочитать список файлов: ${listing.text.take(200)}")
                    val lines = listing.text.lines().map { it.trim() }.filter { it.isNotBlank() }
                    if (lines.isEmpty()) return Result(false, "Файлы не найдены: $src")
                    for (f in lines) {
                        if (!validPath(f)) continue
                        if (++files > MAX_ENTRIES) return Result(false, "Слишком много файлов для архива (больше $MAX_ENTRIES).")
                        val one = localTemp(ctx, "fm_entry.tmp")
                        val pr = pull(m, f, one, MAX_FILE_BYTES)
                        if (!pr.ok) { one.delete(); return pr }
                        val entryName = if (f.startsWith("$base/")) baseName + f.removePrefix(base) else baseName
                        zout.putNextEntry(ZipEntry(entryName))
                        one.inputStream().use { inp -> while (true) { val n = inp.read(buf); if (n < 0) break; zout.write(buf, 0, n) } }
                        zout.closeEntry()
                        one.delete()
                    }
                }
            }
        } catch (e: Exception) {
            tmpZip.delete()
            return Result(false, "Ошибка архивации: ${e.message ?: "ошибка"}")
        }
        val wr = push(m, outPath, tmpZip)
        val size = tmpZip.length()
        tmpZip.delete()
        if (!wr.ok) return wr
        return Result(true, "Архив создан: $outPath (файлов $files, ${fmtSize(size)})")
    }

    private fun download(ctx: Context, m: String, o: JSONObject, path: String, text: String): Result {
        val rawUrl = o.optString("url").ifBlank { text }.trim()
        if (rawUrl.isBlank()) return Result(false, "Укажи ссылку в url (или text).")
        val urlStr = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        var dest = path
        val nameFromUrl = try {
            val u = URL(urlStr)
            val seg = u.path.substringAfterLast('/').ifBlank { "file_${System.currentTimeMillis()}" }
            java.net.URLDecoder.decode(seg, "UTF-8").take(120)
        } catch (_: Exception) { "file_${System.currentTimeMillis()}" }
        if (dest.isBlank()) dest = "/sdcard/Download/$nameFromUrl"
        else if (dest.endsWith("/")) dest = dest + nameFromUrl
        else {
            val check = sh(m, "if [ -d ${q(dest)} ]; then echo dir; else echo file; fi")
            if (check.text.trim() == "dir") dest = dest.trimEnd('/') + "/" + nameFromUrl
        }
        if (!validPath(dest)) return Result(false, "Неверный путь для сохранения: $dest")
        val tmp = localTemp(ctx, "fm_download.tmp")
        var conn: HttpURLConnection? = null
        var total = 0L
        try {
            var current = urlStr
            var hops = 0
            var inp: java.io.InputStream? = null
            while (hops < 6) {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android) MikuAssistant")
                }
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val loc = conn.getHeaderField("Location") ?: return Result(false, "Сервер не дал ссылку для скачивания.")
                    current = if (loc.startsWith("http")) loc else URL(URL(current), loc).toString()
                    hops++
                    continue
                }
                if (code != 200) return Result(false, "Не удалось скачать (код $code).")
                inp = conn.inputStream
                break
            }
            val i = inp ?: return Result(false, "Не удалось скачать файл.")
            i.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_DOWNLOAD_BYTES) { tmp.delete(); return Result(false, "Файл слишком большой (больше 500 МБ).") }
                        out.write(buf, 0, n)
                    }
                }
            }
            val wr = push(m, dest, tmp)
            if (!wr.ok) { tmp.delete(); return wr }
            return Result(true, "Скачано: $dest (${fmtSize(total)})")
        } catch (e: Exception) {
            tmp.delete()
            return Result(false, "Ошибка скачивания: ${e.message ?: "ошибка"}")
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
            tmp.delete()
        }
    }
}
