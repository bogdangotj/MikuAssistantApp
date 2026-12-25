package com.miku.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Чат с Мику: история, форматирование ответов, копирование кода. */
class ChatActivity : AppCompatActivity() {
    private lateinit var prefs: PrefsManager
    private lateinit var th: Theme.C
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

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

        // Ввод
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = "Сообщение Мику…"
            setHintTextColor(Theme.alpha(Color.WHITE, 0x99))
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 4
            minHeight = dp(44)
            background = Ui.shape(th.cardFill, th.stroke, 40f, 2)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(input)
        sendBtn = Button(this).apply {
            text = "➤"; isAllCaps = false; setTextColor(Color.WHITE); textSize = 18f
            minWidth = 0; minimumWidth = 0
            Ui.pressFx(this, th.accent, Ui.tint(th.accent, true), th.accent, 40f)
            setOnClickListener { send() }
        }
        row.addView(sendBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        root.addView(row)

        setContentView(root)
        loadHistory()
    }

    private fun loadHistory() {
        chatBox.removeAllViews()
        val log = prefs.getChatLog()
        if (log.isEmpty()) {
            addBubble("miku", "Привет! Я Мику 💚 Напиши мне что-нибудь — я отвечу. История чата сохраняется, а код в ответах можно скопировать одной кнопкой.")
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
                setTextIsSelectable(true)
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
        if (text.isEmpty()) return
        input.setText("")
        append("user", text)
        busy = true
        sendBtn.isEnabled = false
        sendBtn.alpha = 0.5f
        val typing = addBubble("miku", "…")
        scrollToBottom()
        val history = prefs.getChatLog().dropLast(1)
        Thread {
            val reply = AgentBrain.chatReply(prefs, history, text)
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
