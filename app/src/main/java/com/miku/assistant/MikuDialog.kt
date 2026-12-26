package com.miku.assistant

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Диалог в стиле приложения: тёмная карточка с акцентом текущей темы Мику. */
class MikuDialog private constructor(
    ctx: Context,
    private val titleText: String,
    private val messageText: String,
    private val items: Array<String>?,
    private val itemClick: DialogInterface.OnClickListener?,
    private val content: View?,
    private val buttons: List<Btn>,
    private val dismissListener: DialogInterface.OnDismissListener?,
    cancelable: Boolean
) : Dialog(ctx) {

    class Btn(val text: String, val primary: Boolean, val listener: DialogInterface.OnClickListener?)

    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCancelable(cancelable)
        val th = Theme.compute()
        val accent = th.accent
        val pink = th.accent2
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(th.heroFill, Theme.mix(th.heroFill, Color.BLACK, 0.35f))
            ).apply { cornerRadius = dp(36f).toFloat(); setStroke(dp(2.5f), Theme.alpha(accent, 0xB0)) }
            setPadding(dp(26f), dp(24f), dp(26f), dp(22f))
        }
        card.addView(View(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(accent, pink)).apply {
                cornerRadius = dp(4f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(56f), dp(7f)).apply { bottomMargin = dp(14f) }
        })
        if (titleText.isNotBlank()) {
            card.addView(TextView(ctx).apply {
                text = titleText
                setTextColor(Color.WHITE)
                textSize = 18.5f
                typeface = Typeface.DEFAULT_BOLD
                setLineSpacing(0f, 1.15f)
            })
        }
        if (messageText.isNotBlank()) {
            val tv = TextView(ctx).apply {
                text = messageText
                setTextColor(Color.parseColor("#E2EEF2"))
                textSize = 14.5f
                setLineSpacing(dp(2f).toFloat(), 1.15f)
                if (titleText.isNotBlank()) setPadding(0, dp(10f), 0, 0)
                Linkify.addLinks(this, Linkify.WEB_URLS)
            }
            val sv = ScrollView(ctx).apply { addView(tv) }
            card.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        items?.forEachIndexed { i, s ->
            val row = TextView(ctx).apply {
                text = s
                setTextColor(Ui.lighten(accent, 0.55f))
                textSize = 15f
                setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
                isClickable = true
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Ui.tint(accent), Ui.tint(accent, true))).apply {
                    cornerRadius = dp(18f).toFloat()
                    setStroke(dp(1.5f), Theme.alpha(accent, 0x66))
                }
                setOnClickListener {
                    dismiss()
                    itemClick?.onClick(this@MikuDialog, i)
                }
            }
            card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(if (i == 0) 14f else 8f)
            })
        }
        content?.let { v ->
            card.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14f)
            })
        }
        if (buttons.isNotEmpty()) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20f) }
            }
            for ((idx, b) in buttons.withIndex()) {
                val tv = TextView(ctx).apply {
                    text = b.text
                    textSize = 14.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(18f), dp(11f), dp(18f), dp(11f))
                    isClickable = true
                    if (b.primary) {
                        setTextColor(Color.WHITE)
                        background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(Ui.lighten(accent, 0.05f), Ui.darken(accent, 0.5f))
                        ).apply { cornerRadius = dp(22f).toFloat(); setStroke(dp(1.5f), Ui.lighten(accent, 0.25f)) }
                    } else {
                        setTextColor(Ui.lighten(accent, 0.55f))
                        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Ui.tint(accent, true), Ui.tint(accent))).apply {
                            cornerRadius = dp(22f).toFloat()
                            setStroke(dp(1.5f), Theme.alpha(accent, 0x66))
                        }
                    }
                    setOnClickListener {
                        dismiss()
                        b.listener?.onClick(this@MikuDialog, -1)
                    }
                }
                row.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) leftMargin = dp(10f)
                })
            }
            card.addView(row)
        }
        setContentView(card)
        setOnDismissListener { dismissListener?.onDismiss(this) }
    }

    override fun onStart() {
        super.onStart()
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val w = (context.resources.displayMetrics.widthPixels * 0.90f).toInt()
            setLayout(w, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
    }

    class Builder(private val ctx: Context) {
        private var title = ""
        private var message = ""
        private var items: Array<String>? = null
        private var itemClick: DialogInterface.OnClickListener? = null
        private var content: View? = null
        private var posText: String? = null
        private var posClick: DialogInterface.OnClickListener? = null
        private var negText: String? = null
        private var negClick: DialogInterface.OnClickListener? = null
        private var neuText: String? = null
        private var neuClick: DialogInterface.OnClickListener? = null
        private var cancelable = true
        private var dismissListener: DialogInterface.OnDismissListener? = null

        fun setTitle(t: CharSequence?): Builder { title = t?.toString() ?: ""; return this }
        fun setMessage(m: CharSequence?): Builder { message = m?.toString() ?: ""; return this }
        fun setItems(items: Array<out CharSequence>?, listener: DialogInterface.OnClickListener?): Builder {
            this.items = items?.map { it.toString() }?.toTypedArray()
            this.itemClick = listener
            return this
        }
        fun setView(v: View?): Builder { content = v; return this }
        fun setPositiveButton(t: CharSequence?, l: DialogInterface.OnClickListener?): Builder { posText = t?.toString() ?: "Ок"; posClick = l; return this }
        fun setNegativeButton(t: CharSequence?, l: DialogInterface.OnClickListener?): Builder { negText = t?.toString(); negClick = l; return this }
        fun setNeutralButton(t: CharSequence?, l: DialogInterface.OnClickListener?): Builder { neuText = t?.toString(); neuClick = l; return this }
        fun setCancelable(c: Boolean): Builder { cancelable = c; return this }
        fun setOnDismissListener(l: DialogInterface.OnDismissListener?): Builder { dismissListener = l; return this }

        fun show(): MikuDialog {
            val btns = mutableListOf<Btn>()
            neuText?.let { btns.add(Btn(it, false, neuClick)) }
            negText?.let { btns.add(Btn(it, false, negClick)) }
            posText?.let { btns.add(Btn(it, true, posClick)) }
            val d = MikuDialog(ctx, title, message, items, itemClick, content, btns, dismissListener, cancelable)
            d.show()
            return d
        }
    }
}
