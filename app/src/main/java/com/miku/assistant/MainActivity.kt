package com.miku.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.ImageView
import android.graphics.Typeface
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import rikka.shizuku.Shizuku
import java.io.File

class MainActivity : AppCompatActivity() {

    private var heroAnim: MikuAnimator? = null
    private val refreshers = mutableListOf<() -> Unit>()

    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val txt = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val err = ModelPack.install(this, txt)
            if (err == null) { Toast.makeText(this, "Модель «${ModelPack.name}» загружена! ${Theme.agentName()} уже в новом облике.", Toast.LENGTH_LONG).show(); recreate() }
            else MikuDialog.Builder(this).setTitle("Не удалось загрузить модель").setMessage(err + "\n\nПодсказка: скопируй промпт для ИИ в этом разделе — он выдаст файл правильного формата.").setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private var modulesRebuild: (() -> Unit)? = null
    private val pickModule = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val txt = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val err = Modules.importJson(PrefsManager(this), txt)
            Toast.makeText(this, err ?: "Модуль подключён и включён!", Toast.LENGTH_LONG).show()
            if (err == null) modulesRebuild?.invoke()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val pickVoice = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val txt = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val err = VoiceEngine.install(this, txt)
            if (err == null) { Toast.makeText(this, "Голос «${VoiceEngine.name}» загружен! Нажми «Проверить голос».", Toast.LENGTH_LONG).show(); refreshers.forEach { it() } }
            else MikuDialog.Builder(this).setTitle("Не удалось загрузить голос").setMessage(err).setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val pickVoiceAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val err = VoiceEngine.installFromAudio(this, bytes, "Мой звук")
            if (err == null) { Toast.makeText(this, "Готово: этот звук теперь голос ${Theme.agentName()}. Нажми «Проверить голос».", Toast.LENGTH_LONG).show(); refreshers.forEach { it() } }
            else MikuDialog.Builder(this).setTitle("Не удалось").setMessage(err).setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val saveVoiceTemplate = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(VoiceEngine.TEMPLATE) }
            Toast.makeText(this, "Шаблон голоса сохранён", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }
    private var demoSpeaker: UndertaleSpeaker? = null

    private val shizukuPermListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == AutoSetup.SHIZUKU_REQUEST_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) runAutoSetup(true)
            else Toast.makeText(this, "Shizuku не дал разрешение", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy(); demoSpeaker?.shutdown()
        try { Shizuku.removeRequestPermissionResultListener(shizukuPermListener) } catch (_: Throwable) {}
    }

    /** Автонастройка: разрешения выдаёт root или Shizuku (ADB). Команды идут в фоне, итог — в диалоге. */
    private fun runAutoSetup(shizuku: Boolean) {
        val title = if (shizuku) "Автонастройка с Shizuku" else "Автонастройка с root"
        val dlg = MikuDialog.Builder(this).setTitle(title).setMessage("Выдаю разрешения…").setCancelable(false).show()
        Thread {
            val res = if (shizuku) AutoSetup.runShizuku() else AutoSetup.runRoot()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                if (!shizuku && res.ok) PrefsManager(this).rootEnabled = true
                MikuDialog.Builder(this).setTitle(if (res.ok) "$title: готово" else "$title: не всё получилось")
                    .setMessage(res.lines.joinToString("\n") + if (res.ok) "\n\nГотово! ${Theme.agentName()} может работать." else "\n\nПроверь, что телефон рутован или Shizuku запущен.")
                    .setPositiveButton("Ок") { _, _ -> refreshers.forEach { it() } }.show()
            }
        }.start()
    }

    private fun checkUpdates(token: String) {
        val dlg = MikuDialog.Builder(this).setTitle("Проверка обновлений").setMessage("Смотрю релизы на GitHub…").setCancelable(false).show()
        Thread {
            val (rel, err) = Updater.fetchLatest(token)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                if (rel == null) {
                    MikuDialog.Builder(this).setTitle("Не удалось проверить обновления").setMessage(err ?: "Ошибка").setPositiveButton("Ок", null).show()
                    return@runOnUiThread
                }
                val cur = Updater.currentVersion(this)
                if (!Updater.isNewer(rel.version, cur)) {
                    MikuDialog.Builder(this).setTitle("Обновлений нет").setMessage("У тебя последняя версия: $cur").setPositiveButton("Ок", null).show()
                    return@runOnUiThread
                }
                showUpdateDialog(rel, token)
            }
        }.start()
    }

    /** Окно «доступно обновление» в стиле приложения. */
    private fun showUpdateDialog(rel: Updater.Release, token: String) {
        if (isFinishing || isDestroyed) return
        val cur = Updater.currentVersion(this)
        MikuDialog.Builder(this).setTitle("Доступно обновление ${rel.version}")
            .setMessage("Сейчас: $cur\nНовая версия: ${rel.version}" + (if (rel.notes.isNotBlank()) "\n\n" + rel.notes.take(400) else "") + "\n\nУстановить обновление?")
            .setPositiveButton("Установить") { _, _ -> downloadAndInstall(rel, token) }
            .setNegativeButton("Позже", null).show()
    }

    /** Удалить скачанный APK только когда приложение уже запущено на обновлённой версии. */
    private fun cleanupUpdateCache() {
        try {
            val apk = File(cacheDir, "update.apk")
            val verFile = File(cacheDir, "update.version")
            if (!apk.exists()) return
            val downloaded = if (verFile.exists()) verFile.readText().trim() else ""
            if (downloaded.isNotBlank() && Updater.compareVersions(Updater.currentVersion(this), downloaded) >= 0) {
                apk.delete()
                verFile.delete()
            }
        } catch (_: Exception) {}
    }

    /** Окно с горизонтальным прогресс-баром: (диалог, текст, бар). */
    private fun showProgress(title: String): Triple<MikuDialog, TextView, ProgressBar> {
        val th = Theme.compute()
        val tv = TextView(this).apply { text = "…"; setTextColor(Color.parseColor("#E2EEF2")); textSize = 14f }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0; isIndeterminate = false
            progressTintList = android.content.res.ColorStateList.valueOf(th.accent)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv)
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 28 })
        }
        val dlg = MikuDialog.Builder(this).setTitle(title).setView(box).setCancelable(false).show()
        return Triple(dlg, tv, bar)
    }

    private fun fmtBytes(b: Long): String = if (b >= 1048576L) String.format(java.util.Locale.US, "%.1f МБ", b / 1048576.0) else "${b / 1024} КБ"

    private fun downloadAndInstall(rel: Updater.Release, token: String) {
        val apk = File(cacheDir, "update.apk")
        val verFile = File(cacheDir, "update.version")
        // Уже скачан этот же APK — не качаем заново, просто ставим.
        if (apk.exists() && verFile.exists() && verFile.readText().trim() == rel.version) {
            startSmartInstall(apk)
            return
        }
        val (dlg, tv, bar) = showProgress("Загрузка обновления")
        val ui = Handler(Looper.getMainLooper())
        var lastUi = 0L
        fun show(msg: String, fraction: Float) {
            val now = System.currentTimeMillis()
            if (now - lastUi < 100 && fraction < 1f) return
            lastUi = now
            ui.post {
                if (isFinishing || isDestroyed) return@post
                tv.text = msg
                bar.progress = (fraction.coerceIn(0f, 1f) * bar.max).toInt()
            }
        }
        Thread {
            if (apk.exists()) apk.delete()
            if (verFile.exists()) verFile.delete()
            show("Скачиваю APK ${rel.version}…", 0f)
            val err = Updater.download(token, rel.apkUrl, apk) { done, total ->
                if (total > 0) show("Скачиваю APK ${rel.version}: ${done * 100 / total}% (${fmtBytes(done)} из ${fmtBytes(total)})", done.toFloat() / total)
                else show("Скачиваю APK ${rel.version}: ${fmtBytes(done)}", 0.1f)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                if (err != null || !apk.exists()) {
                    apk.delete()
                    MikuDialog.Builder(this).setTitle("Не удалось скачать обновление").setMessage(err ?: "Файл не скачан").setPositiveButton("Ок", null).show()
                    return@runOnUiThread
                }
                try { verFile.writeText(rel.version) } catch (_: Exception) {}
                startSmartInstall(apk)
            }
        }.start()
    }

    /** Root или Shizuku — установка сама; иначе системный установщик с запросом разрешения. */
    private fun startSmartInstall(apk: File) {
        when {
            RootShell.available() -> installWithRoot(apk)
            AutoSetup.shizukuReady() && AutoSetup.hasShizukuPermission() -> installWithShizuku(apk)
            AutoSetup.shizukuReady() -> {
                Toast.makeText(this, "Запрашиваю разрешение Shizuku…", Toast.LENGTH_SHORT).show()
                try {
                    ShizukuShell.requestPermission { granted ->
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (granted) installWithShizuku(apk) else openSystemInstaller(apk)
                        }
                    }
                } catch (_: Throwable) { openSystemInstaller(apk) }
            }
            else -> openSystemInstaller(apk)
        }
    }

    private fun installWithRoot(apk: File) {
        val dlg = MikuDialog.Builder(this).setTitle("Установка через root").setMessage("Ставлю обновление…").setCancelable(false).show()
        Thread {
            var ok = false
            var out = ""
            try {
                val p = ProcessBuilder("su", "-c", "pm install -r '${apk.absolutePath}'").redirectErrorStream(true).start()
                out = p.inputStream.bufferedReader().readText()
                p.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)
                ok = out.contains("Success", ignoreCase = true)
            } catch (e: Exception) { out = e.message ?: "ошибка root" }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                if (ok) MikuDialog.Builder(this).setTitle("Готово").setMessage("Обновление установлено. Перезапусти приложение.").setPositiveButton("Ок", null).show()
                else installFallback(apk, out)
            }
        }.start()
    }

    private fun installWithShizuku(apk: File) {
        val dlg = MikuDialog.Builder(this).setTitle("Установка через Shizuku").setMessage("Ставлю обновление…").setCancelable(false).show()
        Thread {
            var ok = false
            var out = ""
            try {
                // APK передаём прямо в stdin команды pm install -S: без временного файла и без exitValue().
                val (insOk, insOut) = ShizukuShell.execWithInput("pm install -r -S ${apk.length()}", apk)
                out = insOut
                ok = insOk || out.contains("Success", ignoreCase = true)
            } catch (e: Exception) { out = e.message ?: "ошибка Shizuku" }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                if (ok) MikuDialog.Builder(this).setTitle("Готово").setMessage("Обновление установлено. Перезапусти приложение.").setPositiveButton("Ок", null).show()
                else installFallback(apk, out)
            }
        }.start()
    }

    private fun installFallback(apk: File, err: String) {
        MikuDialog.Builder(this).setTitle("Автоустановка не удалась")
            .setMessage(err.take(300).ifBlank { "Неизвестная ошибка" } + "\n\nПопробовать через системный установщик?")
            .setPositiveButton("Установить") { _, _ -> openSystemInstaller(apk) }
            .setNegativeButton("Отмена", null).show()
    }

    private fun openSystemInstaller(apk: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            MikuDialog.Builder(this).setTitle("Нужно разрешение на установку")
                .setMessage("Разреши установку APK из этого приложения в настройках, затем нажми «Проверить обновления» снова.")
                .setPositiveButton("Открыть настройки") { _, _ ->
                    try { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
                }.setNegativeButton("Отмена", null).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            MikuDialog.Builder(this).setTitle("Не удалось открыть установщик").setMessage(e.message ?: "ошибка").setPositiveButton("Ок", null).show()
        }
    }

    private fun startShizukuAutoSetup() {
        if (!AutoSetup.shizukuReady()) {
            MikuDialog.Builder(this).setTitle("Shizuku не запущен")
                .setMessage("Установи приложение Shizuku и запусти его (через ADB или root). Потом нажми кнопку снова.\n\nЕсли Shizuku нет — используй «Автонастройка с root» на рутованном телефоне.")
                .setPositiveButton("Ок", null).show()
            return
        }
        if (AutoSetup.hasShizukuPermission()) { runAutoSetup(true); return }
        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermListener)
            Shizuku.requestPermission(AutoSetup.SHIZUKU_REQUEST_CODE)
        } catch (e: Throwable) {
            Toast.makeText(this, "Не удалось запросить доступ Shizuku: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val saveTemplate = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val txt = assets.open("sample_model.json").bufferedReader().use { it.readText() }
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(txt) }
            Toast.makeText(this, "Шаблон сохранён. Отредактируй его или дай ИИ как пример!", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }

    private var backupWithKeys = false
    private val saveLessons = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(Lessons.exportJson(this)) }
            Toast.makeText(this, "Обучения сохранены: ${Lessons.count(this)}", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }
    private val loadLessons = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val n = Lessons.importJson(this, contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            Toast.makeText(this, if (n < 0) "Это не файл обучений ${Theme.agentName()}" else "Загружено обучений: $n", Toast.LENGTH_LONG).show()
            refreshers.forEach { it() }
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }
    private val saveFull = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val txt = Backup.full(this, backupWithKeys)
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(txt) }
            Toast.makeText(this, "${Theme.agentName()} сохранена целиком", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_LONG).show() }
    }
    private val loadFull = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val err = Backup.restore(this, contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            if (err == null) { Toast.makeText(this, "${Theme.agentName()} восстановлена", Toast.LENGTH_LONG).show(); recreate() }
            else MikuDialog.Builder(this).setTitle("Не удалось восстановить").setMessage(err).setPositiveButton("Ок", null).show()
        } catch (e: Throwable) { Toast.makeText(this, "Ошибка чтения файла", Toast.LENGTH_LONG).show() }
    }

    override fun onResume() {
        super.onResume(); heroAnim?.play("idle"); heroAnim?.start(); refreshers.forEach { it() }
        UpdateCheck.onUpdateAvailable = { rel ->
            runOnUiThread { if (!isFinishing && !isDestroyed) showUpdateDialog(rel, PrefsManager(this).githubToken) }
        }
        Thread { try { UpdateCheck.checkIfDue(applicationContext) } catch (_: Throwable) {} }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(UpdateCheck.EXTRA_OPEN_UPDATE, false)) {
            intent.removeExtra(UpdateCheck.EXTRA_OPEN_UPDATE)
            checkUpdates(PrefsManager(this).githubToken)
        }
    }
    private fun teachDialog() {
        val app = android.widget.EditText(this).apply { hint = "Приложение (можно оставить пустым)"; setSingleLine() }
        val rule = android.widget.EditText(this).apply { hint = "Правило: что и как делать" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0); addView(app); addView(rule) }
        MikuDialog.Builder(this).setTitle("Научить ${Theme.agentName()}").setView(box)
            .setPositiveButton("Запомнить") { _, _ ->
                if (rule.text.toString().trim().length < 8) { Toast.makeText(this, "Правило слишком короткое", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                Lessons.teach(this, app.text.toString().trim(), rule.text.toString())
                Toast.makeText(this, "Запомнила 🎓", Toast.LENGTH_SHORT).show()
                refreshers.forEach { it() }
            }.setNegativeButton("Отмена", null).show()
    }

    override fun onPause() { super.onPause(); heroAnim?.stop(); UpdateCheck.onUpdateAvailable = null }

    private fun neonBox(fill: Int, stroke: Int, radius: Float = 28f): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            setStroke(3, stroke)
            cornerRadius = radius
        }
    }

    /** Чекбокс в тёмном стиле (бирюзовая галочка, светлый текст). */
    private fun styledCheckBox(c: CheckBox): CheckBox {
        c.setTextColor(Pal.text); c.textSize = 14f
        c.buttonTintList = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Pal.accent, Pal.muted))
        return c
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = PrefsManager(this)
        ModelPack.load(this)
        VoiceEngine.init(this)
        cleanupUpdateCache()

        // Мику ушла (best-effort: метка хранится в данных приложения и может восстановиться из резервной копии)
        if (Relationship.hasLeft(this)) {
            val lock = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(60, 60, 60, 60)
                setBackgroundColor(Color.parseColor("#14181A"))
                addView(TextView(this@MainActivity).apply { text = "💔"; textSize = 64f; gravity = Gravity.CENTER })
                addView(TextView(this@MainActivity).apply { text = "${Theme.agentName()} ушла.\nОна предупреждала целую неделю и больше не вернётся."; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER; setPadding(0, 24, 0, 24) })
                addView(Button(this@MainActivity).apply { text = "Удалить приложение"; isAllCaps = false
                    setOnClickListener { try { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))) } catch (_: Exception) {} } })
            }
            setContentView(lock)
            return
        }

        val th = Theme.compute()
        val cardFill = th.cardFill
        val teal = th.accent
        val pink = th.accent2

        val scroll = ScrollView(this).apply {
            background = Style.bg(this@MainActivity)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Style.dp(this@MainActivity, 18f), Style.dp(this@MainActivity, 26f), Style.dp(this@MainActivity, 18f), Style.dp(this@MainActivity, 130f))
        }

        fun section(txt: String, parent: LinearLayout = root, startExpanded: Boolean = false): LinearLayout {
            val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val title = txt.trimStart { !it.isLetterOrDigit() && it != ' ' }.trim()
            val head = Style.section(this, title)
            val label = head.getChildAt(0) as TextView
            var open = startExpanded
            fun refresh() {
                content.visibility = if (open) View.VISIBLE else View.GONE
                label.text = (title + (if (open) "  ▾" else "  ▸")).uppercase()
                head.alpha = if (open) 1f else 0.8f
            }
            head.isClickable = true
            head.setOnClickListener { open = !open; refresh() }
            refresh()
            parent.addView(head)
            parent.addView(content)
            return content
        }

        fun styledInput(hintText: String, value: String): EditText = Style.input(this, hintText, value)

        fun neonBtn(txt: String, borderColor: Int, onClick: (FxButton) -> Unit): FxButton {
            return FxButton.make(this, txt, borderColor, Pal.card, false, true, onClick).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Style.dp(this@MainActivity, 8f) }
            }
        }

        val heroImg = ImageView(this).apply {
            setImageResource(R.drawable.miku_idle); scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { heroAnim?.react("happy") }
        }
        heroAnim = MikuAnimator(heroImg).also { it.minFrameMs = 33L; it.play("idle") }
        val heroName = if (ModelPack.active) ModelPack.name?.takeIf { it.isNotBlank() } ?: "Miku" else "Miku"
        val heroDesc = if (ModelPack.active) ModelPack.description?.takeIf { it.isNotBlank() } ?: "Помощница на экране: видит, управляет телефоном, играет и рисует" else "Помощница на экране: видит, управляет телефоном, играет и рисует"
        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply { text = heroName; setTextColor(Pal.text); textSize = 24f; typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(this@MainActivity).apply { text = heroDesc; setTextColor(Pal.muted); textSize = 13f; setPadding(0, Style.dp(this@MainActivity, 6f), 0, 0) })
            val todo = listOf(Settings.canDrawOverlays(this@MainActivity), AssistantAccessibilityService.instance != null, NotifStore.isEnabled(this@MainActivity), pm.apiKey.isNotBlank()).count { !it }
            addView(TextView(this@MainActivity).apply {
                text = if (todo > 0) "Осталось настроить: $todo" else "Всё готово к работе"
                setTextColor(Pal.amber); textSize = 13f; setPadding(0, Style.dp(this@MainActivity, 10f), 0, 0)
            })
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor("#1C2E2B"), Color.parseColor("#161D1C"))).apply {
                cornerRadius = Style.dp(this@MainActivity, 24f).toFloat()
                setStroke(Style.dp(this@MainActivity, 1.2f).coerceAtLeast(1), Color.parseColor("#2F4E48"))
            }
            setPadding(Style.dp(this@MainActivity, 12f), Style.dp(this@MainActivity, 12f), Style.dp(this@MainActivity, 16f), Style.dp(this@MainActivity, 12f))
            addView(heroImg, LinearLayout.LayoutParams(Style.dp(this@MainActivity, 148f), Style.dp(this@MainActivity, 148f)))
            addView(heroText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = Style.dp(this@MainActivity, 12f) })
        }
        root.addView(hero)
        root.addView(spacer(this, 14f))
        root.addView(neonBtn("💬 Чат с ${Theme.agentName()}", teal) { startActivity(Intent(this, ChatActivity::class.java)) })
        root.addView(neonBtn("🪪 Профиль ${Theme.agentName()} и отношения", pink) { startActivity(Intent(this, ProfileActivity::class.java)) })
        root.addView(neonBtn("📅 Календарь и праздники", teal) { startActivity(Intent(this, CalendarActivity::class.java)) })

        // Вызов Мику (над вкладкой «Статус»)
        val summonCard = Style.card(this).apply {
            setPadding(Style.dp(this@MainActivity, 16f), Style.dp(this@MainActivity, 6f), Style.dp(this@MainActivity, 16f), Style.dp(this@MainActivity, 12f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Style.dp(this@MainActivity, 14f) }
        }
        val volSummonCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Вызов голосом по удержанию «Громкость −»"
            isChecked = pm.volumeButtonSummon
            setOnCheckedChangeListener { _, v -> pm.volumeButtonSummon = v }
        }
        summonCard.addView(volSummonCheck)
        summonCard.addView(Style.primary(this, "Вызвать ${Theme.agentName()} на экран") {
            if (!Settings.canDrawOverlays(this)) Toast.makeText(this, "Сначала выдайте разрешение поверх окон", Toast.LENGTH_SHORT).show()
            else { startForegroundService(Intent(this, FloatingMascotService::class.java)); finish() }
        })
        summonCard.addView(neonBtn("🌙 Убрать ${Theme.agentName()} (остановить сервис)", Color.GRAY) {
            stopService(Intent(this, FloatingMascotService::class.java))
        })
        root.addView(summonCard)

        // Статус: строки с янтарной пилюлей «Включить»
        val secStatus = section("Статус")
        fun statusRow(label: String, ok: () -> Boolean, fix: () -> Unit) {
            val b = FxButton.make(this, "🪟 $label", teal, Pal.card, false, false) { fix() }
            b.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Style.dp(this@MainActivity, 8f) }
            fun sync() { b.text = "🪟 " + label + (if (ok()) "" else " — нажми, чтобы включить"); b.pill = if (ok()) "Включено" else "Включить" }
            sync()
            refreshers.add { sync() }
            secStatus.addView(b)
        }
        statusRow("Поверх окон", { Settings.canDrawOverlays(this) }) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        statusRow("Спец. возможности (управление и зрение)", { AssistantAccessibilityService.instance != null }) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        statusRow("Доступ к уведомлениям", { NotifStore.isEnabled(this) }) { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        statusRow("API-ключ нейросети", { pm.apiKey.isNotBlank() }) { Toast.makeText(this, "Впиши ключ в разделе «Нейросеть и API»", Toast.LENGTH_SHORT).show() }

        // Справка
        val secHelp = section("📖 Справка")
        val linkColor = Pal.accent
        val helpText = Pal.muted
        fun linkText(txt: String, link: String, url: String): TextView {
            val sp = android.text.SpannableString(txt)
            val start = txt.indexOf(link)
            if (start >= 0) {
                val end = start + link.length
                sp.setSpan(android.text.style.UnderlineSpan(), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sp.setSpan(object : android.text.style.ClickableSpan() {
                    override fun onClick(w: View) {
                        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        catch (_: Exception) { Toast.makeText(this@MainActivity, url, Toast.LENGTH_LONG).show() }
                    }
                    override fun updateDrawState(ds: android.text.TextPaint) {
                        ds.color = linkColor; ds.isUnderlineText = true
                    }
                }, start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return TextView(this).apply {
                text = sp
                setTextColor(helpText)
                textSize = 14f
                setPadding(4, 6, 4, 6)
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
                highlightColor = Color.TRANSPARENT
            }
        }
        secHelp.addView(linkText("Miku AI Assistant", "", ""))
        secHelp.addView(linkText("Форк от Kostyl Studios", "", ""))
        secHelp.addView(linkText("Оригинальный проект: https://t.me/mikuaiagent", "https://t.me/mikuaiagent", "https://t.me/mikuaiagent"))
        secHelp.addView(linkText("Все права принадлежат https://t.me/Mitsunori_09", "https://t.me/Mitsunori_09", "https://t.me/Mitsunori_09"))

        // Обновления
        val secUpd = section("🔄 Обновления")
        val verNow = Updater.currentVersion(this)
        secUpd.addView(TextView(this).apply { text = "Текущая версия: $verNow"; setTextColor(Pal.muted); textSize = 13f; setPadding(4, 0, 0, 6) })
        val ghTokenInput = styledInput("GitHub-токен (необязательно, если репозиторий публичный)", pm.githubToken)
        secUpd.addView(ghTokenInput)
        val autoUpdCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Автопроверка обновлений раз в день (всплывашка в приложении или уведомление)"
            setTextColor(Pal.text)
            isChecked = pm.autoUpdateCheck
            setOnCheckedChangeListener { _, v -> pm.autoUpdateCheck = v; UpdateCheck.schedule(this@MainActivity) }
        }
        secUpd.addView(autoUpdCheck)
        secUpd.addView(neonBtn("⬇ Проверить обновления с GitHub", teal) {
            pm.githubToken = ghTokenInput.text.toString().trim()
            checkUpdates(pm.githubToken)
        })
        secUpd.addView(TextView(this).apply { text = "Если версия на GitHub новее, ${Theme.agentName()} предложит установить APK. С root или Shizuku установка пройдёт сразу; иначе попросит разрешение на установку."; setTextColor(Pal.muted); textSize = 12f; setPadding(6, 10, 0, 0) })

        // API & Providers
        val secApi = section("🤖 Нейросеть и API")
        var curProv = Providers.byId(pm.provider)
        val urlInput = styledInput("URL (для «Свой» и Local API, напр. http://127.0.0.1:8765/v1)", pm.customUrl)
        val modelInput = styledInput("Модель", pm.modelName)
        val keyInput = styledInput("API-ключ", pm.apiKey).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
        }
        val eyeBtn = Button(this).apply {
            text = "👁"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 16f
            background = Style.shape(Pal.inputBg, Pal.cardStroke, 12f, 1f, this@MainActivity)
            setTextColor(Pal.accent)
            minWidth = 0; minimumWidth = 0
            setOnClickListener {
                val hidden = keyInput.transformationMethod is android.text.method.PasswordTransformationMethod
                if (hidden) {
                    keyInput.transformationMethod = null
                    keyInput.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    text = "🙈"
                } else {
                    keyInput.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
                    keyInput.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                    text = "👁"
                }
                keyInput.setSelection(keyInput.text.length)
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = 12 }
        }
        val keyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        keyInput.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        keyRow.addView(keyInput)
        keyRow.addView(eyeBtn)
        val profNameInput = styledInput("Название профиля (напр. «Groq личный»)", "")
        val profBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun syncUrl() { urlInput.visibility = if (curProv.id == "custom" || curProv.id == "local") View.VISIBLE else View.GONE }
        lateinit var provBtn: FxButton
        fun applyProfileToInputs(pr: KeyProfile) {
            curProv = Providers.byId(pr.provider)
            provBtn.text = "🔌 Провайдер: ${curProv.label}"
            urlInput.setText(pr.url); modelInput.setText(pr.model); keyInput.setText(pr.key); syncUrl()
        }
        fun refreshProfiles() {
            profBox.removeAllViews()
            for (pr in pm.keyProfiles()) {
                val active = pr.key == pm.apiKey && pr.provider == pm.provider
                val btn = FxButton.make(this, (if (active) "✅ " else "🔑 ") + pr.name + " · " + Providers.byId(pr.provider).label,
                    if (active) pink else teal, Ui.tint(if (active) pink else teal, active), true, false) {
                    pm.activateProfile(pr); applyProfileToInputs(pr); refreshProfiles()
                    Toast.makeText(this, "Включён профиль «${pr.name}»", Toast.LENGTH_SHORT).show()
                }
                btn.setOnLongClickListener {
                    MikuDialog.Builder(this).setTitle("Удалить профиль «${pr.name}»?")
                        .setPositiveButton("Удалить") { _, _ -> pm.deleteProfile(pr.name); refreshProfiles() }
                        .setNegativeButton("Отмена", null).show()
                    true
                }
                profBox.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 8, 0, 0) })
            }
        }

        provBtn = neonBtn("🔌 Провайдер: ${curProv.label}", teal) {
            MikuDialog.Builder(this).setTitle("Выбери провайдера")
                .setItems(Providers.all.map { it.label }.toTypedArray()) { _, i ->
                    curProv = Providers.all[i]; pm.provider = curProv.id
                    provBtn.text = "🔌 Провайдер: ${curProv.label}"
                    modelInput.setText(curProv.model); syncUrl()
                    if (curProv.id == "local" && urlInput.text.isBlank()) urlInput.setText(curProv.url)
                }.show()
        }
        secApi.addView(provBtn)
        secApi.addView(urlInput)
        secApi.addView(modelInput)
        secApi.addView(keyRow)
        syncUrl()
        fun saveCurrent() {
            pm.provider = curProv.id
            pm.customUrl = if (curProv.id == "custom" || curProv.id == "local") urlInput.text.toString().trim() else ""
            pm.modelName = modelInput.text.toString().trim()
            pm.apiKey = keyInput.text.toString().trim()
        }
        secApi.addView(neonBtn("💾 Сохранить API-настройки", pink) { saveCurrent(); refreshProfiles(); Toast.makeText(this, "API сохранён", Toast.LENGTH_SHORT).show() })
        val secProfiles = section("🔑 Профили ключей", secApi)
        secProfiles.addView(profNameInput)
        secProfiles.addView(neonBtn("➕ Сохранить как новый профиль", teal) {
            saveCurrent()
            val key = pm.apiKey
            val name = profNameInput.text.toString().trim().ifBlank { curProv.label + " …" + key.takeLast(4) }
            pm.saveProfile(KeyProfile(name, curProv.id, key, pm.customUrl, pm.modelName))
            profNameInput.setText(""); refreshProfiles()
            Toast.makeText(this, "Профиль «$name» сохранён", Toast.LENGTH_SHORT).show()
        })
        secProfiles.addView(TextView(this).apply { text = "Тап по профилю — включить, долгий тап — удалить"; setTextColor(Pal.muted); textSize = 12f; setPadding(6, 10, 0, 0) })
        secProfiles.addView(profBox)
        refreshProfiles()

        // Personality & Memory
        val secPersona = section("💖 Характер и память")
        val persInput = styledInput("Характер ${Theme.agentName()}", pm.personality)
        val notesInput = styledInput("Ваши предпочтения / заметки", pm.userNotes)
        secPersona.addView(persInput)
        secPersona.addView(notesInput)
        secPersona.addView(neonBtn("💾 Сохранить характер и память", teal) {
            pm.personality = persInput.text.toString().trim()
            pm.userNotes = notesInput.text.toString().trim()
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
        })
        secPersona.addView(neonBtn("🗑 Очистить историю диалога", pink) {
            pm.clearHistory()
            Toast.makeText(this, "История очищена", Toast.LENGTH_SHORT).show()
        })

        // Modes & Audio
        val secModes = section("🎮 Режимы, звук и печать")
        val wModes = listOf("companion" to "Компаньон (только анимации)", "assistant" to "Ассистент (общение + экран)", "agent" to "Агент (полное управление)")
        var wIdx = wModes.indexOfFirst { it.first == pm.workMode }.coerceAtLeast(0)
        secModes.addView(neonBtn("Режим: ${wModes[wIdx].second}", teal) { btn ->
            wIdx = (wIdx + 1) % wModes.size
            pm.workMode = wModes[wIdx].first
            btn.text = "Режим: ${wModes[wIdx].second}"
        })

        val pModes = listOf("eco" to "Экономный", "balanced" to "Сбалансированный", "live" to "Живой")
        var pwIdx = pModes.indexOfFirst { it.first == pm.powerMode }.coerceAtLeast(0)
        secModes.addView(neonBtn("Энергосбережение: ${pModes[pwIdx].second}", teal) { btn ->
            pwIdx = (pwIdx + 1) % pModes.size
            pm.powerMode = pModes[pwIdx].first
            btn.text = "Энергосбережение: ${pModes[pwIdx].second}"
        })

        val safeCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Безопасный режим (подтверждать важные действия)"
            setTextColor(Pal.text)
            isChecked = pm.safeMode
            setOnCheckedChangeListener { _, v -> pm.safeMode = v }
        }
        val beepCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Писк текста в стиле Undertale"
            setTextColor(Pal.text)
            isChecked = pm.beepEnabled
            setOnCheckedChangeListener { _, v -> pm.beepEnabled = v }
        }
        val voiceLoopCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Непрерывный голосовой диалог"
            setTextColor(Pal.text)
            isChecked = pm.voiceLoop
            setOnCheckedChangeListener { _, v -> pm.voiceLoop = v }
        }
        val ttsCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Озвучивать ответы голосом (TTS)"
            setTextColor(Pal.text)
            isChecked = pm.ttsEnabled
            setOnCheckedChangeListener { _, v -> pm.ttsEnabled = v }
        }
        val askCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Сначала спрашивать, а не нажимать самой (если не просили)"
            setTextColor(Pal.text)
            isChecked = pm.askFirst
            setOnCheckedChangeListener { _, v -> pm.askFirst = v }
        }
        val notifCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Рассказывать об уведомлениях после включения экрана"
            setTextColor(Pal.text)
            isChecked = pm.notifDigest
            setOnCheckedChangeListener { _, v -> pm.notifDigest = v }
        }
        val notifAiCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Пересказывать уведомления нейросетью (текст уходит провайдеру; иначе — локально)"
            setTextColor(Pal.text)
            isChecked = pm.notifAI
            setOnCheckedChangeListener { _, v -> pm.notifAI = v }
        }
        secModes.addView(safeCheck)
        val rootCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Разрешить root-команды (только на рутованном телефоне; опасные команды запрещены)"
            setTextColor(Pal.text)
            isChecked = pm.rootEnabled
            setOnCheckedChangeListener { _, v -> pm.rootEnabled = v }
        }
        secModes.addView(askCheck)
        secModes.addView(rootCheck)
        secModes.addView(notifCheck)
        secModes.addView(notifAiCheck)
        secModes.addView(beepCheck)
        secModes.addView(ttsCheck)
        secModes.addView(voiceLoopCheck)

        val momentsCheck = styledCheckBox(CheckBox(this)).apply {
            text = "Разрешить ${Theme.agentName()} иногда сохранять интересные скриншоты в Pictures/Miku Moments (по согласию)"
            setTextColor(Pal.text)
            isChecked = pm.saveMikuMoments
            setOnCheckedChangeListener { _, enabled ->
                pm.saveMikuMoments = enabled
                Toast.makeText(this@MainActivity, if (enabled) "Сохранение моментов включено" else "Сохранение отключено", Toast.LENGTH_SHORT).show()
            }
        }
        secModes.addView(momentsCheck)

        val volLabel = TextView(this).apply {
            text = "Громкость писка: ${pm.beepVolume}%"
            setTextColor(Pal.muted)
        }
        val volBar = SeekBar(this).apply {
            Style.tintSlider(this)
            max = 100
            progress = pm.beepVolume
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, f: Boolean) {
                    pm.beepVolume = p
                    volLabel.text = "Громкость писка: $p%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        val spdLabel = TextView(this).apply {
            text = "Задержка печати: ${pm.typeSpeedMs} мс/буква"
            setTextColor(Pal.muted)
        }
        val spdBar = SeekBar(this).apply {
            Style.tintSlider(this)
            max = 80
            progress = pm.typeSpeedMs
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, f: Boolean) {
                    val v = p.coerceAtLeast(8)
                    pm.typeSpeedMs = v
                    spdLabel.text = "Задержка печати: $v мс/буква"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        secModes.addView(volLabel)
        secModes.addView(volBar)
        secModes.addView(spdLabel)
        secModes.addView(spdBar)

        // Инструменты
        val secTools = section("🧰 Инструменты")
        val presets = listOf(
            "Весёлая и энергичная чиби-помощница ${Theme.agentName()}. Отвечает коротко, тепло, с юмором и эмодзи.",
            "Спокойная и внимательная помощница. Говорит чётко и по делу, без лишней болтовни.",
            "Нежная и заботливая подруга. Поддерживает, напоминает отдыхать, говорит мягко.",
            "Саркастичная, но добрая ${Theme.agentName()}: шутит с иронией, но всегда помогает."
        )
        val presetNames = listOf("Весёлая", "Деловая", "Нежная", "Саркастичная")
        var prIdx = 0
        secTools.addView(neonBtn("🎭 Пресет характера: ${presetNames[0]}", pink) { btn ->
            prIdx = (prIdx + 1) % presets.size
            persInput.setText(presets[prIdx]); pm.personality = presets[prIdx]
            btn.text = "🎭 Пресет характера: ${presetNames[prIdx]}"
        })
        val ctxLabel = TextView(this).apply { text = "Память диалога: ${pm.contextTurns} реплик"; setTextColor(Pal.muted); setPadding(4, 16, 0, 0) }
        val ctxBar = SeekBar(this).apply {
            Style.tintSlider(this)
            max = 114; progress = pm.contextTurns - 6
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, f: Boolean) { pm.contextTurns = p + 6; ctxLabel.text = "Память диалога: ${p + 6} реплик" }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        secTools.addView(ctxLabel); secTools.addView(ctxBar)
        secTools.addView(neonBtn("🎬 Показать все анимации", teal) {
            val svc = FloatingMascotService.instance
            if (svc != null) { svc.demoAnimations(); Toast.makeText(this, "Смотри на ${Theme.agentName()}!", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(this, "Сначала вызови ${Theme.agentName()} на экран", Toast.LENGTH_SHORT).show()
        })
        secTools.addView(neonBtn("🧠 Что ${Theme.agentName()} обо мне помнит", teal) {
            MikuDialog.Builder(this).setTitle("Долгая память")
                .setMessage(pm.userNotes.ifBlank { "Пока пусто. ${Theme.agentName()} запоминает факты по ходу разговора." } + "\n\nРеплик в истории диалога: ${pm.getHistory().size}")
                .setPositiveButton("Ок", null)
                .setNegativeButton("Забыть всё") { _, _ -> pm.userNotes = ""; notesInput.setText(""); pm.clearHistory(); Toast.makeText(this, "Забыла!", Toast.LENGTH_SHORT).show() }.show()
        })

        // Своя модель
        val secModel = section("🎨 Моя модель ${Theme.agentName()}")
        val modelStatus = TextView(this).apply { setTextColor(Pal.muted); setPadding(4, 0, 0, 4) }
        refreshers.add { modelStatus.text = if (ModelPack.active) "Сейчас: «${ModelPack.name}» (${ModelPack.frames.size} кадров)" + (ModelPack.description?.let { " — $it" } ?: "") else "Сейчас: стандартная Мику" }
        secModel.addView(modelStatus)
        secModel.addView(neonBtn("📚 Мои модели (сохранённые)", teal) {
            val lib = ModelPack.library(this)
            if (lib.isEmpty()) { Toast.makeText(this, "Пока пусто: загрузи .json один раз — он сохранится здесь", Toast.LENGTH_LONG).show(); return@neonBtn }
            val cur = ModelPack.activeId(this)
            val names = lib.map { (if (it.id == cur) "✅ " else "🎭 ") + it.name }.toTypedArray()
            MikuDialog.Builder(this).setTitle("Выбери модель агента").setItems(names) { _, i ->
                val err = ModelPack.activate(this, lib[i].id)
                if (err == null) { Toast.makeText(this, "Теперь это «${lib[i].name}»", Toast.LENGTH_SHORT).show(); recreate() } else Toast.makeText(this, err, Toast.LENGTH_LONG).show()
            }.setNeutralButton("Удалить…") { _, _ ->
                MikuDialog.Builder(this).setTitle("Удалить из библиотеки").setItems(lib.map { it.name }.toTypedArray()) { _, j ->
                    ModelPack.removeSaved(this, lib[j].id); Toast.makeText(this, "Удалено", Toast.LENGTH_SHORT).show(); recreate()
                }.show()
            }.setNegativeButton("Закрыть", null).show()
        })
        secModel.addView(neonBtn("📥 Загрузить модель (.json)", pink) { pickModel.launch(arrayOf("application/json", "text/plain", "*/*")) })
        secModel.addView(neonBtn("📋 Скопировать промпт для ИИ (Claude и др.)", teal) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("miku-model-prompt", ModelPack.AI_PROMPT))
            Toast.makeText(this, "Промпт скопирован. Вставь его в чат с ИИ, опиши персонажа и сохрани ответ как .json", Toast.LENGTH_LONG).show()
        })
        secModel.addView(neonBtn("💾 Сохранить шаблон модели", teal) { saveTemplate.launch("my_miku_model.json") })
        secModel.addView(neonBtn("♻ Вернуть стандартную Мику", Color.GRAY) {
            ModelPack.reset(this); recreate()
            Toast.makeText(this, "Стандартная Мику вернулась", Toast.LENGTH_SHORT).show()
        })

        val secSave = section("☁ Резервное копирование и восстановление")
        val lessonsStatus = TextView(this).apply { setTextColor(Pal.muted); setPadding(4, 0, 0, 4) }
        refreshers.add { lessonsStatus.text = "Обучение: ${Lessons.stats(this)}" }
        secSave.addView(lessonsStatus)
        secSave.addView(neonBtn("📤 Экспорт всех данных и ${Theme.agentName()}", teal) { backupWithKeys = true; saveFull.launch("miku_backup.json") })
        secSave.addView(neonBtn("📥 Импорт всех данных и ${Theme.agentName()}", pink) { loadFull.launch(arrayOf("application/json", "text/plain", "*/*")) })
        secSave.addView(neonBtn("🎓 Научить ${Theme.agentName()} правилу", pink) { teachDialog() })
        secSave.addView(neonBtn("🎓 Сохранить обучения в файл", teal) { saveLessons.launch("miku_lessons.json") })
        secSave.addView(neonBtn("🎓 Загрузить обучения из файла", pink) { loadLessons.launch(arrayOf("application/json", "text/plain", "*/*")) })

        // Голос
        val secVoice = section("🎙 Голос ${Theme.agentName()}")
        val voiceStatus = TextView(this).apply { setTextColor(Pal.muted); setPadding(4, 0, 0, 4) }
        refreshers.add { voiceStatus.text = when (VoiceEngine.mode) {
            "builtin" -> "Сейчас: встроенный голос ${Theme.agentName()} (чирпы по буквам + высокий системный голос)"
            "samples" -> "Сейчас: «${VoiceEngine.name}» — свои звуки"
            "http" -> "Сейчас: «${VoiceEngine.name}» — внешний TTS (текст ответов уходит на указанный в файле адрес)"
            else -> "Сейчас: «${VoiceEngine.name}» — системный TTS со своими настройками" } }
        secVoice.addView(voiceStatus)
        secVoice.addView(neonBtn("▶ Проверить голос", pink) {
            if (demoSpeaker == null) demoSpeaker = UndertaleSpeaker(this)
            Handler(Looper.getMainLooper()).postDelayed({ demoSpeaker?.demo() }, 700)
        })
        secVoice.addView(neonBtn("📥 Загрузить голос (.json)", teal) { pickVoice.launch(arrayOf("application/json", "text/plain", "*/*")) })
        secVoice.addView(neonBtn("🎵 Свой звук (wav/mp3/ogg) как голос", teal) { pickVoiceAudio.launch(arrayOf("audio/*")) })
        secVoice.addView(neonBtn("📋 Промпт для ИИ: создать файл голоса", teal) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("miku-voice-prompt", VoiceEngine.AI_PROMPT))
            Toast.makeText(this, "Промпт скопирован. Вставь его в чат с ИИ, опиши голос и сохрани ответ как .json", Toast.LENGTH_LONG).show()
        })
        secVoice.addView(neonBtn("💾 Сохранить шаблон голоса", teal) { saveVoiceTemplate.launch("my_miku_voice.json") })
        secVoice.addView(neonBtn("♻ Вернуть голос ${Theme.agentName()}", Color.GRAY) { VoiceEngine.reset(this); refreshers.forEach { it() }; Toast.makeText(this, "Встроенный голос вернулся", Toast.LENGTH_SHORT).show() })

        // Permissions (нажми, чтобы включить)
        val secLaunch = section("🔐 Разрешения")
        fun statusBtn(label: String, ok: () -> Boolean, fix: () -> Unit) {
            val b = neonBtn(label, teal) { fix() }
            refreshers.add { b.text = (if (ok()) "✅ " else "⚠️ ") + label + (if (ok()) "" else " — нажми, чтобы включить") }
            secLaunch.addView(b)
        }
        statusBtn("Поверх окон", { Settings.canDrawOverlays(this) }) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        statusBtn("Спец. возможности (управление и зрение)", { AssistantAccessibilityService.instance != null }) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        statusBtn("Доступ к уведомлениям", { NotifStore.isEnabled(this) }) { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        statusBtn("Уведомления ${Theme.agentName()} (Android 13+)", { Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED }) {
            if (Build.VERSION.SDK_INT >= 33) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 103)
        }
        statusBtn("API-ключ нейросети", { pm.apiKey.isNotBlank() }) { Toast.makeText(this, "Впиши ключ в разделе ниже", Toast.LENGTH_SHORT).show() }
        statusBtn("Вызов по кнопке питания (Ассистент)", {
            try {
                Settings.Secure.getString(contentResolver, "assistant")?.contains(packageName) == true ||
                    Settings.Secure.getString(contentResolver, "voice_interaction_service")?.contains(packageName) == true
            } catch (_: Exception) { false }
        }) {
            try { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
        }
        secLaunch.addView(neonBtn("⚙️ Автонастройка с Shizuku", pink) { startShizukuAutoSetup() })
        secLaunch.addView(neonBtn("⚙️ Автонастройка с root", teal) { runAutoSetup(false) })
        statusBtn("Камера (чтобы ${Theme.agentName()} видела мир)", { ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 102)
            } else {
                Toast.makeText(this, "Камера уже разрешена", Toast.LENGTH_SHORT).show()
            }
        }
        statusBtn("Микрофон (для голосового режима)", { ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            } else {
                Toast.makeText(this, "Микрофон уже разрешён", Toast.LENGTH_SHORT).show()
            }
        }

        scroll.addView(root)

        // ── вкладки: Главная / Модули ──
        val shell = android.widget.FrameLayout(this)
        val pages = android.widget.FrameLayout(this)
        pages.addView(scroll)
        val tabDark = Theme.mix(th.accent, Color.BLACK, 0.8f)
        var modulesPage: View? = null
        fun buildModules() {
            modulesPage?.let { pages.removeView(it) }
            val pg = ModulesUi.build(this, th, PrefsManager(this),
                { pickModule.launch(arrayOf("application/json", "text/plain", "*/*")) },
                { buildModules() })
            pg.background = Style.bg(this@MainActivity)
            pg.visibility = if (modulesPage?.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            modulesPage = pg; pages.addView(pg, 1)
        }
        modulesRebuild = { buildModules() }
        buildModules()
        val tabs = TabBar(this, listOf(Ic.GEAR to "Главная", Ic.PLUG to "Модули"), Pal.accent, Pal.accent, tabDark) { i ->
            val show = if (i == 0) scroll else modulesPage!!; val hide = if (i == 0) modulesPage!! else scroll
            hide.animate().alpha(0f).setDuration(120).withEndAction { hide.visibility = View.GONE; hide.alpha = 1f }.start()
            show.alpha = 0f; show.visibility = View.VISIBLE; show.translationX = if (i == 0) -40f else 40f
            show.animate().alpha(1f).translationX(0f).setDuration(260).start()
        }
        shell.addView(pages, android.widget.FrameLayout.LayoutParams(-1, -1))
        val dd = resources.displayMetrics.density
        shell.addView(tabs, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, (68 * dd).toInt(), Gravity.BOTTOM))
        setContentView(shell)
        UpdateCheck.schedule(this)
        if (intent?.getBooleanExtra(UpdateCheck.EXTRA_OPEN_UPDATE, false) == true) {
            intent.removeExtra(UpdateCheck.EXTRA_OPEN_UPDATE)
            Handler(Looper.getMainLooper()).postDelayed({ if (!isFinishing && !isDestroyed) checkUpdates(pm.githubToken) }, 400)
        }
    }
}
