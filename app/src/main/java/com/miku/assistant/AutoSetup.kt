package com.miku.assistant

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * Автонастройка: через root или Shizuku (ADB-доступ) сама выдаёт приложению все нужные разрешения:
 * микрофон, камеру, «поверх окон», захват звука экрана, уведомления, спец. возможности и снимает
 * ограничения батареи. Ничего не делает без root/Shizuku — только показывает ошибку.
 */
object AutoSetup {
    const val PKG = "com.miku.assistant"
    const val SHIZUKU_REQUEST_CODE = 4242

    data class Result(val ok: Boolean, val lines: List<String>)

    private val labels = listOf(
        "Микрофон",
        "Камера",
        "Поверх окон",
        "Захват звука экрана",
        "Батарея без ограничений",
        "Доступ к уведомлениям",
        "Спец. возможности (управление и зрение)"
    )

    private val commands = listOf(
        "pm grant $PKG android.permission.RECORD_AUDIO",
        "pm grant $PKG android.permission.CAMERA",
        "appops set $PKG SYSTEM_ALERT_WINDOW allow",
        "appops set $PKG PROJECT_MEDIA allow",
        "dumpsys deviceidle whitelist +$PKG",
        "cmd notification allow_listener $PKG/.MikuNotificationListener || { cur=\$(settings get secure enabled_notification_listeners); [ \"\$cur\" = null ] && cur=; case \":\$cur:\" in *:$PKG/.MikuNotificationListener:*) ;; *) settings put secure enabled_notification_listeners \"\${cur:+\$cur:}$PKG/.MikuNotificationListener\";; esac; }",
        "cur=\$(settings get secure enabled_accessibility_services); [ \"\$cur\" = null ] && cur=; case \":\$cur:\" in *:$PKG/.AssistantAccessibilityService:*) ;; *) settings put secure enabled_accessibility_services \"\${cur:+\$cur:}$PKG/.AssistantAccessibilityService\";; esac; settings put secure accessibility_enabled 1"
    )

    /** Необязательный root: каждая команда выполняется через su. */
    fun runRoot(): Result {
        if (!RootShell.available()) return Result(false, listOf("❌ Root на телефоне не найден."))
        return runAll { cmd -> exec("su", cmd) }
    }

    fun shizukuReady(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun hasShizukuPermission(): Boolean = try {
        shizukuReady() && (Shizuku.isPreV11() || Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED)
    } catch (_: Throwable) { false }

    /** Shizuku (ADB, uid 2000): команды выполняются от имени оболочки через внутренний newProcess. */
    fun runShizuku(): Result {
        if (!shizukuReady()) return Result(false, listOf("❌ Shizuku не запущен."))
        if (!hasShizukuPermission()) return Result(false, listOf("❌ Нет разрешения Shizuku."))
        return runAll { cmd -> execShizuku(cmd) }
    }

    private fun execShizuku(cmd: String): Pair<Boolean, String> = ShizukuShell.exec(cmd)

    private fun exec(shell: String, cmd: String): Pair<Boolean, String> = try {
        val p = ProcessBuilder(shell, "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        val ok = p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0
        ok to out.trim()
    } catch (e: Exception) { false to (e.message ?: "ошибка") }

    private fun runAll(exec: (String) -> Pair<Boolean, String>): Result {
        val lines = ArrayList<String>()
        var allOk = true
        commands.forEachIndexed { i, cmd ->
            val (ok, out) = exec(cmd)
            if (!ok) allOk = false
            lines.add((if (ok) "✅ " else "❌ ") + labels.getOrElse(i) { cmd } + (if (!ok && out.isNotBlank()) " — " + out.lines().last().take(120) else ""))
        }
        return Result(allOk, lines)
    }
}

/** Выполнение shell/ADB-команд через Shizuku (uid 2000) с запросом разрешения пользователя. */
object ShizukuShell {
    private const val REQUEST_CODE = 4243
    private var permListener: Shizuku.OnRequestPermissionResultListener? = null

    private val BANNED = listOf(
        Regex("(^|[;&|]\\s*)reboot\\b"),
        Regex("(^|[;&|]\\s*)(shutdown|poweroff|halt)\\b"),
        Regex("\\brm\\s+-[a-zA-Z]*r[a-zA-Z]*f?\\s+/(\\s|$)"),
        Regex("\\bmkfs\\b"),
        Regex("\\bdd\\s+if="),
        Regex("\\bpm\\s+(uninstall|clear)\\s+com\\.miku\\.assistant\\b"),
        Regex("\\bfactoryreset\\b", RegexOption.IGNORE_CASE)
    )

    fun ready(): Boolean = AutoSetup.shizukuReady()

    fun hasPermission(): Boolean = AutoSetup.hasShizukuPermission()

    /**
     * Убирает приставку «adb shell» (и кавычки вокруг всей команды):
     * через Shizuku команда и так выполняется как shell (uid 2000).
     */
    fun normalize(cmd: String): String {
        var c = cmd.trim()
        val adb = Regex("^(?:\\S*/)?adb(?:\\s+(?:-s\\s+\\S+|-d|-e))*\\s+shell\\s+", RegexOption.IGNORE_CASE)
        while (true) {
            val n = c.replaceFirst(adb, "").trim()
            if (n == c) break
            c = n
        }
        if (c.length >= 2) {
            val q = c[0]
            if ((q == '"' || q == '\'') && c.endsWith(q.toString())) {
                val inner = c.substring(1, c.length - 1).trim()
                if (inner.isNotEmpty() && !inner.contains(q)) c = inner
            }
        }
        return c
    }

    /** null — команда допустима, иначе причина отказа. */
    fun validate(cmd: String): String? {
        val c = normalize(cmd)
        if (c.isBlank()) return "Пустая команда."
        if (c.length > 600) return "Слишком длинная команда."
        if (BANNED.any { it.containsMatchIn(c) }) return "Эту команду нельзя выполнять через Shizuku."
        return null
    }

    /** Показать системный запрос разрешения Shizuku и вернуть ответ пользователя. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        val l = Shizuku.OnRequestPermissionResultListener { code, res ->
            if (code != REQUEST_CODE) return@OnRequestPermissionResultListener
            try { permListener?.let { Shizuku.removeRequestPermissionResultListener(it) } } catch (_: Throwable) {}
            permListener = null
            onResult(res == PackageManager.PERMISSION_GRANTED)
        }
        try { permListener?.let { Shizuku.removeRequestPermissionResultListener(it) } } catch (_: Throwable) {}
        permListener = l
        Shizuku.addRequestPermissionResultListener(l)
        Shizuku.requestPermission(REQUEST_CODE)
    }

    /**
     * Ждём завершения процесса опросом exitValue(). У Shizuku waitFor(timeout) бросает
     * IllegalArgumentException «process hasn't exited» — из-за этого команда считалась упавшей.
     */
    private fun awaitProcess(p: Process, timeoutSec: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutSec * 1000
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
            try { Thread.sleep(50) } catch (_: InterruptedException) { return false }
        }
    }

    private fun newShizukuProcess(script: String): Process {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        return m.invoke(null, arrayOf("sh", "-c", script), null, null) as Process
    }

    /** Запустить shell-команду через Shizuku и вернуть процесс (для файловых операций). */
    fun startProcess(script: String): Process = newShizukuProcess(script)

    /** Ожидаемый код возврата — в конце вывода, чтобы не зависеть от exitValue(). */
    private fun runCaptured(p: Process, timeoutSec: Long): Pair<Boolean, String> {
        try { p.outputStream.close() } catch (_: Throwable) {}
        var outText = ""
        var errText = ""
        val r1 = Thread { try { outText = p.inputStream.bufferedReader().readText() } catch (_: Throwable) {} }
        val r2 = Thread { try { errText = p.errorStream.bufferedReader().readText() } catch (_: Throwable) {} }
        r1.start(); r2.start()
        val finished = awaitProcess(p, timeoutSec)
        if (!finished) { try { p.destroy() } catch (_: Throwable) {} }
        r1.join(1500); r2.join(1500)
        return finished to (outText + (if (errText.isNotBlank()) "\n" + errText else "")).trim()
    }

    /** Выполнить команду и передать ей данные на stdin из файла (например, поток APK в pm install -S). */
    fun execWithInput(cmd: String, input: java.io.File): Pair<Boolean, String> = try {
        val p = newShizukuProcess(cmd)
        val writer = Thread {
            try {
                p.outputStream.use { out -> input.inputStream().use { it.copyTo(out, 64 * 1024) } }
            } catch (_: Throwable) {}
        }
        writer.start()
        var outText = ""
        var errText = ""
        val r1 = Thread { try { outText = p.inputStream.bufferedReader().readText() } catch (_: Throwable) {} }
        val r2 = Thread { try { errText = p.errorStream.bufferedReader().readText() } catch (_: Throwable) {} }
        r1.start(); r2.start()
        val finished = awaitProcess(p, 180)
        if (!finished) { try { p.destroy() } catch (_: Throwable) {} }
        writer.join(2000); r1.join(2000); r2.join(2000)
        val text = (outText + (if (errText.isNotBlank()) "\n" + errText else "")).trim()
        val ok = finished && (text.contains("Success", ignoreCase = true) || text.contains("__MIKU_RC__=0"))
        ok to (if (finished) text else (text + if (text.isBlank()) "Истекло время установки" else "\nИстекло время установки").trim())
    } catch (e: Throwable) {
        false to ((e.cause ?: e).message ?: "ошибка Shizuku")
    }

    /** Выполнить команду от имени оболочки (uid 2000). Возвращает (успех, вывод). */
    fun exec(cmd: String): Pair<Boolean, String> {
      return try {
        val c = normalize(cmd)
        if (c.isBlank()) return false to "Пустая команда."
        val marker = "__MIKU_RC__"
        // Код возврата берём из самой команды: надёжнее, чем exitValue() у процесса Shizuku.
        val script = "{ $c ; }; echo \"$marker=\$?\""
        val p = newShizukuProcess(script)
        val (finished, raw) = runCaptured(p, 20)
        val rc = Regex("$marker=(\\d+)").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val clean = raw.replace(Regex("\\s*$marker=\\d+\\s*"), "").trim()
        val ok = when {
            rc != null -> rc == 0
            else -> finished && try { p.exitValue() == 0 } catch (_: Throwable) { false }
        }
        ok to clean
      } catch (e: Throwable) {
        false to ((e.cause ?: e).message ?: "ошибка Shizuku")
      }
    }
}
