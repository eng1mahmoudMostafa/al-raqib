package org.alraqib

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal object RaqibUi {
    val navy = Color.rgb(15, 15, 15)
    val card = Color.rgb(24, 24, 24)
    val tile = Color.rgb(32, 32, 32)
    val hero = Color.rgb(21, 21, 21)
    val edge = 0x44ffffff
    val accent = Color.rgb(34, 197, 94)
    val alert = Color.rgb(239, 68, 68)
    val ink = Color.rgb(249, 249, 249)
    val muted = Color.rgb(197, 197, 197)
    private val onAccent = Color.rgb(9, 26, 16)
    fun Context.px(n: Int) = (n * resources.displayMetrics.density).toInt()
    fun shape(context: Context, fill: Int, radius: Int = 20, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill); cornerRadius = with(context) { px(radius).toFloat() }; setStroke(with(context) { px(1) }, stroke)
    }
    fun text(view: TextView, size: Float, strong: Boolean = false, color: Int = ink) = view.apply {
        textSize = size; textDirection = View.TEXT_DIRECTION_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setTextColor(color); typeface = Typeface.create(context.resources.getFont(R.font.cairo), if (strong) 720 else 430, false)
    }
    fun action(button: Button, primary: Boolean = false, outline: Boolean = false) = button.apply {
        text(this, 14f, true)
        gravity = android.view.Gravity.CENTER
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        isAllCaps = false
        val fill = if (primary) accent else if (outline) Color.TRANSPARENT else tile
        val colors = intArrayOf(if (primary) onAccent else if (outline) accent else ink, muted)
        setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()), colors))
        val active = shape(context, fill, 24, if (outline) edge else Color.TRANSPARENT)
        val drawable = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), shape(context, card, 24, edge))
            addState(intArrayOf(), RippleDrawable(ColorStateList.valueOf(0x44ffffff), active, null))
        }
        backgroundTintList = null; background = drawable
        with(context) { minimumHeight = px(48); setPadding(px(12), px(6), px(12), px(6)) }
    }
    fun section(parent: LinearLayout, tint: Int = card): LinearLayout = LinearLayout(parent.context).apply {
        val c = context
        orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
        background = shape(c, tint, 22, edge)
        val section = this
        with(c) {
            section.setPadding(px(16), px(12), px(16), px(12))
            parent.addView(section, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) })
        }
    }
    private val latin = Regex("[A-Za-z0-9][A-Za-z0-9.,/:_%-]*(?: [A-Za-z0-9][A-Za-z0-9.,/:_%-]*)*")
    fun rtl(value: CharSequence): String = latin.replace(value.toString()) { "\u2066${it.value}\u2069" }
}
