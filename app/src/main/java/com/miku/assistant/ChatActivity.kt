package com.miku.assistant

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

/** Чат с Мику: история, форматирование ответов, копирование кода, вложения (+). */
class ChatActivity : AppCompatActivity() {
    private lateinit var prefs: PrefsManager
    private lateinit var th: Theme.C
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var attachChip: TextView
    private var busy = false
    private var pendingAttachment: AgentBrain.ChatAttachment? = null
    private var pendingLabel: String = ""
    private var pendingUri: Uri? = null
    private var cameraFile: File? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val pickMedia = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == RESULT_OK && uri != null) {
            pendingUri = uri
            Thread { loadAttachment(uri, null) }.start()
        }
    }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val f = cameraFile
        if (res.resultCode == RESULT_OK && f != null && f.exists() && f.length() > 0) {
            Thread { loadAttachment(null, f) }.start()
        }
    }

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) launchCamera() else Toast.makeText(this, "Нет доступа к камере", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsManager(this)
        th = Theme.compute()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(th.bg0, th.bg1, th.bg2))
            fitsSystemWindows = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        // Верхняя панель: назад, заголовок, очистить историю
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = Button(this).apply {
            text = "←"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 16f
            minWidth = 0; minimumWidth = 0
            Ui.pressFx(this, th.accent, th.cardFill, th.accent, 40f)
            setOnClickListener { finish() }
        }
        bar.addView(back)
        bar.addView(TextView(this).apply {
            text = "💬 Чат с Мику"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(10), 0, dp(10), 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val clear = Button(this).apply {
            text = "Очистить"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 12f
            minWidth = 0; minimumWidth = 0
            Ui.pressFx(this, th.accent, th.cardFill, th.accent, 40f)
            setOnClickListener { confirmClear() }
        }
        bar.addView(clear)
        root.addView(bar)

        // Лента сообщений
        chatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
        scroll = ScrollView(this).apply {
            addView(chatBox)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        root.addView(scroll)

        // Плашка вложения над полем ввода
        attachChip = TextView(this).apply {
            visibility = View.GONE
            textSize = 12f
            setTextColor(Ui.lighten(th.accent, 0.5f))
            background = Ui.shape(th.cardFill, th.stroke, 30f, 2)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { clearAttachment() }
        }
        root.addView(attachChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6)
        })

        // Ввод
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val plus = Button(this).apply {
            text = "+"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 20f
            minWidth = 0; minimumWidth = 0
            Ui.pressFx(this, th.accent, th.cardFill, th.accent, 40f)
            setOnClickListener { showAttachMenu() }
        }
        row.addView(plus)
        input = EditText(this).apply {
            hint = "Сообщение Мику…"
            setHintTextColor(Theme.alpha(Color.WHITE, 0x99))
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 4
            minHeight = dp(44)
            background = Ui.shape(th.cardFill, th.stroke, 40f, 2)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) }
        }
        row.addView(input)
        sendBtn = Button(this).apply {
            text = "➤"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 18f
            minWidth = 0; minimumWidth = 0
            Ui.pressFx(this, th.accent, Ui.tint(th.accent, true), th.accent, 40f)
            setOnClickListener { send() }
        }
        row.addView(sendBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
        root.addView(row)

        setContentView(root)
        loadHistory()
    }

    private fun showAttachMenu() {
        val items = arrayOf("📷 Камера", "🖼️ Галерея", "📁 Файлы")
        AlertDialog.Builder(this)
            .setTitle("Добавить вложение")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                        if (granted) launchCamera() else askCamera.launch(Manifest.permission.CAMERA)
                    }
                    1 -> {
                        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        }
                        try { pickMedia.launch(i) } catch (_: Exception) { Toast.makeText(this, "Не открылось", Toast.LENGTH_SHORT).show() }
                    }
                    else -> {
                        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                        try { pickMedia.launch(i) } catch (_: Exception) { Toast.makeText(this, "Не открылось", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun launchCamera() {
        try {
            val dir = File(cacheDir, "chat").apply { mkdirs() }
            val f = File(dir, "photo_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
            cameraFile = f
            val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            takePhoto.launch(i)
        } catch (_: Exception) {
            Toast.makeText(this, "Камера недоступна", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadAttachment(uri: Uri?, file: File?) {
        try {
            val name: String
            val mime: String
            val bytes: ByteArray
            if (file != null) {
                name = "Фото.jpg"
                mime = "image/jpeg"
                bytes = file.readBytes()
            } else if (uri != null) {
                name = queryName(uri) ?: "Файл"
                mime = contentResolver.getType(uri) ?: guessMime(name)
                bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("нет данных")
            } else return
            val att = if (mime.startsWith("image/")) {
                val b64 = imageToBase64(bytes)
                if (b64 == null) throw IllegalStateException("не удалось открыть картинку")
                AgentBrain.ChatAttachment(name, mime, base64 = b64)
            } else if (isTextLike(name, mime)) {
                val t = String(bytes, Charsets.UTF_8)
                AgentBrain.ChatAttachment(name, mime, textContent = t.take(20000))
            } else {
                AgentBrain.ChatAttachment(name, mime)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                pendingAttachment = att
                pendingLabel = "📎 $name  ✕"
                attachChip.text = pendingLabel
                attachChip.visibility = View.VISIBLE
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(this, "Не удалось прикрепить: ${e.message.orEmpty().take(60)}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun queryName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) { null }
    }

    private fun guessMime(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "txt", "log" -> "text/plain"
            "md" -> "text/markdown"
            "json" -> "application/json"
            "csv" -> "text/csv"
            "xml" -> "text/xml"
            "html", "htm" -> "text/html"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    private fun isTextLike(name: String, mime: String): Boolean {
        if (mime.startsWith("text/")) return true
        if (mime in listOf("application/json", "application/xml", "application/javascript")) return true
        return name.substringAfterLast('.', "").lowercase() in setOf(
            "txt", "md", "json", "csv", "xml", "kt", "java", "py", "js", "ts", "html", "css", "yaml", "yml", "ini", "cfg", "conf", "log", "sh", "bat", "gradle", "properties"
        )
    }

    private fun imageToBase64(bytes: ByteArray): String? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sample = 1
            var w = opts.outWidth
            var h = opts.outHeight
            while (w / sample > 1280 || h / sample > 1280) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2) ?: return null
            val maxSide = maxOf(bmp.width, bmp.height)
            if (maxSide > 1280) {
                val k = 1280f / maxSide
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) { null }
    }

    private fun clearAttachment() {
        pendingAttachment = null
        pendingLabel = ""
        pendingUri = null
        attachChip.visibility = View.GONE
        attachChip.text = ""
    }

    private fun loadHistory() {
        chatBox.removeAllViews()
        val log = prefs.getChatLog()
        if (log.isEmpty()) {
            addBubble("miku", "Привет! Я Мику 💚 Напиши мне что-нибудь — я отвечу. История чата сохраняется, а код в ответах можно скопировать одной кнопкой. Нажми «+», чтобы прислать мне фото или файл.")
        } else {
            log.forEach { addBubble(it.first, it.second) }
        }
        scrollToBottom()
    }

    private fun scrollToBottom() {
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addBubble(role: String, text: String): View {
        val isUser = role == "user"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5); bottomMargin = dp(5)
            }
        }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.shape(
                if (isUser) Ui.tint(th.accent, true) else th.cardFill,
                if (isUser) th.accent else th.stroke,
                40f, 2
            )
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnLongClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("miku-chat", text))
                Toast.makeText(this@ChatActivity, "Сообщение скопировано", Toast.LENGTH_SHORT).show()
                true
            }
        }
        val maxW = (resources.displayMetrics.widthPixels * 0.84f).toInt() - dp(30)
        if (isUser) {
            bubble.addView(TextView(this).apply {
                this.text = text
                textSize = 15f
                setTextColor(Color.WHITE)
                setLineSpacing(0f, 1.15f)
                maxWidth = maxW
            })
        } else {
            bubble.addView(ChatUi.render(this, th, text, maxW))
        }
        row.addView(bubble, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        chatBox.addView(row)
        return row
    }

    private fun append(role: String, text: String) {
        prefs.appendChat(role, text)
        addBubble(role, text)
        scrollToBottom()
    }

    private fun send() {
        if (busy) return
        val text = input.text.toString().trim()
        val att = pendingAttachment
        if (text.isEmpty() && att == null) return
        input.setText("")
        clearAttachment()
        val display = buildString {
            if (att != null) append("📎 ${att.name}\n")
            append(text.ifBlank { if (att != null) "" else text })
        }.trimEnd()
        append("user", display.ifBlank { "📎 ${att?.name.orEmpty()}" })
        busy = true
        sendBtn.isEnabled = false
        sendBtn.alpha = 0.5f
        val typing = addBubble("miku", "…")
        scrollToBottom()
        val history = prefs.getChatLog().dropLast(1)
        val attachments = listOfNotNull(att)
        Thread {
            val reply = AgentBrain.chatReply(prefs, history, text.ifBlank { "Посмотри вложение" }, attachments)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                chatBox.removeView(typing)
                busy = false
                sendBtn.isEnabled = true
                sendBtn.alpha = 1f
                append("miku", reply)
            }
        }.start()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Очистить историю чата?")
            .setMessage("Все сообщения этого чата будут удалены.")
            .setPositiveButton("Очистить") { _, _ ->
                prefs.clearChat()
                loadHistory()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
