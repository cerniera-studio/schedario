package com.cerniera.schedario

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import com.cerniera.kit.Hinge
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text.ink
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * The two panels and the crease between them, which holds every line up.
 *
 * Main screen: a panel either side of the crease; turned, one above and one below. Cover: one at a time,
 * the right one first (the cover lies over the main screen's right half), and a swipe to the other
 * (Mechack, 26 Dec 2026: "the same or better" than Solid Explorer's): exactly under the finger, finished by a
 * spring at the finger's own speed, and caught mid-flight by a touch. [x]: 0 the right panel, the width the left.
 */
class Panes(private val act: Activity, host: Pane.Host, private val calls: Calls) : FrameLayout(act) {
    interface Calls {
        /** A carried pile let go over a folder, or the bin. */
        fun drop(what: List<Item>, into: String)
        /** Picked up and put straight down again: chosen instead. */
        fun choose(p: Pane, i: Item)
        /** Why this can't be carried, or null. */
        fun stays(what: List<Item>): String?
        fun turned()
    }
    enum class Mode { ONE, SIDE, STACK }

    val left = Pane(act, 0, host); val right = Pane(act, 1, host)
    val panes = listOf(left, right)
    /** The panel last used: 0 left, 1 right. */
    var now = 1; private set
    val here get() = panes[now]
    var mode = Mode.ONE; private set
    var short = false; private set
    /** On the turned cover, both panels at once: his choice, off to start. */
    var split = false; set(v) { if (field != v) { field = v; requestLayout() } }

    private val d = resources.displayMetrics.density
    /** What was just done, with its way back: over the foot of the panel it belongs to. */
    val low = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
    private var bars = Rect(); private var ime = 0
    private val still get() = !android.animation.ValueAnimator.areAnimatorsEnabled()

    init {
        setBackgroundColor(Kit.GROUND); clipChildren = false; isMotionEventSplittingEnabled = false
        panes.forEach { addView(it) }; addView(low)
        setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()); val k = i.getInsets(android.view.WindowInsets.Type.ime()).bottom
            val n = Rect(b.left, b.top, b.right, b.bottom); if (n != bars || k != ime) { bars = n; ime = k; requestLayout() }; i
        }
    }

    // ---- The clock: one, and only while something moves -----------------------------------------------------------

    private var ticking = false; private var last = 0L
    private val tick = object : Runnable {
        override fun run() {
            ticking = false; val t = SystemClock.uptimeMillis(); var dt = if (last == 0L) .016f else ((t - last) / 1000f).coerceIn(.001f, .034f); last = t; var live = false
            // Two small steps rather than one long one: springs stay true when a frame is late
            val n = if (dt > .012f) 2 else 1; dt /= n; repeat(n) { panes.forEach { live = it.step(dt) || live } }
            carried?.let { it.step(dt * n); live = true }
            crossing?.let { if (t - it.start > it.long) crossing = null else live = true; invalidate() }
            panes.forEach { if (it.visibility == VISIBLE) it.paint() }
            if (live) need() else last = 0L
        }
    }
    fun need() { if (!ticking) { ticking = true; postOnAnimation(tick) } }

    // ---- Laying out -----------------------------------------------------------------------------------------------------

    private fun choose(w: Int, h: Int): Mode {
        val wd = w / d; val hd = h / d; short = wd >= 600 && hd < 480
        return when {
            wd < 600 -> Mode.ONE
            short -> if (split) Mode.SIDE else Mode.ONE
            // Turned, the main screen's crease runs across. Only the whole screen has the crease in its middle
            Hinge.unfolded(act) && !act.isInMultiWindowMode && display?.rotation.let { it == 1 || it == 3 } -> Mode.STACK
            else -> Mode.SIDE
        }
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); val m = choose(w, h); if (m != mode) { mode = m; stop() }
        val one = mode == Mode.ONE; val pw = if (mode == Mode.SIDE) w / 2 else w; val ph = if (mode == Mode.STACK) h / 2 else h
        panes.forEachIndexed { i, p ->
            p.withGear(one || i == if (mode == Mode.STACK) 0 else 1); p.leads = one || i == 0
            p.arrange(Rect(if (mode == Mode.SIDE && i == 1) 0 else bars.left, if (mode == Mode.STACK && i == 1) 0 else bars.top, if (mode == Mode.SIDE && i == 0) 0 else bars.right, if (mode == Mode.STACK && i == 0) 0 else bars.bottom), one, if (mode == Mode.STACK && i == 0) maxOf(0, ime - h / 2) else ime)
            p.measure(MeasureSpec.makeMeasureSpec(if (mode == Mode.SIDE && i == 1) w - pw else pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(if (mode == Mode.STACK && i == 1) h - ph else ph, MeasureSpec.EXACTLY))
        }
        low.measure(MeasureSpec.makeMeasureSpec(minOf((if (mode == Mode.SIDE) pw else w - bars.left - bars.right) - act.px(24), act.px(520)), MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t; fun View.at(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        left.at(0, 0); when (mode) { Mode.ONE -> right.at(0, 0); Mode.SIDE -> right.at(w / 2, 0); Mode.STACK -> right.at(0, h / 2) }
        val p = here; low.at(if (mode == Mode.SIDE) p.left + (p.width - low.measuredWidth) / 2 else (w - low.measuredWidth) / 2, p.bottom - (if (mode == Mode.STACK && now == 0) 0 else bars.bottom) - act.px(if (p.aside) 12 else 20) - (if (p.aside) 0 else p.footH) - low.measuredHeight)
        if (!gliding && drag == null) x = if (now == 1) 0f else w.toFloat()
        place(); inert(); post { calls.turned() }
    }

    // ---- The swipe ----------------------------------------------------------------------------------------------------------

    private var x = 0f; private var glide: Glide? = null; private var began = 0L; private var going = 1; private val gliding get() = glide != null
    private class Drag(val from: Float) { var x0 = 0f; var y0 = 0f; var on = false }
    private var drag: Drag? = null; private var pace: VelocityTracker? = null
    private val slop = ViewConfiguration.get(act).scaledTouchSlop.toFloat()

    private fun place() {
        val w = width.toFloat(); if (w == 0f) return
        if (mode != Mode.ONE) { panes.forEach { it.translationX = 0f; it.visibility = VISIBLE }; invalidate(); return }
        left.translationX = x - w; right.translationX = x; val was = panes.map { it.visibility }
        left.visibility = if (x <= 0f) INVISIBLE else VISIBLE; right.visibility = if (x >= w) INVISIBLE else VISIBLE; if (was != panes.map { it.visibility }) need()
        val q = (x / w).coerceIn(0f, 1f); panes.forEach { it.pair.at(q) }; invalidate()
    }

    private val frame = object : Runnable {
        override fun run() { val g = glide ?: return; val s = (SystemClock.uptimeMillis() - began + 8) / 1000f; if (g.done(s)) { x = g.to; stop(); land(); return }; x = g.at(s); place(); postOnAnimation(this) }
    }
    private fun stop() { removeCallbacks(frame); glide = null }

    /** Sends the panels to rest with [side] showing, starting at [speed] px a second. */
    fun settle(side: Int, speed: Float = 0f) {
        if (mode != Mode.ONE) { touch(side); return }
        stop(); going = side; val to = if (side == 1) 0f else width.toFloat(); if (still || width == 0) { x = to; land(); return }
        glide = Glide(x, to, speed); began = SystemClock.uptimeMillis(); postOnAnimation(frame)
    }
    private fun touch(side: Int) { if (now != side) { now = side; requestLayout(); calls.turned() } }
    private fun land() { val moved = going != now; now = going; place(); inert(); if (moved) { performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK); requestLayout(); calls.turned() } }
    private fun inert() = panes.forEachIndexed { i, p -> p.importantForAccessibility = if (mode != Mode.ONE || i == now) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    private fun paneAt(px: Float, py: Float): Pane? = panes.firstOrNull { it.visibility == VISIBLE && px >= it.x && px < it.x + it.width && py >= it.y && py < it.y + it.height }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mode != Mode.ONE) { paneAt(e.x, e.y)?.let { touch(it.side) }; drag = null; return false }
                pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }; drag = null
                if (low.childCount > 0 && e.x >= low.left && e.x < low.right && e.y >= low.top && e.y < low.bottom) return false
                val caught = glide != null; stop(); drag = Drag(x).apply { x0 = e.x; y0 = e.y; on = caught }; return caught
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (drag?.on != true) drag = null
            MotionEvent.ACTION_MOVE -> { pace?.addMovement(e); return begins(e) }
            // A swipe so quick, or a phone so busy, that the lift is the first sign of it
            MotionEvent.ACTION_UP -> { if (begins(e)) { onTouchEvent(e); return true }; drag = null }
            MotionEvent.ACTION_CANCEL -> drag = null
        }
        return false
    }
    override fun requestDisallowInterceptTouchEvent(no: Boolean) { if (no) drag = null; super.requestDisallowInterceptTouchEvent(no) }

    /** A sideways move is the panels'; anything else belongs to what's under it. */
    private fun begins(e: MotionEvent): Boolean {
        val g = drag ?: return false; if (g.on) return true
        val dx = e.x - g.x0; val dy = e.y - g.y0; if (hypot(dx, dy) < slop) return false
        if (abs(dx) < abs(dy) * 1.05f) { drag = null; return false }
        // It starts from where the finger is now, less only the slop, so a quick swipe loses nothing
        g.on = true; g.x0 += if (dx > 0) slop else -slop; panes.forEach { it.lines.letGo() }; return true
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pace?.addMovement(e); val g = drag ?: return e.actionMasked == MotionEvent.ACTION_DOWN
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (begins(e)) follow(g, e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Where the finger left counts, even if no move told of it
                if (e.actionMasked == MotionEvent.ACTION_UP && begins(e)) follow(g, e)
                pace?.computeCurrentVelocity(1000, 12000f); val v = if (e.actionMasked == MotionEvent.ACTION_UP && g.on) pace?.xVelocity ?: 0f else 0f; drag = null; settle(if (Glide.onward(x, width.toFloat(), v, 360 * d, now == 0)) 0 else 1, v)
            }
        }
        return true
    }
    private fun follow(g: Drag, e: MotionEvent) { val w = width.toFloat(); val raw = g.from + e.x - g.x0; x = if (raw < 0) Glide.give(raw, w) else if (raw > w) w + Glide.give(raw - w, w) else raw; place() }

    // ---- The crease ------------------------------------------------------------------------------------------------------------

    private class Crossing(val a: Float, val b: Float, val start: Long, val long: Long)
    private var crossing: Crossing? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c); p.reset(); p.isAntiAlias = true; p.color = Kit.CHAMPAGNE; val w = width.toFloat(); val h = height.toFloat()
        when (mode) { Mode.ONE -> if (x > 0f && x < w) c.drawRect(x - .6f * d, 0f, x + .6f * d, h, p); Mode.SIDE -> { val m = right.left.toFloat(); c.drawRect(m - .6f * d, 0f, m + .6f * d, h, p) }; Mode.STACK -> { val m = right.top.toFloat(); c.drawRect(0f, m - .6f * d, w, m + .6f * d, p) } }
        crossing?.let { k -> val t = ((SystemClock.uptimeMillis() - k.start) / k.long.toFloat()); if (t > 0f && t < 1f) { fun e(v: Float): Float { return v * v * (3 - 2 * v) }; for (j in 0..5) { val y = k.a + (k.b - k.a) * e((t - j * .035f).coerceAtLeast(0f)); Skin.spark(c, right.left.toFloat(), y, (if (j == 0) 30 else 18 - 2 * j) * d, 1f - j * .15f) } } }
        carried?.draw(c)
    }

    /** What has moved is seen to move: light runs along the line it left, by way of the crease, into the one that took it. */
    fun flow(from: Pane, source: String?, into: String) {
        val to = panes.firstOrNull { it !== from && !it.openNow && it.lines.rows.any { r -> r.path == into } } ?: panes.firstOrNull { !it.openNow && it.lines.rows.any { r -> r.path == into } } ?: return
        if (still) return
        if (mode == Mode.SIDE && to !== from) {
            val a = from.crease(source) ?: (height * .5f); val b = to.crease(into) ?: return; from.run(if (from.openNow) null else source, if (from.side == 0) .1f else .9f, if (from.side == 0) 1f else 0f, 240)
            crossing = Crossing(a, b, SystemClock.uptimeMillis() + 190, 270); to.run(into, if (to.side == 0) 1f else 0f, .5f, 330, 430); postDelayed({ to.ring(into) }, 650); need()
        } else { to.run(into, .5f, null); postDelayed({ to.ring(into) }, 60) }
    }

    // ---- Carrying ----------------------------------------------------------------------------------------------------------------

    /**
     * A pile that hangs from the finger, each file a little behind the one above. Light ones ride well clear of
     * the hand; heavy ones sink towards it and swing slowly.
     */
    private inner class Carry(val what: List<Item>, val from: Pane, var fx: Float, var fy: Float) {
        inner class Card(var x: Float, var y: Float, val i: Item, val pic: android.graphics.Bitmap?) { var vx = 0f; var vy = 0f }
        val total = what.sumOf { it.size }; val w = Hang.weight(total, maxOf(4_000_000_000L, from.lines.rows.maxOfOrNull { it.item.size } ?: 0L))
        val cards = what.take(5).map { i -> Card(fx, fy, i, Reader.ready(i, Catena.PIC) ?: listOf(96, 128, 192, 256, 320, 384, 448, 512).firstNotNullOfOrNull { Reader.ready(i, it) }) }
        var a = 0f; var va = 0f; var far = 0f; var on = false; var sx = fx; var sy = fy; var edgeAt = 0L; var key = ""; var since = 0L; var into: String? = null; var cell: Cell? = null; var pace = 0f; var ending = 0L; var ex = 0f; var ey = 0f; var told = false
        val not = what.map { it.path }.toSet() + what[0].path.substringBeforeLast('/')

        fun step(dt: Float) {
            if (!on) return
            val k = 480f - 310f * w; val dm = 2 * sqrt(k) * (.8f - .2f * w); var tx = fx; var ty = fy - (76 - 36 * w) * d
            if (ending > 0L) { tx = ex; ty = ey }
            cards.forEachIndexed { j, q -> val kk = if (j == 0) k * 1.8f else k * 1.2f; val dd = if (j == 0) dm * 1.4f else dm; q.vx += ((tx - q.x) * kk - q.vx * dd) * dt; q.vy += ((ty - q.y) * kk - q.vy * dd) * dt; q.x += q.vx * dt; q.y += q.vy * dt; tx = q.x + (if (j % 2 == 1) -5 else 6) * d; ty = q.y + (3 + 7 * w) * d }
            va += (((-cards[0].vx / d * .02f).coerceIn(-24f, 24f) - a) * k * .5f - va * dm * .5f) * dt; a += va * dt
            // At speed only what matters is left on the page; still, it all comes back (Concentrato)
            val calm = 1f - (pace / 1400f).coerceIn(0f, 1f); panes.forEach { it.lines.quiet += (calm - it.lines.quiet) * minOf(1f, dt * 9f) }; pace *= .9f; if (ending == 0L) watch()
        }

        private val s = 74 * d; private val r = RectF(); private val src = Rect()
        fun draw(c: Canvas) {
            if (!on) return; val gone = if (ending == 0L) 0f else ((SystemClock.uptimeMillis() - ending) / 170f).coerceIn(0f, 1f); val k = 1f - .55f * gone; val lean = floatArrayOf(0f, -5f, 4f, -8f, 7f); val sv = if (gone > 0f) c.saveLayerAlpha(null, ((1 - gone) * 255).toInt()) else c.save()
            for (j in cards.indices.reversed()) { val q = cards[j]; c.save(); c.translate(q.x, q.y); c.rotate(a + lean[j]); c.scale(k, k); r.set(-s / 2, -s / 2, s / 2, s / 2)
                p.reset(); p.isAntiAlias = true; p.setShadowLayer(12 * d, 0f, 6 * d, 0x80000000.toInt()); p.color = Kit.SURFACE; c.drawRoundRect(r, 6 * d, 6 * d, p); p.clearShadowLayer(); c.clipPath(Path().apply { addRoundRect(r, 6 * d, 6 * d, Path.Direction.CW) })
                if (q.i.dir) { p.color = Kit.SURFACE; c.drawRect(r, p); val l = Strand().apply { x0 = r.left + 9 * d; x1 = r.right - 9 * d; y0 = r.top + 22 * d; y1 = y0; sag = 6 * d + 30 * d * w }; Skin.sling(c, l, here.lines.front, d, null, null); Skin.thread(c, l, d, Kit.CHAMPAGNE) } else Thing.draw(c, q.i, q.pic, RectF(r), src, p); c.restore() }
            if (gone == 0f) {
                val t = act.ink(act.sp(14.5f), Kit.GROUND, 500); val say = into?.let { if (it == Pane.BIN) "Bin" else "Into ${Reader.title(it)}" } ?: "${if (what.size == 1) what[0].name else Words.count(what.size, "thing")}, ${Words.size(total)}"
                val word = android.text.TextUtils.ellipsize(say, t, minOf(width - 60 * d, 300 * d), android.text.TextUtils.TruncateAt.MIDDLE).toString(); val tw = t.measureText(word); val x = cards[0].x.coerceIn(tw / 2 + 24 * d, maxOf(tw / 2 + 24 * d, width - tw / 2 - 24 * d)); val y = maxOf(bars.top + 22 * d, cards[0].y - 62 * d)
                p.reset(); p.isAntiAlias = true; p.color = Kit.CHAMPAGNE; c.drawRoundRect(x - tw / 2 - 14 * d, y - 16 * d, x + tw / 2 + 14 * d, y + 16 * d, 16 * d, 16 * d, p); c.drawText(word, x - tw / 2, y - (t.ascent() + t.descent()) / 2, t)
            }
            c.restoreToCount(sv)
        }

        /** Where it is held, and for how long: over a line, an open folder, the foot, or the cover's edge. */
        private fun watch() {
            val now = SystemClock.uptimeMillis(); val pane = paneAt(fx, fy); var hit: String? = null; var over: Cell? = null
            panes.forEach { q -> if (q.visibility != VISIBLE || q.openNow) q.lines.unaim() else { val r = q.lines.aim(fx - q.x, fy - q.y, not); if (q === pane && r != null && (r.bin || r.item.dir)) hit = r.path } }
            if (pane != null && pane.openNow && pane.seek == null) { val b = pane.listBox; val lx = fx - pane.x - b.left; val ly = fy - pane.y - b.top; if (b.contains((fx - pane.x).toInt(), (fy - pane.y).toInt())) over = pane.cellAt(lx, ly)?.takeIf { it.item?.dir == true && it.item!!.path !in not } }
            if (over !== cell) { cell?.offered = false; over?.offered = true; cell = over }
            val lip = hit == null && over == null && pane != null && pane.overLip(fx - pane.x, fy - pane.y)
            val edge = if (mode != Mode.ONE || gliding) -1 else if (fx < 28 * d && this@Panes.now == 1) 0 else if (fx > width - 28 * d && this@Panes.now == 0) 1 else -1
            val whole = pane?.takeIf { hit == null && over == null && !lip && it.openNow && it.seek == null && !it.shut && it.path != Pane.TWINS && it.path !in not }
            into = hit ?: over?.item?.path ?: whole?.path
            val k = "${pane?.side}|$into|$lip|$edge"; if (k != key) { key = k; since = now; if (into != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
            val age = now - since
            if (edge >= 0 && age > 260) { since = now + 600; settle(edge) }
            if (lip && age > 420) { since = now + 100_000; pane!!.go(Reader.HOME.path) }
            // Waited over, a folder opens, so a file can go deeper without being put down
            if ((hit != null && hit != Pane.BIN || over != null) && age > 900) { since = now + 100_000; val t = into!!; panes.forEach { it.lines.unaim() }; pane!!.go(t) }
            if (pane != null) { val b = pane.listBox; val y = fy - pane.y; val by = if (y < b.top + 44 * d) (y - b.top - 44 * d) / 7f else if (y > b.bottom - 44 * d) (y - b.bottom + 44 * d) / 7f else 0f; if (by != 0f && !lip) { if (pane.openNow) { if (pane.grid.canScrollVertically(if (by < 0) -1 else 1)) pane.grid.scrollListBy(by.toInt()) } else pane.lines.nudge(by) } }
        }
    }
    private var carried: Carry? = null
    val carrying get() = carried?.on == true

    /** Picks up [what] at a point in [from]. The rest of this touch belongs to the pile. */
    fun lift(what: List<Item>, from: Pane, px: Float, py: Float) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); stop(); from.lines.letGo(); carried = Carry(what, from, from.x + px, from.y + py) }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val c = carried?.takeIf { it.ending == 0L } ?: return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> carry(c, e)
            MotionEvent.ACTION_UP -> { carry(c, e); letGo(c, true); lapse(e) }
            MotionEvent.ACTION_CANCEL -> { letGo(c, false); lapse(e) }
        }
        return true
    }
    /** What was first touched is told the touch has ended, so nothing stays pressed. */
    private fun lapse(e: MotionEvent) { val x = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(x); x.recycle(); drag = null }

    private fun carry(c: Carry, e: MotionEvent) {
        c.pace = maxOf(c.pace, hypot(e.x - c.fx, e.y - c.fy) / d * 60); c.fx = e.x; c.fy = e.y; c.far = maxOf(c.far, hypot(e.x - c.sx, e.y - c.sy))
        if (!c.on && c.far > slop) { if (c.told) return; calls.stays(c.what)?.let { c.told = true; low.post { said(it) }; return }; c.on = true; val set = c.what.map { it.path }.toSet(); c.from.cells().forEach { it.lifted = it.item?.path in set } }
        need()
    }
    /** Says why something stays put. Set by the screen that owns the words. */
    var said: (String) -> Unit = {}

    private fun letGo(c: Carry, dropped: Boolean) {
        val into = if (dropped && c.on) c.into else null; c.cell?.offered = false; panes.forEach { it.lines.unaim(); it.lines.quiet = 1f; it.cells().forEach { x -> x.lifted = false } }
        if (!c.on) { carried = null; if (dropped && c.far <= slop) calls.choose(c.from, c.what[0]); need(); return }
        c.ending = SystemClock.uptimeMillis(); c.ex = c.fx; c.ey = c.fy + if (into != null) 10 * d else -40 * d
        postDelayed({ if (carried === c) carried = null; invalidate(); if (into != null) { performHapticFeedback(HapticFeedbackConstants.CONFIRM); calls.drop(c.what, into) }; need() }, if (still) 0 else 165); need()
    }

    /** Each panel's foot says the right names, whichever it is. */
    fun tell() { panes.forEach { it.pair.tell(Reader.title(left.path), Reader.title(right.path), now) } }
}
