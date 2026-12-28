package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.cerniera.kit.Kit
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha

/** A guide card between the files: what they're sorted by. Tapped, it chooses everything under it. */
class Heading(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(); var word = ""; private set; private var said = ""; var group = -1; private set; private var inset = 0f
    init { isClickable = true; isFocusable = true }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    fun show(g: Int, name: String, sub: String, clear: Float) { group = g; word = name; said = sub; inset = clear; contentDescription = "$name, $sub. Choose all of them"; invalidate() }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); c.drawColor(Kit.GROUND); if (isPressed || isFocused) { p.color = Kit.HAIRLINE; c.drawRect(0f, 0f, w, h, p) }
        val a = context.ink(context.sp(15.5f), Kit.CHAMPAGNE, 500); val b = context.ink(context.sp(13.5f), Kit.MUTED); val y = h - 10 * d - a.descent(); val sw = b.measureText(said); val room = w - inset
        // Beside others on one line there's only room for its name
        val both = a.measureText(word) + sw + 14 * d < room; c.drawText(TextUtils.ellipsize(word, a, w, TextUtils.TruncateAt.END).toString(), 0f, y, a); if (both) c.drawText(said, room - sw, y, b)
        p.color = Kit.HAIRLINE; c.drawRect(0f, h - d, w, h, p); p.color = Kit.CHAMPAGNE; c.drawRect(0f, h - 2 * d, 26 * d, h, p)
    }
}

/** One line of a folder's page: headings side by side, or as many files as there are columns. */
class Strip(ctx: Context) : ViewGroup(ctx) {
    var line: Guide.Line? = null; private set
    private var cols = 1; private var gap = 0; private var high = 0; private var below = 0
    val cells get() = (0 until childCount).mapNotNull { getChildAt(it) as? Cell }.filter { it.visibility == VISIBLE }
    val heads get() = (0 until childCount).mapNotNull { getChildAt(it) as? Heading }.filter { it.visibility == VISIBLE }

    fun set(l: Guide.Line, columns: Int, between: Int, tall: Int, under: Int, make: () -> View, fill: (View, Guide.Slot) -> Unit) {
        line = l; cols = columns; gap = between; high = tall; below = under
        while (childCount < l.slots.size) addView(make()); for (i in 0 until childCount) { val v = getChildAt(i); val s = l.slots.getOrNull(i); v.visibility = if (s == null) GONE else VISIBLE; if (s != null) fill(v, s) }
        requestLayout()
    }
    private fun wide(w: Int) = (w - gap * (cols - 1)).toFloat() / cols
    override fun onMeasure(ws: Int, hs: Int) { val w = MeasureSpec.getSize(ws); val one = wide(w); line?.slots?.forEachIndexed { i, s -> getChildAt(i)?.measure(MeasureSpec.makeMeasureSpec((one * s.wide + gap * (s.wide - 1)).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(high, MeasureSpec.EXACTLY)) }; setMeasuredDimension(w, high + below) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { val one = wide(r - l); line?.slots?.forEachIndexed { i, s -> getChildAt(i)?.let { v -> val x = Math.round(s.col * (one + gap)); v.layout(x, 0, x + v.measuredWidth, high) } } }
}

/**
 * The scroll handle (Mechack, 28 Dec 2026): the cards' own edges, at the side of a long folder. Held, it says
 * where in the folder it has got to: the date, the letter or the size.
 */
class Rail(ctx: Context, private val calls: Calls) : View(ctx) {
    interface Calls { fun to(share: Float); fun says(): String; fun range(): Float }
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var held = false; private var y0 = 0f; private var t0 = 0f; private var word = ""
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; visibility = INVISIBLE }
    val busy get() = held
    fun at(share: Float) { if (!held) translationY = share * calls.range() }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val y = e.rawY
        when (e.actionMasked) {
            // Only the handle itself takes the finger; the rest of its strip is the words it shows
            MotionEvent.ACTION_DOWN -> { if (e.x < width - 44 * d) return false; held = true; y0 = y; t0 = translationY; parent?.requestDisallowInterceptTouchEvent(true); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); word = calls.says(); invalidate() }
            MotionEvent.ACTION_MOVE -> if (held) { val r = maxOf(1f, calls.range()); translationY = (t0 + y - y0).coerceIn(0f, r); calls.to(translationY / r); val w = calls.says(); if (w != word) { word = w; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { held = false; invalidate() }
        }
        return true
    }
    override fun onDraw(c: Canvas) {
        val h = height / 2f; val x = width - 6 * d; p.color = withAlpha(Kit.CHAMPAGNE, if (held) 1f else .8f); for (i in -2..2) c.drawRect(x - (if (held) 18 else 12) * d, h + i * 7 * d, x, h + i * 7 * d + 1.5f * d, p)
        if (held && word.isNotEmpty()) { val t = context.ink(context.sp(17f), Kit.GROUND, 500); val w = TextUtils.ellipsize(word, t, width - 74 * d, TextUtils.TruncateAt.END).toString(); val tw = t.measureText(w); val r = x - 30 * d; p.color = Kit.CHAMPAGNE; c.drawRect(r - tw - 24 * d, h - 21 * d, r, h + 21 * d, p); c.drawText(w, r - tw - 12 * d, h - (t.ascent() + t.descent()) / 2, t) }
    }
}
