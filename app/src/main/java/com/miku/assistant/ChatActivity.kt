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
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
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

/** Чат с Мику: история, форматирование ответов, копирование кода, вложения (+), голосовой ввод. */
class ChatActivity : AppCompatActivity() {
    private lateinit var prefs: PrefsManager
    private lateinit var th: Theme.C
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var micBtn: Button
    private lateinit var attachChip: TextView
    private var busy = false
    private var pendingAttachment: AgentBrain.ChatAttachment? = null
    private var pendingImagePath: String = ""
    private var cameraFile: File? = null
    private var recognizer: SpeechRecognizer? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val pickMedia = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == RESULT_OK && uri != null) {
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

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startListening() else Toast.makeText(this, "Нет доступа к микрофону", Toast.LENGTH_SHORT).show()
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
            text = "💬 Чат с ${Theme.agentName()}"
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
            hint = "Сообщение ${Theme.agentName()}…"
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
        micBtn = Button(this).apply {
            text = "🎤"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 16f
            minWidth = 0; minimumWidth = 0
            Ui.pressFx(this, th.accent, th.cardFill, th.accent, 40f)
            setOnClickListener { toggleVoiceInput() }
        }
        row.addView(micBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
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

    override fun onDestroy() {
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        super.onDestroy()
    }

    // ---------- Голосовой ввод ----------

    private fun toggleVoiceInput() {
        if (recognizer != null) {
            try { recognizer?.stopListening() } catch (_: Exception) {}
            resetMic()
            return
        }
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) { askMic.launch(Manifest.permission.RECORD_AUDIO); return }
        startListening()
    }

    private fun resetMic() {
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        micBtn.text = "🎤"
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Голосовой ввод недоступен на этом устройстве", Toast.LENGTH_SHORT).show()
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { micBtn.text = "⏹" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    resetMic()
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не расслышала, попробуй ещё раз"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет доступа к микрофону"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Сервис распознавания недоступен, проверь интернет"
                        else -> "Не расслышала (код $error)"
                    }
                    Toast.makeText(this@ChatActivity, msg, Toast.LENGTH_SHORT).show()
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    resetMic()
                    if (text.isNotBlank()) {
                        val old = input.text.toString().trim()
                        input.setText(if (old.isEmpty()) text else "$old $text")
                        input.setSelection(input.text.length)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        recognizer?.startListening(i)
        micBtn.text = "⏹"
    }

    // ---------- Вложения ----------

    private fun showAttachMenu() {
        val items = arrayOf("📷 Камера", "🖼️ Галерея", "📁 Файлы")
        MikuDialog.Builder(this)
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
            var imgPath = ""
            val att = if (mime.startsWith("image/")) {
                val jpg = imageToCompressedJpeg(bytes) ?: throw IllegalStateException("не удалось открыть картинку")
                val out = File(prefs.chatImageDir(), "img_${System.currentTimeMillis()}.jpg")
                out.writeBytes(jpg)
                imgPath = out.absolutePath
                AgentBrain.ChatAttachment(name, "image/jpeg", base64 = Base64.encodeToString(jpg, Base64.NO_WRAP))
            } else if (isTextLike(name, mime)) {
                val t = String(bytes, Charsets.UTF_8)
                AgentBrain.ChatAttachment(name, mime, textContent = t.take(20000))
            } else {
                AgentBrain.ChatAttachment(name, mime)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                pendingAttachment = att
                pendingImagePath = imgPath
                attachChip.text = if (imgPath.isNotEmpty()) "🖼 Фото  ✕" else "📎 $name  ✕"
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

    /** Сжатая JPEG-картинка до 1280 px по большей стороне. */
    private fun imageToCompressedJpeg(bytes: ByteArray): ByteArray? {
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
            out.toByteArray()
        } catch (_: Exception) { null }
    }

    private fun clearAttachment() {
        pendingAttachment = null
        pendingImagePath = ""
        attachChip.visibility = View.GONE
        attachChip.text = ""
    }

    // ---------- Лента ----------

    private fun loadHistory() {
        chatBox.removeAllViews()
        val log = prefs.getChatMessages()
        if (log.isEmpty()) {
            addBubble("miku", "Привет! Я ${Theme.agentName()} 💚 Напиши мне что-нибудь — я отвечу. История чата сохраняется, а код в ответах можно скопировать одной кнопкой. Нажми «+», чтобы прислать мне фото или файл, или 🎤 — чтобы сказать голосом.", "")
        } else {
            log.forEach { addBubble(it.role, it.text, it.image) }
        }
        scrollToBottom()
    }

    private fun scrollToBottom() {
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun loadThumbnail(path: String, maxW: Int): Bitmap? {
        return try {
            val f = File(path)
            if (!f.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxW) sample *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, o)
        } catch (_: Exception) { null }
    }

    private fun addBubble(role: String, text: String, image: String = ""): View {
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
                val copyText = text.ifBlank { image }
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("miku-chat", copyText))
                Toast.makeText(this@ChatActivity, if (text.isBlank()) "Путь к фото скопирован" else "Сообщение скопировано", Toast.LENGTH_SHORT).show()
                true
            }
        }
        val maxW = (resources.displayMetrics.widthPixels * 0.84f).toInt() - dp(30)
        if (image.isNotBlank()) {
            val bmp = loadThumbnail(image, dp(220))
            if (bmp != null) {
                val imgW = minOf(bmp.width, maxW).coerceAtLeast(dp(80))
                val imgH = (bmp.height.toFloat() * imgW / bmp.width).toInt().coerceAtLeast(1)
                bubble.addView(ImageView(this).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(imgW, imgH).apply {
                        if (text.isNotBlank() || !isUser) bottomMargin = dp(6)
                    }
                })
            }
        }
        if (isUser) {
            if (text.isNotBlank()) bubble.addView(TextView(this).apply {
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

    private fun append(role: String, text: String, image: String = "") {
        prefs.appendChat(role, text, image)
        addBubble(role, text, image)
        scrollToBottom()
    }

    private fun send() {
        if (busy) return
        val text = input.text.toString().trim()
        val att = pendingAttachment
        if (text.isEmpty() && att == null) return
        input.setText("")
        val imgPath = pendingImagePath
        clearAttachment()
        val display = when {
            att == null -> text
            imgPath.isNotBlank() -> text
            else -> ("📎 ${att.name}" + if (text.isNotBlank()) "\n$text" else "")
        }
        append("user", display, imgPath)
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
        MikuDialog.Builder(this)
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
