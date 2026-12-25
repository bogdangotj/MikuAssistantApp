package com.miku.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Простое форматирование ответов Мику в чате: **жирный**, *курсив*, `код`, блоки ```кода```. */
object ChatUi {
    private val INLINE = Regex("`([^`\\n]+)`|\\*\\*(.+?)\\*\\*|__(.+?)__|\\*(.+?)\\*|_(.+?)_|~~(.+?)~~", RegexOption.DOT_MATCHES_ALL)
    private val HEADING = Regex("^\\s{0,3}#{1,6}\\s+(.*)$")

    fun render(ctx: Context, th: Theme.C, text: String, maxWidth: Int): View {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val src = text.replace("\r\n", "\n")
        var i = 0
        while (i < src.length) {
            val start = src.indexOf("```", i)
            if (start < 0) {
                addText(ctx, th, col, src.substring(i).trim('\n'), maxWidth)
                break
            }
            val before = src.substring(i, start).trim('\n')
            if (before.isNotBlank()) addText(ctx, th, col, before, maxWidth)
            val end = src.indexOf("```", start + 3)
            val block = if (end < 0) src.substring(start + 3) else src.substring(start + 3, end)
            val nl = block.indexOf('\n')
            val lang = if (nl >= 0) block.substring(0, nl).trim().take(24) else ""
            val code = (if (nl >= 0) block.substring(nl + 1) else block).trimEnd()
            col.addView(codeBlock(ctx, th, lang, code, maxWidth))
            i = if (end < 0) src.length else end + 3
        }
        return col
    }

    private fun addText(ctx: Context, th: Theme.C, col: LinearLayout, raw: String, maxWidth: Int) {
        if (raw.isBlank()) return
        // Заголовки: строки, начинающиеся с #, делаем жирными без решёток
        val text = raw.split("\n").joinToString("\n") { line ->
            val m = HEADING.find(line)
            if (m != null) "**${m.groupValues[1].trim()}**" else line
        }
        val sp = SpannableStringBuilder()
        var last = 0
        for (m in INLINE.findAll(text)) {
            if (m.range.first > last) sp.append(text.substring(last, m.range.first))
            val g = m.groupValues
            val start = sp.length
            when {
                g[1].isNotEmpty() -> {
                    sp.append(g[1])
                    sp.setSpan(TypefaceSpan("monospace"), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(BackgroundColorSpan(Theme.alpha(th.accent, 0x55)), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(ForegroundColorSpan(Ui.lighten(th.accent, 0.75f)), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[2].isNotEmpty() -> { sp.append(g[2]); sp.setSpan(StyleSpan(Typeface.BOLD), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                g[3].isNotEmpty() -> { sp.append(g[3]); sp.setSpan(StyleSpan(Typeface.BOLD), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                g[4].isNotEmpty() -> { sp.append(g[4]); sp.setSpan(StyleSpan(Typeface.ITALIC), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                g[5].isNotEmpty() -> { sp.append(g[5]); sp.setSpan(StyleSpan(Typeface.ITALIC), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                g[6].isNotEmpty() -> { sp.append(g[6]); sp.setSpan(StrikethroughSpan(), start, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
            last = m.range.last + 1
        }
        if (last < text.length) sp.append(text.substring(last))
        col.addView(TextView(ctx).apply {
            setText(sp, TextView.BufferType.SPANNABLE)
            textSize = 15f
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 1.15f)
            this.maxWidth = maxWidth
            setTextIsSelectable(true)
        })
    }

    private fun codeBlock(ctx: Context, th: Theme.C, lang: String, code: String, maxWidth: Int): View {
        val d = ctx.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.shape(Color.parseColor("#11181C"), Theme.alpha(th.accent, 0x66), 14f * d, 2)
            setPadding(px(12), px(8), px(12), px(10))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = px(4); bottomMargin = px(4)
            }
        }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply {
            text = if (lang.isBlank()) "код" else lang
            textSize = 11f
            setTextColor(Theme.alpha(Color.WHITE, 0x99))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(ctx).apply {
            text = "📋 Копировать"
            textSize = 12f
            setTextColor(Ui.lighten(th.accent, 0.5f))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(px(8), px(4), px(8), px(4))
            setOnClickListener {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("miku-code", code))
                Toast.makeText(ctx, "Код скопирован", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(head)
        val hsv = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(maxWidth.coerceAtLeast(px(120)), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        hsv.addView(TextView(ctx).apply {
            text = code
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#E6F7F5"))
            setTextIsSelectable(true)
        })
        box.addView(hsv)
        return box
    }
}
