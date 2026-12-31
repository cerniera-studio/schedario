package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha

/** What the files under it are sorted by. Tapped, it chooses all of them. */
class Heading(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density; var word = ""; private set
    private var said = ""; var group = -1; private set
    init { isClickable = true; isFocusable = true }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    fun show(g: Int, name: String, sub: String) { group = g; word = name; said = sub; contentDescription = "$name, $sub. Choose all of them"; invalidate() }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val on = isPressed || isFocused; val a = context.ink(context.sp(15.5f), if (on) Tint.ink else Tint.champ, 500); val b = context.ink(context.sp(14f), Tint.mute); val y = h - 9 * d - a.descent(); val sw = b.measureText(said)
        // Beside others on one line there's only room for its name
        c.drawText(TextUtils.ellipsize(word, a, w, TextUtils.TruncateAt.END).toString(), 0f, y, a); if (a.measureText(word) + sw + 14 * d < w) c.drawText(said, w - sw, y, b)
    }
}

/** One line of a page: headings side by side, or as many things as there are columns. */
class Strip(ctx: Context) : ViewGroup(ctx) {
    /** What a line holds and how it is set: [cols] across, [gap] between, [high] each, [below] left clear under them. */
    class Set(val l: Guide.Line, val cols: Int, val way: Cell.Way, val gap: Int, val high: Int, val below: Int) { val tall get() = high + below }
    var line: Set? = null; private set
    val cells get() = (0 until childCount).mapNotNull { getChildAt(it) as? Cell }.filter { it.visibility == VISIBLE }
    init { clipChildren = false }
    fun set(s: Set, make: () -> View, fill: (View, Guide.Slot) -> Unit) { line = s; while (childCount < s.l.slots.size) addView(make()); for (i in 0 until childCount) { val v = getChildAt(i); val q = s.l.slots.getOrNull(i); v.visibility = if (q == null) GONE else VISIBLE; if (q != null) fill(v, q) }; requestLayout() }
    private fun wide(w: Int, s: Set) = (w - s.gap * (s.cols - 1)).toFloat() / s.cols
    override fun onMeasure(ws: Int, hs: Int) { val w = MeasureSpec.getSize(ws); val s = line ?: return setMeasuredDimension(w, 0); val one = wide(w, s); s.l.slots.forEachIndexed { i, q -> getChildAt(i)?.measure(MeasureSpec.makeMeasureSpec((one * q.wide + s.gap * (q.wide - 1)).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s.high, MeasureSpec.EXACTLY)) }; setMeasuredDimension(w, s.tall) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { val s = line ?: return; val one = wide(r - l, s); s.l.slots.forEachIndexed { i, q -> getChildAt(i)?.let { v -> val x = Math.round(q.col * (one + s.gap)); v.layout(x, 0, x + v.measuredWidth, s.high) } } }
}

/**
 * The scroll handle (Mechack, 28 Dec 2026): a bead of light at the side of a long page. Held, it says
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
        val h = height / 2f; val x = width - 7 * d; val w = (if (held) 6 else 4) * d; p.reset(); p.isAntiAlias = true; p.color = withAlpha(Tint.champ, if (held) 1f else .75f); if (held) p.setShadowLayer(10 * d, 0f, 0f, withAlpha(Tint.champ, .7f)); c.drawRoundRect(x - w, h - 21 * d, x, h + 21 * d, w, w, p); p.clearShadowLayer()
        if (held && word.isNotEmpty()) { val f = Tint.foil; val t = context.ink(context.sp(17f), Tint.onFoil, 500); val s = TextUtils.ellipsize(word, t, width - 74 * d, TextUtils.TruncateAt.END).toString(); val tw = t.measureText(s); val r = x - 24 * d; p.color = f[1]; c.drawRoundRect(r - tw - 32 * d, h - 22 * d, r, h + 22 * d, 22 * d, 22 * d, p); c.drawText(s, r - tw - 16 * d, h - (t.ascent() + t.descent()) / 2, t) }
    }
}
