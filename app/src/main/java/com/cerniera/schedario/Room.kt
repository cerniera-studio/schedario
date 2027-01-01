package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ScrollView
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha
import kotlin.math.abs

private fun Paint.fresh() { reset(); isAntiAlias = true }

/** A leaf that can be seen to fill: Home's, and Make room's own. */
interface Filling { var shown: Long; fun climb(from: Long); fun heart(): Pair<Float, Float> }

/**
 * Make room (Mechack, 1 Jan 2027: "making room is a feature distinct from storage"). The leaf is what's free, and
 * an outline round it is what it would be if what's chosen went. Under it, everything that could go stands in one
 * place only, in the material of what it mostly is, what he'd miss least first. A tap chooses, a hold looks, a
 * finger slid across takes all it passes. Nothing is ever chosen for him.
 */
class Room(ctx: Context, private val calls: Calls) : ViewGroup(ctx) {
    interface Calls {
        fun back(); fun go(to: String); fun empty(); fun allow(); fun pick(i: Item); fun all(l: List<Item>); fun slid(s: Set<String>); fun look(i: Item, of: List<Item>); fun app(i: Item, cache: Boolean)
        /** What's chosen, on this page and the pages under it; and what has just gone to the bin from them. */
        val pile: Set<String>; val just: Long
    }
    private val d = resources.displayMetrics.density
    var safe = Rect(); var foot = 0; var rail = false; var aside = false; var low = false
    /** Where the dock ends, on a page too short to have it at the foot: the panels start clear of it. */
    var dock = 0

    /** One lot that could go, or apps to be seen to one at a time. */
    private class Panel(val id: String, val name: String, val why: String, val skin: Skin, val items: List<Item>, val size: Long, val apps: Boolean = false, val asks: Boolean = false)

    private val back = Knob(ctx, Ico.BACK, "Back", false) { calls.back() }
    private val title = ctx.text("Make room", 33f, Kit.INK, displayFace = true).apply { isSingleLine = true; isAccessibilityHeading = true; includeFontPadding = false }

    /** What's free, and what would be. */
    inner class Gain(c: Context) : View(c), Filling {
        override var shown = -1L; private var climbing: android.animation.ValueAnimator? = null; private var growing: android.animation.ValueAnimator? = null; private val p = Paint()
        private var want = 0f; private var aim = 0L; private var words = ""; var left = 0f; var right = 0f
        private val now get() = if (shown >= 0) shown else Phone.free()
        private fun share(b: Double) = (b / maxOf(1L, Phone.whole())).toFloat()
        override fun heart() = Frond.heart(width / d, height / d, share(now.toDouble())).let { it.first * d to it.second * d }
        /** [more]: what goes if he says so. The outline grows to it. */
        fun tell(more: Long, say: String, slowly: Boolean = true) {
            if (more > 0) words = say; val (a, b) = Phone.left(); contentDescription = "$a ${b.removeSuffix(" free")} free now" + if (more > 0) ", plus ${Words.size(more)} $words" else ""
            if (aim == more) { invalidate(); return }; aim = more; growing?.cancel(); if (still || !slowly || !isShown) { want = more.toFloat(); invalidate(); return }
            val from = want; growing = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(420).apply { interpolator = Kit.ease; addUpdateListener { want = from + (more - from) * (it.animatedValue as Float); invalidate() }; start() }
        }
        override fun climb(from: Long) { val to = Phone.free(); if (still || to <= from) { shown = -1; invalidate(); return }; climbing?.cancel(); climbing = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(1100).apply { interpolator = Kit.ease; addUpdateListener { val k = it.animatedValue as Float; shown = if (k >= 1f) -1 else (from + (to - from) * k).toLong(); invalidate() }; start() } }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val (a, b) = Phone.left(now); val u = b.substringBefore(' '); val big = context.whole(a, if (w < 330 * d) 54f else 66f, w * .40f, Tint.ink, display = true, least = 36f); val unit = context.ink(context.sp(27f), Tint.ink, 400, true); val y = 4 * d - big.fontMetrics.ascent * .84f
            val s = context.whole("free now", 14.5f, w * .4f, Tint.mute); c.save(); c.scale(d, d); Frond.draw(c, w / d, height / d, share(now.toDouble()), (left + maxOf(big.measureText(a) + unit.measureText(u) + 7 * d, s.measureText("free now"))) / d - 4, if (want > 1000) share(now.toDouble() + want) else 0f, if (w > 560 * d) 43f else maxOf(24f, height / d * .70f - 58)); c.restore()
            c.drawText(a, left, y, big); c.drawText(u, left + big.measureText(a) + 7 * d, y, unit); c.drawText("free now", left, y + 5 * d - s.ascent(), s)
            if (want > 1000) {
                // What he'd gain, rather than what he'd then have: one small photo changes 7.1 GB to 7.1 GB (Mechack, 1 Jan 2027)
                val t = Words.size(want.toLong()); val n = "+" + t.substringBefore(' '); val m = t.substringAfter(' '); val e = w - right; val f = minOf(1f, want / maxOf(1f, aim.toFloat())); val g = if (Kit.dark) 0xFF06100B.toInt() else 0xFFE6E2D4.toInt(); val k = if (aim > 0) 1f else f
                val x = context.whole(n, 38f, w * .32f, Tint.lime, display = true, least = 26f); val z = context.ink(context.sp(20f), Tint.lime, 400, true); val q = context.whole(words, 14.5f, w * .36f, Tint.lime); val y1 = 2 * d - x.fontMetrics.ascent * .86f; val mw = z.measureText(m)
                for ((v, at, r) in listOf(Triple(m, y1, z), Triple(n, y1, x), Triple(words, y1 + 4 * d - q.ascent(), q))) { val ex = if (v == n) e - mw - 5 * d else e; repeat(3) { r.setShadowLayer(9 * d, 0f, 0f, g); r.alpha = (255 * k).toInt(); c.drawText(v, ex - r.measureText(v), at, r) }; r.clearShadowLayer(); r.alpha = (255 * k).toInt(); c.drawText(v, ex - r.measureText(v), at, r); r.alpha = 255 }
            }
        }
    }
    val leaf = Gain(ctx)
    /** What is in the bin takes up room until it's emptied. */
    private val waits = ctx.text("", 15f, Kit.MUTED); private val tip = Pill(ctx, "Empty", null, Pill.How.PLAIN, 48) { calls.empty() }
    private val none = ctx.text("", 26f, Kit.INK, displayFace = true); private val noneSay = ctx.text("", 16f, Kit.MUTED)

    private val col = Column(ctx)
    private val roll = object : ScrollView(ctx) { init { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipToPadding = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(ctx.px(16)); addView(col, LayoutParams(-1, -2)) }; override fun getBottomFadingEdgeStrength() = 0f }
    /** The panels roll away under the head; the leaf's glow is free to spread. */
    override fun drawChild(c: Canvas, v: View, t: Long): Boolean { if (v !== roll) return super.drawChild(c, v, t); val s = c.save(); c.clipRect(0, v.top, width, height); val r = super.drawChild(c, v, t); c.restoreToCount(s); return r }
    init { clipChildren = false; listOf(leaf, back, title, waits, tip, none, noneSay, roll).forEach { addView(it) } }

    /** The panels, under their two headings. */
    private inner class Column(c: Context) : ViewGroup(c) {
        inner class Head(c: Context, val a: String, val b: String) : View(c) {
            init { isAccessibilityHeading = true; contentDescription = if (b.isEmpty()) a else "$a. $b" }
            override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (context.sp(23f) * 1.2f + 26 * d).toInt())
            override fun onDraw(c: Canvas) { val t = context.whole(a, 23f, width.toFloat(), Tint.ink, display = true); val y = height - 11 * d - t.descent(); c.drawText(a, 0f, y, t); val s = context.ink(context.sp(14f), Tint.mute); val w = s.measureText(b); if (b.isNotEmpty() && t.measureText(a) + w + 16 * d < width) c.drawText(b, width - w, y, s) }
        }
        val easy = Head(c, "Easy to let go", "Tap to choose, hold to look"); val worth = Head(c, "Worth a look", ""); val bays = LinkedHashMap<String, Bay>(); private val at = ArrayList<Triple<View, Int, Int>>()
        init { clipChildren = false; clipToPadding = false; addView(easy); addView(worth) }
        fun lay(l: List<Panel>) {
            val ids = l.map { it.id }; bays.keys.filter { it !in ids }.forEach { removeView(bays.remove(it)) }
            l.forEach { p -> bays.getOrPut(p.id) { Bay(context).also { addView(it) } }.show(p) }
            easy.visibility = if (EASY.any { it in ids }) VISIBLE else GONE; worth.visibility = if (MAYBE.any { it in ids }) VISIBLE else GONE; requestLayout()
        }
        override fun onMeasure(ws: Int, hs: Int) {
            val w = MeasureSpec.getSize(ws) - paddingLeft - paddingRight; val two = w >= 560 * d; val gap = context.px(14); val one = if (two) (w - gap) / 2 else w; var y = paddingTop; at.clear()
            for ((h, ids) in listOf(easy to EASY, worth to MAYBE)) {
                val l = ids.mapNotNull { bays[it] }; if (l.isEmpty()) continue; h.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), 0); at += Triple(h, paddingLeft, y); y += h.measuredHeight
                l.forEach { it.measure(MeasureSpec.makeMeasureSpec(one, MeasureSpec.EXACTLY), 0) }
                l.chunked(if (two) 2 else 1).forEach { r -> val t = r.maxOf { it.measuredHeight }; r.forEachIndexed { k, v -> if (v.measuredHeight != t) v.measure(MeasureSpec.makeMeasureSpec(one, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(t, MeasureSpec.EXACTLY)); at += Triple(v, paddingLeft + k * (one + gap), y) }; y += t + context.px(12) }
            }
            setMeasuredDimension(MeasureSpec.getSize(ws), y + paddingBottom)
        }
        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { at.forEach { (v, x, y) -> v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight) } }
        /** They rise into place, one just after another. */
        fun rise() { if (still) return; at.take(8).forEachIndexed { i, (v, _, _) -> v.animate().cancel(); v.alpha = 0f; v.translationY = 36 * d; v.animate().alpha(1f).translationY(0f).setStartDelay(i * 34L).setDuration(440).setInterpolator(Kit.ease).start() } }
    }

    /** One panel: a wide folder in its own material, darkened so what's in it can be seen, with the heaviest in view. */
    private inner class Bay(c: Context) : ViewGroup(c) {
        var panel: Panel? = null; private val p = Paint(); private val f = Path(); private val top = Top(c); private val ring = Ring(c); val thumbs = ArrayList<Thumb>(); private var many = 5; private var side = 0; private var inset = 0
        init { setWillNotDraw(false); clipChildren = false; addView(top); addView(ring) }

        inner class Top(c: Context) : View(c) {
            init { isClickable = true; isFocusable = true; setOnClickListener { tick(); panel?.let { if (it.asks) calls.allow() else calls.go(it.id) } } }
            override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
            override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
            override fun onDraw(c: Canvas) {
                val q = panel ?: return; val w = width.toFloat(); val on = chosen(); val s = if (q.asks) "" else Words.size(q.size); val e = if (q.apps) w - 24 * d else w; val shade = 0xD0000000.toInt(); if (isPressed) c.scale(.985f, .985f, w / 2, height / 2f)
                val z = context.whole(s, 24f, w * .36f, IVORY, display = true, least = 17f); val sw = z.measureText(s); val room = e - sw - 10 * d; val a = context.whole(q.name, 17f, room, IVORY, 500, least = 12f); val why = if (on.isEmpty()) q.why else "${on.size} chosen, ${Words.size(on.sumOf { it.size })}"; val b = context.whole(why, 14f, room, if (on.isEmpty()) 0xFFD6D3C6.toInt() else Tint.LIME, least = 11f)
                val all = a.descent() - a.ascent() + b.descent() - b.ascent(); var y = (height - all) / 2 - a.ascent(); for (t in listOf(a, b, z)) t.setShadowLayer(5 * d, 0f, d, shade)
                c.drawText(q.name, 0f, y, a); y += a.descent() - b.ascent(); c.drawText(why, 0f, y, b); c.drawText(s, e - sw, height / 2f - (z.ascent() + z.descent()) / 2, z); if (q.apps) Ico.draw(c, Ico.GO, w - 9 * d, height / 2f, 19 * d, GOLD, p)
                if (isFocused) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = GOLD; c.drawRoundRect(-6 * d, 0f, w + 4 * d, height.toFloat(), 14 * d, 14 * d, p) }
            }
        }
        /** All of it, or none. */
        inner class Ring(c: Context) : View(c) {
            var full = false
            init { isClickable = true; isFocusable = true; setOnClickListener { tick(); panel?.let { calls.all(it.items) } } }
            override fun getAccessibilityClassName(): CharSequence = "android.widget.CheckBox"
            override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
            override fun onDraw(c: Canvas) = ring(c, width / 2f, height / 2f, 13 * d * if (isPressed || isFocused) 1.15f else 1f, if (full) 1f else 0f, p)
        }
        inner class Thumb(c: Context) : View(c) {
            var item: Item? = null; var more = 0; private var pic: Bitmap? = null; private var lit = 0f; private var on = false; private var anim: android.animation.ValueAnimator? = null; private val src = Rect(); private val q = Path()
            init {
                isClickable = true; isFocusable = true; setOnClickListener { tick(); val i = item; val p = panel ?: return@setOnClickListener; if (i == null) calls.go(p.id) else if (p.apps) calls.app(i, p.id == Sets.CACHE) else calls.pick(i) }
                setOnLongClickListener { val i = item; val p = panel; if (i == null || p == null || p.apps) false else { calls.look(i, p.items); true } }
            }
            override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
            override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
            fun show(i: Item?, n: Int) {
                val same = item?.path == i?.path && item?.date == i?.date; item = i; more = n; contentDescription = if (i == null) "See all ${panel!!.items.size}, ${panel!!.name}" else "${i.name}, ${Words.size(i.size)}"
                if (!same) { pic = null; lit = 0f; on = false; anim?.cancel() }; if (i != null && pic == null) Reader.picture(context, i, PX) { b -> if (b != null && item?.path == i.path) { pic = b; invalidate() } }; mark(false); invalidate()
            }
            fun picture() = pic
            fun mark(slowly: Boolean) {
                val p = panel ?: return; val i = item; val now = !p.apps && (if (i == null) p.items.all { it.path in calls.pile } else i.path in calls.pile); if (now == on) return; on = now; isSelected = now; anim?.cancel(); val to = if (now) 1f else 0f
                if (!slowly || still) { lit = to; invalidate() } else anim = android.animation.ValueAnimator.ofFloat(lit, to).setDuration(if (now) 260 else 160).apply { interpolator = if (now) android.view.animation.OvershootInterpolator(2.2f) else Kit.ease; addUpdateListener { lit = it.animatedValue as Float; invalidate() }; start() }
            }
            override fun onInitializeAccessibilityNodeInfo(n: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(n); if (item != null && panel?.apps == false) { n.isCheckable = true; n.isChecked = on } }
            override fun onDraw(c: Canvas) {
                val w = width.toFloat(); val s = side.toFloat(); val x = (w - s) / 2; val g = s * .04f * lit.coerceIn(0f, 1f) + if (isPressed) s * .03f else 0f; val r = RectF(x + g, g, x + s - g, s - g); val k = 13 * d; val i = item; val l = lit.coerceIn(0f, 1f)
                if (l > 0) { p.fresh(); p.color = 0xFF10201A.toInt(); p.setShadowLayer(14 * d, 0f, 0f, withAlpha(Tint.LIME, .6f * l)); c.drawRoundRect(r, k, k, p); p.clearShadowLayer() }
                if (i == null) { p.fresh(); p.color = 0x24FFFFFF; c.drawRoundRect(r, k, k, p); val t = context.whole("$more", 25f, s - 8 * d, IVORY, display = true, least = 14f); c.drawText("$more", r.centerX() - t.measureText("$more") / 2, r.centerY() - (t.ascent() + t.descent()) / 2, t) }
                else { c.save(); q.rewind(); q.addRoundRect(r, k, k, Path.Direction.CW); c.clipPath(q); if (panel?.apps == true) { p.fresh(); p.color = 0x24FFFFFF; c.drawRect(r, p); val m = s * .14f; pic?.let { p.fresh(); p.isFilterBitmap = true; c.drawBitmap(it, null, RectF(r.left + m, r.top + m, r.right - m, r.bottom - m), p) } } else { Thing.draw(c, i, pic, r, src, p); if (i.kind == Kind.VIDEO) { val b = 11 * d; p.fresh(); p.color = 0x8C0E1311.toInt(); c.drawCircle(r.centerX(), r.centerY(), b, p); MarkView.draw(c, Mark.PLAY, r.centerX() + b * .06f, r.centerY(), b * 1.25f, Kit.Fixed.IVORY, p, Path()) } }; c.restore() }
                p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = (1 + l) * d; p.color = if (l > .02f) Tint.LIME else if (isFocused) GOLD else 0x30FFFFFF; c.drawRoundRect(r, k, k, p)
                if (l > .02f && i != null) ring(c, r.right - 11 * d, r.top + 11 * d, 11 * d * (.4f + .6f * lit), 1f, p)
                val say = if (i == null) "more" else Words.size(i.size); val t = context.whole(say, 13f, w + 6 * d, if (l > .5f) Tint.LIME else IVORY, least = 9f); t.setShadowLayer(4 * d, 0f, d, 0xFF000000.toInt()); c.drawText(say, (w - t.measureText(say)) / 2, s + 5 * d - t.ascent(), t)
            }
        }

        fun chosen() = panel?.items.orEmpty().let { l -> if (panel?.apps == true || calls.pile.isEmpty()) emptyList() else l.filter { it.path in calls.pile } }
        fun show(n: Panel) { panel = n; top.contentDescription = if (n.asks) "${n.name}. ${n.why}" else "${n.name}, ${Words.size(n.size)}, see all"; ring.visibility = if (n.apps) GONE else VISIBLE; fill(); mark(false); requestLayout(); invalidate() }
        private fun fill() { val l = panel?.items ?: return; val n = if (l.size <= many) l.size else many - 1; val k = n + if (l.size > n) 1 else 0; while (thumbs.size < k) thumbs += Thumb(context).also { addView(it) }; thumbs.forEachIndexed { i, t -> t.visibility = if (i < k) VISIBLE else GONE; if (i < k) t.show(l.getOrNull(i).takeIf { i < n }, l.size - n) } }
        fun mark(slowly: Boolean) { thumbs.forEach { if (it.visibility == VISIBLE) it.mark(slowly) }; val n = chosen().size; val full = n > 0 && n == panel?.items?.size; ring.full = full; ring.contentDescription = if (full) "None of ${panel?.name}" else "All of ${panel?.name}"; ring.invalidate(); top.invalidate() }
        override fun onMeasure(ws: Int, hs: Int) {
            val w = MeasureSpec.getSize(ws); inset = context.px(14); val inn = w - 2 * inset; val g = context.px(8); val n = if (inn / 5 < context.px(56)) maxOf(3, (inn + g) / context.px(56)) else maxOf(5, (inn + g) / context.px(92)); if (n != many) { many = n; fill() }; val one = (inn - g * (many - 1)) / many; side = minOf(one, context.px(76))
            val hh = maxOf(context.px(52), (context.sp(17f) * 1.3f + context.sp(14f) * 1.35f + 6 * d).toInt()); val th = side + (context.sp(13f) * 1.3f + 6 * d).toInt(); val r = ring.visibility == VISIBLE
            top.measure(MeasureSpec.makeMeasureSpec(inn - if (r) context.px(44) else 0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(hh, MeasureSpec.EXACTLY)); ring.measure(MeasureSpec.makeMeasureSpec(context.px(52), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(context.px(52), MeasureSpec.EXACTLY)); thumbs.forEach { it.measure(MeasureSpec.makeMeasureSpec(one, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(th, MeasureSpec.EXACTLY)) }
            val need = context.px(16) + hh + (if (panel?.items.isNullOrEmpty()) 0 else context.px(8) + th) + context.px(13); setMeasuredDimension(w, if (MeasureSpec.getMode(hs) == MeasureSpec.EXACTLY) MeasureSpec.getSize(hs) else need)
        }
        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val y = context.px(16); top.layout(inset, y, inset + top.measuredWidth, y + top.measuredHeight); val m = y + top.measuredHeight / 2; ring.layout(r - l - context.px(4) - ring.measuredWidth, m - ring.measuredHeight / 2, r - l - context.px(4), m + ring.measuredHeight / 2)
            val z = y + top.measuredHeight + context.px(8); val g = context.px(8); thumbs.forEachIndexed { i, v -> val x = inset + i * (v.measuredWidth + g); v.layout(x, z, x + v.measuredWidth, z + v.measuredHeight) }
        }
        override fun onDraw(c: Canvas) {
            val q = panel ?: return; val w = width / d; val h = height / d; c.save(); c.scale(d, d); Folder.draw(c, w, h, q.skin, q.id, mark = false); f.rewind(); Folder.shape(w, h, 0f, 0f, f); p.fresh()
            p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x30040806, 0xB0040806.toInt(), 0xE0040806.toInt()), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP); c.drawPath(f, p); p.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0xA0040806.toInt(), 0x40040806, 0x90040806.toInt()), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP); c.drawPath(f, p)
            p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f; Folder.shape(w, h, 0f, .8f, f); p.shader = LinearGradient(0f, 0f, w * .7f, h, intArrayOf(0xB0FFFFFF.toInt(), 0x50FFFFFF, 0x20FFFFFF, 0x60FFFFFF), floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP); c.drawPath(f, p); c.restore()
        }

        // A finger slid across the files takes all it passes, or puts them back, from the first it touched
        private var x0 = 0f; private var y0 = 0f; private var from = -1; private var on = false; private var was: Set<String> = emptySet(); private var rubbing = false; private val slop = ViewConfiguration.get(c).scaledTouchSlop
        fun under(x: Float, y: Float) = if (panel?.apps != false) -1 else thumbs.indexOfFirst { it.visibility == VISIBLE && it.item != null && x >= it.left && x < it.right && y >= it.top && y < it.bottom }
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; from = under(x0, y0); rubbing = false }
                MotionEvent.ACTION_MOVE -> if (from >= 0 && abs(e.x - x0) > slop && abs(e.x - x0) > abs(e.y - y0) * 1.1f) { rubbing = true; was = calls.pile; on = thumbs[from].item!!.path !in was; parent?.requestDisallowInterceptTouchEvent(true); rub(e.x); return true } }
            return false
        }
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean { if (!rubbing) return false; if (e.actionMasked == MotionEvent.ACTION_MOVE) rub(e.x) else if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) rubbing = false; return true }
        private fun rub(x: Float) { val l = thumbs.filter { it.visibility == VISIBLE && it.item != null }; val to = l.indexOfLast { x >= it.left }.coerceAtLeast(0); val s = l.subList(minOf(from, to), maxOf(from, to) + 1).map { it.item!!.path }.toSet(); val n = if (on) was + s else was - s; if (n != calls.pile) { tick(); calls.slid(n) } }
    }
    /** An empty ring, or a leaf-green one with its tick. */
    private fun ring(c: Canvas, x: Float, y: Float, q: Float, lit: Float, p: Paint) {
        p.fresh(); if (lit < .5f) { p.color = 0x44000000; c.drawCircle(x, y, q, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.color = -1; p.setShadowLayer(3 * d, 0f, d, 0x80000000.toInt()); c.drawCircle(x, y, q, p); p.clearShadowLayer(); return }
        p.shader = LinearGradient(0f, y - q, 0f, y + q, 0xFFDFF0B0.toInt(), 0xFFA5C862.toInt(), Shader.TileMode.CLAMP); p.setShadowLayer(8 * d, 0f, 0f, withAlpha(Tint.LIME, .6f)); c.drawCircle(x, y, q + d, p); Ico.draw(c, Ico.TICK, x, y, q * 1.3f, 0xFF12200F.toInt(), p)
    }

    /** True where a sideways finger belongs to the files under it, and not to the two panels. In the screen's own measure. */
    fun slides(x: Float, y: Float): Boolean { val a = IntArray(2); return col.bays.values.any { b -> b.getLocationOnScreen(a); b.under(x - a[0], y - a[1]) >= 0 } }
    /** What's chosen that can be seen, and where: what will be seen to go. */
    fun going(o: IntArray): List<Pair<Bitmap, RectF>> { val a = IntArray(2); val v = Rect(); return col.bays.values.flatMap { it.thumbs }.filter { it.visibility == VISIBLE && it.item?.path in calls.pile && it.getGlobalVisibleRect(v) }.mapNotNull { t -> t.picture()?.let { b -> t.getLocationInWindow(a); val s = minOf(t.width, t.height).toFloat(); val x = a[0] - o[0] + (t.width - s) / 2; val y = (a[1] - o[1]).toFloat(); b to RectF(x, y, x + s, y + s) } } }

    private fun panels(): List<Panel> {
        val l = ArrayList<Panel>(); for (id in EASY + MAYBE) when (id) {
            Sets.CACHE -> if (!Apps.known) { if (!Apps.allowed(context)) l += Panel(id, "App cache", "Tap to allow", Skin.SYSTEM, emptyList(), 0, true, true) } else if (Apps.cache > 0) Apps.all.filter { it.cache > 0 }.sortedByDescending { it.cache }.let { a -> l += Panel(id, "App cache", "${Words.count(a.size, "app")}, one at a time", Skin.SYSTEM, a.map { it.item(true) }, Apps.cache, true) }
            Sets.APPS -> Apps.unused.takeIf { it.isNotEmpty() }?.let { a -> l += Panel(id, "Apps you don't open", "not for a month", Skin.ARCHIVES, a.map { it.item(false) }, a.sumOf { it.size }, true) }
            else -> Phone.room[id]?.takeIf { it.isNotEmpty() }?.let { f -> l += Panel(id, Sets.names.getValue(id), if (id == Sets.COPIES) "one of each is kept" else Sets.why.getValue(id), Skin.of(id, Reader.HOME.path), f.map { it.item() }, f.sumOf { it.size }) }
        }; return l
    }
    /** Everything afresh: the phone has been read, or something has gone. */
    fun tell() {
        col.lay(panels()); val b = Phone.binSize; val w = b > 0 && calls.just == 0L; waits.text = "${Words.size(b)} more is waiting in the bin"; listOf(waits, tip).forEach { it.visibility = if (w) VISIBLE else GONE }
        val n = col.bays.isEmpty(); none.text = if (Phone.read) "Nothing to clear" else "Reading the phone"; noneSay.text = if (Phone.read) "No copies, and nothing old or very large." else "This takes a moment the first time."; listOf(none, noneSay).forEach { it.visibility = if (n) VISIBLE else GONE }; marks(false); requestLayout()
    }
    fun marks(slowly: Boolean = true) { val s = calls.pile.takeIf { it.isNotEmpty() }?.let { p -> Phone.room.values.sumOf { l -> l.sumOf { if (it.path in p) it.size else 0L } } } ?: 0L; col.bays.values.forEach { it.mark(slowly) }; leaf.tell(if (s > 0) s else calls.just, if (s > 0) "if these go" else "once it's freed", slowly) }
    fun dress() { title.setTextColor(Tint.ink); none.setTextColor(Tint.ink); listOf(waits, noneSay).forEach { it.setTextColor(Tint.mute) }; fun all(v: View) { v.invalidate(); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i)) }; all(this) }
    fun open() { roll.scrollTo(0, 0); tell(); leaf.tell(0, "", false); marks(false); post { col.rise() } }

    private var side = 0
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h); val l = safe.left + context.px(if (rail) 38 else 20); val r = safe.right + context.px(20); side = if (aside) maxOf(l + ((w - l - r) * .44f).toInt(), dock - context.px(14)) else w - r
        fun View.most(a: Int) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.AT_MOST), 0)
        fun View.at(a: Int, b: Int) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxOf(0, b), MeasureSpec.EXACTLY))
        back.at(context.px(48), context.px(52)); title.textSize = if (aside) 29f else 33f; title.most(side - l - context.px(34)); leaf.left = (l - safe.left).toFloat(); leaf.right = if (aside) 0f else context.px(20).toFloat(); leaf.at((if (aside) side else w - safe.right) - safe.left, context.px(if (aside) 116 else if (low) 112 else 128)); tip.most(side - l); waits.measure(MeasureSpec.makeMeasureSpec(side - l - tip.measuredWidth, MeasureSpec.EXACTLY), 0); val nw = (if (aside) w - side - context.px(26) - r else side - l); none.most(nw); noneSay.most(nw)
        val x = if (aside) side + context.px(20) else 0; col.setPadding(if (aside) context.px(6) else l, context.px(if (aside) 4 else 0), r, if (aside) safe.bottom + context.px(12) else foot + context.px(8)); col.forceLayout(); roll.at(w - x, h - if (aside) 0 else under())
    }
    private fun under() = context.px(if (low) 8 else 14) + back.measuredHeight + context.px(2) + leaf.measuredHeight + if (tip.visibility == VISIBLE) tip.measuredHeight else 0
    override fun onLayout(ch: Boolean, a: Int, b: Int, c: Int, e: Int) {
        fun View.put(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        val w = c - a; val l = safe.left + context.px(if (rail) 38 else 20); var y = context.px(if (aside) 6 else if (low) 8 else 14); back.put(l - context.px(14), y); title.put(l + context.px(34), y + (back.measuredHeight - title.measuredHeight) / 2); y += back.measuredHeight + context.px(2); leaf.put(safe.left, y); y += leaf.measuredHeight
        if (tip.visibility == VISIBLE) { waits.put(l, y + (tip.measuredHeight - waits.measuredHeight) / 2); tip.put(side + context.px(10) - tip.measuredWidth, y); y += tip.measuredHeight }; val x = if (aside) side + context.px(20) else 0; roll.put(x, if (aside) 0 else y); val nx = if (aside) side + context.px(26) else l; val ny = if (aside) context.px(20) else y + context.px(24); none.put(nx, ny); noneSay.put(nx, ny + none.measuredHeight + context.px(6))
    }

    companion object {
        /** What he'd miss least first; then what only he can judge. */
        val EASY = listOf(Sets.COPIES, Sets.OLD_INSTALLS, Sets.CACHE, Sets.SHOTS); val MAYBE = listOf(Sets.DOWNLOADS, Sets.OLD, Sets.LARGE, Sets.APPS)
        private const val PX = 256; private const val IVORY = 0xFFF6F1E6.toInt(); private const val GOLD = 0xFFE3C68F.toInt()
    }
}
