package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun View.tapped(f: () -> Unit) { isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); f() } }

/**
 * The first thing seen (Mechack, 28 Dec 2026: "a landing/home screen that welcomes"): the day, a greeting, what's
 * free and what that means, the ways in by type, and his latest pictures. The drawer itself stands below it.
 * It fits itself: fullest first, then a step tighter until the drawer has room to be read.
 */
class Home(ctx: Context, private val go: (String) -> Unit, private val see: (Item) -> Unit, private val clear: () -> Unit) : LinearLayout(ctx) {
    private val eye = ctx.text("", 12.5f, Kit.CHAMPAGNE, 600).apply { letterSpacing = .14f; isSingleLine = true }
    private val hail = ctx.text("", 38f, Kit.INK, displayFace = true).apply { isSingleLine = true; includeFontPadding = false; isAccessibilityHeading = true; setPadding(0, ctx.px(2), 0, 0) }
    private val fig = ctx.text("", 74f, Kit.INK, displayFace = true).apply { isSingleLine = true; includeFontPadding = false }
    private val unit = ctx.text("", 18f, Kit.INK).apply { isSingleLine = true; includeFontPadding = false }
    private val room = ctx.text("Make room", 15.5f, Kit.CHAMPAGNE, 500).apply { isSingleLine = true; gravity = Gravity.BOTTOM or Gravity.END; includeFontPadding = false; minHeight = ctx.px(48); setPadding(ctx.px(14), 0, 0, 0); tapped(clear) }
    private val figure = LinearLayout(ctx).apply { gravity = Gravity.BOTTOM; isBaselineAligned = false; addView(fig); addView(unit); addView(View(ctx), LayoutParams(0, 1, 1f)); addView(room) }
    private val rule = View(ctx)
    private class Way(val id: String, val word: String, val mark: Mark, val v: LinearLayout, val name: TextView, val say: TextView, val sign: View)
    private val ways = listOf(Triple(Sets.PHOTOS, "Photos", Mark.PICTURE), Triple(Sets.FILMS, "Films", Mark.FILM), Triple(Sets.MUSIC, "Music", Mark.MUSIC), Triple(Sets.PAPERS, "Documents", Mark.PAPER), Triple("", "Downloads", Mark.LOAD), Triple(Sets.INSTALLS, "Install files", Mark.APP)).map { (id, w, m) ->
        val name = ctx.text(w, 15.5f, Kit.INK, 500).apply { isSingleLine = true }; val say = ctx.text("", 13.5f, Kit.MUTED).apply { isSingleLine = true }
        val sign = object : View(ctx) { val p = Paint(); val q = Path(); override fun onDraw(c: Canvas) = MarkView.draw(c, m, width / 2f, height / 2f, minOf(width, height).toFloat(), Kit.CHAMPAGNE, p, q) }
        val v = LinearLayout(ctx).apply { orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = ctx.px(50); addView(LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; addView(sign, LayoutParams(ctx.px(19), ctx.px(19)).apply { marginEnd = ctx.px(7) }); addView(name) }); addView(say); tapped { go(if (id.isEmpty()) down else id) } }
        Way(id, w, m, v, name, say, sign)
    }
    private val rows = ways.chunked(3).map { r -> LinearLayout(ctx).apply { r.forEach { addView(it.v, LayoutParams(-2, -2)); if (it !== r.last()) addView(View(ctx), LayoutParams(0, 1, 1f)) } } }
    private val pics = Latest(ctx)
    private val down get() = "${Reader.HOME.path}/Download"

    init {
        orientation = VERTICAL; addView(eye); addView(hail); addView(figure, LayoutParams(-1, -2)); addView(rule, LayoutParams(-1, maxOf(1, ctx.px(1))).apply { topMargin = ctx.px(8); bottomMargin = ctx.px(4) })
        rows.forEach { addView(it, LayoutParams(-1, -2)) }; addView(pics, LayoutParams(-1, -2).apply { topMargin = ctx.px(8) })
    }

    fun dress() { eye.setTextColor(Kit.CHAMPAGNE); listOf(hail, fig, unit).forEach { it.setTextColor(Kit.INK) }; room.setTextColor(Kit.CHAMPAGNE); rule.setBackgroundColor(Kit.HAIRLINE); ways.forEach { it.name.setTextColor(Kit.INK); it.say.setTextColor(Kit.MUTED); it.sign.invalidate() }; pics.paint() }

    /** Today's words and figures. True when anything changed, so it may need fitting again. */
    fun tell(): Boolean {
        val was = listOf(eye.text, hail.text, fig.text).joinToString() + ways.joinToString { it.say.text }; val h = LocalTime.now().hour
        eye.text = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)).uppercase(Locale.UK); hail.text = "Good " + if (h in 5..11) "morning" else if (h in 12..17) "afternoon" else "evening"
        val (a, b) = Phone.left(); fig.text = a; unit.text = b; figure.contentDescription = null; room.contentDescription = "Make room. See what could be cleared out"
        ways.forEach { w ->
            val l = Phone.lots[w.id]; w.say.text = when (w.id) { "" -> Phone.total(down)?.let { Words.count(it.files, "file") } ?: ""; Sets.INSTALLS -> if (l != null) Words.count(l.files, "file") else if (Phone.read) "none" else ""; else -> Phone.more(w.id) }
            w.v.contentDescription = "${w.word}, ${w.say.text}"
        }
        pics.show(Phone.latest); return was != listOf(eye.text, hail.text, fig.text).joinToString() + ways.joinToString { it.say.text }
    }

    /**
     * As full as it can be in [wide] by [high] while leaving [spare] for the drawer below. [beside]: in a column of its
     * own. [gear] is kept clear at the top right.
     */
    fun fit(wide: Int, high: Int, spare: Int, beside: Boolean, gear: Int) {
        for (step in 0..7) {
            fig.textSize = floatArrayOf(74f, 74f, 66f, 56f, 46f, 38f, 34f, 34f)[step].let { if (beside) minOf(it, 58f) else it }; hail.textSize = shrink(hail, 38f - step * 1.5f, wide - gear); (figure.layoutParams as LayoutParams).topMargin = context.px(if (step > 5) 0 else if (beside || step > 2) 4 else 16 - step * 4)
            hail.visibility = if (step > 6) GONE else VISIBLE; rule.visibility = if (step > 5) GONE else VISIBLE; ways.forEach { it.v.minimumHeight = context.px(if (step > 4) 48 else 50) }
            val deep = fig.paint.fontMetrics.descent; unit.setPadding(context.px(12), 0, 0, Math.round(deep - unit.paint.fontMetrics.descent)); room.setPadding(context.px(14), 0, 0, Math.round(deep - room.paint.fontMetrics.descent))
            pics.visibility = if (beside || step > 1 || pics.none) GONE else VISIBLE; pics.high = if (step == 1) context.px(58) else 0; rows.forEach { it.visibility = VISIBLE }; eye.visibility = if (step > 4) GONE else VISIBLE
            letters(wide); measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED); if (measuredHeight <= high - spare) return
        }
    }
    private fun shrink(t: TextView, from: Float, room: Int): Float { var s = from; val p = t.paint; while (s > 20f) { p.textSize = context.sp(s); if (p.measureText(t.text.toString()) <= room) break; s -= 1f }; return s }
    /** The largest letters in which all six ways, and what's said of each, are whole. */
    private fun letters(wide: Int) {
        var s = 15.5f
        while (true) {
            val sign = if (s > 12.5f) context.px(if (s > 14.5f) 26 else 22) else 0; val a = context.ink(context.sp(s), Kit.INK, 500); val b = context.ink(context.sp(minOf(13.5f, s - 1f)), Kit.MUTED)
            val cols = (0..2).map { k -> ways.filterIndexed { i, _ -> i % 3 == k }.maxOf { maxOf(a.measureText(it.word), b.measureText(it.say.text.toString())) } + sign + 2f }
            if (cols.sum() + 2 * context.px(8) <= wide || s <= 11f) {
                ways.forEachIndexed { i, w -> w.name.textSize = s; w.say.textSize = minOf(13.5f, s - 1f); w.sign.visibility = if (sign > 0) VISIBLE else GONE; if (sign > 0) (w.sign.layoutParams as LayoutParams).let { it.width = sign - context.px(7); it.height = it.width }; w.say.setPadding(sign, 0, 0, 0); w.v.layoutParams = LayoutParams(Math.ceil(cols[i % 3].toDouble()).toInt(), -2) }; return
            }
            s -= .5f
        }
    }

    /** His four newest pictures, side by side. */
    private inner class Latest(c: Context) : LinearLayout(c) {
        var high = 0; val none get() = shown.isEmpty(); private var shown: List<Item> = emptyList()
        private inner class Pic(c: Context) : View(c) {
            var item: Item? = null; var b: android.graphics.Bitmap? = null; val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); val src = Rect(); val r = RectF()
            init { tapped { item?.let(see) } }
            override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
            override fun onMeasure(w: Int, h: Int) { val a = MeasureSpec.getSize(w); setMeasuredDimension(a, if (high > 0) high else a) }
            override fun onDraw(c: Canvas) { val i = item ?: return; r.set(0f, 0f, width.toFloat(), height.toFloat()); Thing.draw(c, i, b, r, src, p); if (i.kind == Kind.VIDEO) { p.reset(); p.isAntiAlias = true; p.color = 0x8C0E1311.toInt(); val k = context.px(13).toFloat(); c.drawCircle(r.centerX(), r.centerY(), k, p); MarkView.draw(c, Mark.PLAY, r.centerX() + k * .06f, r.centerY(), k * 1.25f, Kit.Fixed.IVORY, p, Path()) }; if (isPressed || isFocused) { p.reset(); p.color = withAlpha(Kit.CHAMPAGNE, .3f); c.drawRect(r, p) } }
            override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        }
        private val four = List(4) { k -> Pic(c).also { addView(it, LayoutParams(0, -2, 1f).apply { if (k > 0) marginStart = c.px(4) }) } }
        fun show(l: List<Item>) { if (l == shown) return; shown = l; four.forEachIndexed { k, v -> val i = l.getOrNull(k); v.item = i; v.visibility = if (i == null) INVISIBLE else VISIBLE; v.contentDescription = i?.name; if (i != null) Reader.picture(context, i, 320) { b -> if (v.item == i) { v.b = b; v.invalidate() } } } }
        fun paint() = four.forEach { it.invalidate() }
    }
}

/**
 * The bin (Mechack, 28 Dec 2026: "more of a standalone folder of sorts"): a tray of its own, always in the same
 * place, never among the folders. The red band is the share of his free space that emptying it would bring.
 */
class Tray(ctx: Context, tap: () -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val q = Path()
    private var share = 0f; private var shown = 0f; private var things = ""; private var size = ""; private var took = 0f
    /** Something is being carried, so it says so; and something is right over it. */
    var called = false; set(v) { if (field != v) { field = v; elevation = if (v) 8 * d else 0f; invalidate() } }
    var offered = false; set(v) { if (field != v) { field = v; if (v) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate() } }
    private var on = false
    init { tapped(tap); visibility = INVISIBLE; alpha = 0f; outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRect(0, 0, v.width, v.height) } }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"

    fun tell() {
        val n = Phone.binned.size; val b = Phone.binSize; things = if (n > 0) Words.count(n, "item") else "Empty"; size = if (n > 0) Words.size(b) else ""; contentDescription = "Bin, " + if (n > 0) "$things, $size" else "empty"
        val to = if (n == 0) 0f else (b.toDouble() / maxOf(1L, b + Phone.free())).toFloat(); if (to != share) { share = to; if (!isShown) shown = to else android.animation.ValueAnimator.ofFloat(shown, to).setDuration(300).apply { addUpdateListener { shown = it.animatedValue as Float; invalidate() } }.start() }; invalidate()
    }
    fun show(yes: Boolean, slowly: Boolean = true) {
        if (on == yes) return; on = yes; animate().cancel(); if (!slowly) { alpha = if (yes) 1f else 0f; translationY = 0f; visibility = if (yes) VISIBLE else INVISIBLE; return }
        if (yes) { visibility = VISIBLE; if (alpha == 0f) translationY = 10 * d }; animate().alpha(if (yes) 1f else 0f).translationY(if (yes) 0f else 10 * d).setDuration(180).setInterpolator(Kit.ease).withEndAction { if (!on) visibility = INVISIBLE }.start()
    }
    val isOn get() = on
    /** It has just taken something: the band runs full and falls back to what it now holds. */
    fun take() = android.animation.ValueAnimator.ofFloat(1f, 0f).setDuration(700).apply { interpolator = Kit.ease; addUpdateListener { took = it.animatedValue as Float; invalidate() } }.start()

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val red = Pack.red; p.reset(); p.color = if (offered) com.cerniera.kit.blendOpaque(Kit.GROUND, red, .18f) else if (isPressed) Kit.SURFACE else Kit.GROUND; c.drawRect(0f, 0f, w, h, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (offered) 2f else 1f) * d; p.color = if (called || offered) red else if (isFocused) Kit.CHAMPAGNE else withAlpha(Kit.INK, .16f); val i = p.strokeWidth / 2; c.drawRect(i, i, w - i, h - i, p); p.style = Paint.Style.FILL
        p.color = red; c.drawRect(0f, h - 3 * d, w * maxOf(shown, took), h, p)
        MarkView.draw(c, Mark.BIN, 25 * d, h / 2 - d, 22 * d, red, p, q); val a = context.ink(context.sp(17f), Kit.INK, 500); val b = context.ink(context.sp(14f), Kit.MUTED); val z = context.ink(context.sp(15.5f), red, 500); val y = h / 2 - (a.ascent() + a.descent()) / 2 - d
        c.drawText("Bin", 45 * d, y, a); val x = 45 * d + a.measureText("Bin") + 10 * d; val sw = z.measureText(size); if (x + b.measureText(things) + sw + 24 * d < w) c.drawText(things, x, y, b); c.drawText(size, w - sw - 14 * d, y, z)
    }
}
