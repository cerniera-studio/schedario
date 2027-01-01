package com.cerniera.schedario

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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
 * The two panels, the light behind them, the rail beside them and the crease between.
 *
 * Main screen: one panel beside the rail, or two, split by the crease: side by side, or one above the other when
 * it's turned. Cover: one at a time,
 * the right one first (the cover lies over the main screen's right half), and a swipe to the other
 * (Mechack, 26 Dec 2026: "the same or better" than Solid Explorer's): exactly under the finger, finished by a
 * spring at the finger's own speed, and caught mid-flight by a touch. [x]: 0 the right panel, the width the left.
 */
class Panes(private val act: Activity, host: Pane.Host, private val calls: Calls, go: Side.Calls) : FrameLayout(act) {
    interface Calls {
        /** A carried pile let go over a folder, or the bin. */
        fun drop(what: List<Item>, into: String)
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
    /** On the main screen, both panels at once: the dock's own key. */
    var two = false; set(v) { if (field != v) { field = v; requestLayout() } }
    /** Room for two panels side by side, whether or not both are open. */
    var broad = false; private set
    val rail = Side(act, go)
    /** How much of the page the rail takes; 0 when there's none. */
    var rw = 0; private set

    private val d = resources.displayMetrics.density
    /** What was just done, with its way back: over the foot of the panel it belongs to. */
    val low = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
    private var bars = Rect(); private var ime = 0

    init {
        setBackgroundColor(Tint.ground); clipChildren = false; isMotionEventSplittingEnabled = false
        panes.forEach { addView(it) }; addView(rail); addView(low)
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
            val n = if (dt > .012f) 2 else 1; dt /= n
            carried?.let { c -> repeat(n) { c.step(dt) }; live = true; invalidate() }
            if (live) need() else last = 0L
        }
    }
    fun need() { if (!ticking) { ticking = true; postOnAnimation(tick) } }

    // ---- Laying out -----------------------------------------------------------------------------------------------------

    private fun choose(w: Int, h: Int): Mode {
        val wd = w / d; val hd = h / d; short = wd >= 600 && hd < 520; broad = wd >= 600 && !short
        return when {
            wd < 600 -> Mode.ONE
            short -> if (split) Mode.SIDE else Mode.ONE
            !two -> Mode.ONE
            // Turned, the main screen's crease runs across. Only the whole screen has the crease in its middle
            Hinge.unfolded(act) && !act.isInMultiWindowMode && display?.rotation.let { it == 1 || it == 3 } -> Mode.STACK
            else -> Mode.SIDE
        }
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); val m = choose(w, h); if (m != mode) { mode = m; stop() }
        rw = if (mode == Mode.ONE && w >= 700 * d) act.px(if (short) 148 else 164) + bars.left else 0; rail.visibility = if (rw > 0) VISIBLE else GONE; if (rw > 0) { rail.shape(short, Rect(bars.left, bars.top, 0, bars.bottom)); rail.measure(MeasureSpec.makeMeasureSpec(rw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)) }
        val pw = if (mode == Mode.SIDE) w / 2 else w - rw; val ph = if (mode == Mode.STACK) h / 2 else h
        panes.forEachIndexed { i, p ->
            p.shore(if (rw > 0) Triple(w / d, h / d, rw / d) else null); p.arrange(Rect(if (mode == Mode.SIDE && i == 1 || rw > 0) 0 else bars.left, if (mode == Mode.STACK && i == 1) 0 else bars.top, if (mode == Mode.SIDE && i == 0) 0 else bars.right, if (mode == Mode.STACK && i == 0) 0 else bars.bottom), rw > 0, if (mode == Mode.STACK && i == 0) maxOf(0, ime - h / 2) else ime)
            p.measure(MeasureSpec.makeMeasureSpec(if (mode == Mode.SIDE && i == 1) w - pw else pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(if (mode == Mode.STACK && i == 1) h - ph else ph, MeasureSpec.EXACTLY))
        }
        low.measure(MeasureSpec.makeMeasureSpec(minOf((if (mode == Mode.SIDE) pw else pw - bars.right - (if (rw > 0) 0 else bars.left)) - act.px(24), act.px(480)), MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t; fun View.at(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        rail.at(0, 0); left.at(rw, 0); when (mode) { Mode.ONE -> right.at(rw, 0); Mode.SIDE -> right.at(w / 2, 0); Mode.STACK -> right.at(0, h / 2) }
        val p = here; low.at(p.left + (p.width - low.measuredWidth) / 2, p.top + p.height - p.footH - act.px(12) - low.measuredHeight)
        if (!gliding && drag == null) x = if (now == 1) 0f else (w - rw).toFloat()
        place(); inert(); post { calls.turned() }
    }

    // ---- The swipe ----------------------------------------------------------------------------------------------------------

    private var x = 0f; private var glide: Glide? = null; private var began = 0L; private var going = 1; private val gliding get() = glide != null
    private class Drag(val from: Float) { var x0 = 0f; var y0 = 0f; var on = false }
    private var drag: Drag? = null; private var pace: VelocityTracker? = null
    private val slop = ViewConfiguration.get(act).scaledTouchSlop.toFloat()

    /** How far a panel slides to be out of sight. */
    private val across get() = (width - rw).toFloat()
    private fun place() {
        val w = across; if (w <= 0f) return
        if (mode != Mode.ONE) { panes.forEach { it.translationX = 0f; it.visibility = VISIBLE }; invalidate(); return }
        left.translationX = x - w; right.translationX = x; val was = panes.map { it.visibility }
        left.visibility = if (x <= 0f) INVISIBLE else VISIBLE; right.visibility = if (x >= w) INVISIBLE else VISIBLE; if (was != panes.map { it.visibility }) post { calls.turned() }; invalidate()
    }

    private val frame = object : Runnable {
        override fun run() { val g = glide ?: return; val s = (SystemClock.uptimeMillis() - began + 8) / 1000f; if (g.done(s)) { x = g.to; stop(); land(); return }; x = g.at(s); place(); postOnAnimation(this) }
    }
    private fun stop() { removeCallbacks(frame); glide = null }

    /** Sends the panels to rest with [side] showing, starting at [speed] px a second. */
    fun settle(side: Int, speed: Float = 0f) {
        if (mode != Mode.ONE) { touch(side); return }
        stop(); going = side; val to = if (side == 1) 0f else across; if (still || width == 0 || broad) { x = to; land(); return }
        glide = Glide(x, to, speed); began = SystemClock.uptimeMillis(); postOnAnimation(frame)
    }
    private fun touch(side: Int) { if (now != side) { now = side; requestLayout(); calls.turned() } }
    private fun land() { val moved = going != now; now = going; place(); inert(); if (moved) { performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK); requestLayout(); calls.turned() } }
    private fun inert() = panes.forEachIndexed { i, p -> p.importantForAccessibility = if (mode != Mode.ONE || i == now) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    private fun paneAt(px: Float, py: Float): Pane? = panes.firstOrNull { it.visibility == VISIBLE && px >= it.x && px < it.x + it.width && py >= it.y && py < it.y + it.height }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mode != Mode.ONE) { paneAt(e.x, e.y)?.let { touch(it.side) }; drag = null; return false }; if (paneAt(e.x, e.y)?.slides(e.rawX, e.rawY) == true) { drag = null; return false }; if (broad || e.x < rw) { drag = null; return false }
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
        g.on = true; g.x0 += if (dx > 0) slop else -slop; return true
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pace?.addMovement(e); val g = drag ?: return e.actionMasked == MotionEvent.ACTION_DOWN
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (begins(e)) follow(g, e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Where the finger left counts, even if no move told of it
                if (e.actionMasked == MotionEvent.ACTION_UP && begins(e)) follow(g, e)
                pace?.computeCurrentVelocity(1000, 12000f); val v = if (e.actionMasked == MotionEvent.ACTION_UP && g.on) pace?.xVelocity ?: 0f else 0f; drag = null; settle(if (Glide.onward(x, across, v, 360 * d, now == 0)) 0 else 1, v)
            }
        }
        return true
    }
    private fun follow(g: Drag, e: MotionEvent) { val w = across; val raw = g.from + e.x - g.x0; x = if (raw < 0) Glide.give(raw, w) else if (raw > w) w + Glide.give(raw - w, w) else raw; place() }

    // ---- The light behind, and the crease --------------------------------------------------------------------------------------

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val sky = Still { invalidate() }

    override fun drawChild(c: Canvas, v: View, t: Long): Boolean {
        // A panel on its way out slides under the rail, not over it
        if (v is Pane && rw > 0 && v.translationX != 0f) { val s = c.save(); c.clipRect(rw, 0, width, height); val r = super.drawChild(c, v, t); c.restoreToCount(s); return r }; return super.drawChild(c, v, t)
    }
    override fun dispatchDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val n = Kit.dark; val k = .8f; val wd = w / d; val hd = h / d; val r = rw / d; sky.ask("$width|$height|$rw|$n", (wd * k).toInt(), (hd * k).toInt()) { it.scale(k, k); Sky.paint(it, wd, hd, r, n) }
        sky.b?.let { b -> val a = if (still) 1f else ((SystemClock.uptimeMillis() - sky.since) / 260f).coerceIn(0f, 1f); p.reset(); p.isFilterBitmap = true; p.alpha = (a * 255).toInt(); c.drawBitmap(b, null, RectF(0f, 0f, w, h), p); if (a < 1f) postInvalidateOnAnimation() }
        c.save(); c.scale(d, d); Sky.edges(c, wd, hd, r, if (rw > 0 || panes.any { it.bare && it.visibility == VISIBLE }) 1f else .3f); c.restore(); super.dispatchDraw(c); p.reset(); p.isAntiAlias = true; p.color = Tint.champ
        when (mode) { Mode.ONE -> if (x > 0f && x < across) c.drawRect(rw + x - .6f * d, 0f, rw + x + .6f * d, h, p); Mode.SIDE -> { val m = right.left.toFloat(); c.drawRect(m - .5f * d, 0f, m + .5f * d, h, p) }; Mode.STACK -> { val m = right.top.toFloat(); c.drawRect(0f, m - .5f * d, w, m + .5f * d, p) } }
        // By day the rail is pale and a page's head is dark: the phone's own marks, set light for the head, need shade over the rail
        if (!Kit.dark && rw > 0 && !here.bare) { val t = bars.top * 1.5f; p.reset(); p.shader = android.graphics.LinearGradient(0f, 0f, 0f, t, 0xA8141A17.toInt(), 0x00141A17, android.graphics.Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, t, p) }
        carried?.draw(c); dust?.let { if (it.draw(c)) postInvalidateOnAnimation() else { dust = null; it.then() } }; fall?.let { if (it.draw(c)) postInvalidateOnAnimation() else fall = null }
    }
    var dust: Dust? = null; set(v) { field = v; invalidate() }; var fall: Fall? = null; set(v) { field = v; invalidate() }

    // ---- Carrying ----------------------------------------------------------------------------------------------------------------

    /**
     * A pile that hangs from the finger, each file a little behind the one above. Light ones ride well clear of
     * the hand; heavy ones sink towards it and swing slowly.
     */
    private inner class Carry(val what: List<Item>, val from: Pane, var fx: Float, var fy: Float) {
        inner class Card(var x: Float, var y: Float, val i: Item, val pic: android.graphics.Bitmap?) { var vx = 0f; var vy = 0f }
        val total = what.sumOf { it.size }; val w = Hang.weight(total, 4_000_000_000L)
        val cards = what.take(5).map { i -> Card(fx, fy, i, listOf(96, 128, 192, 256, 320, 384, 448, 512).firstNotNullOfOrNull { Reader.ready(i, it) }) }
        var a = 0f; var va = 0f; var far = 0f; var on = false; var sx = fx; var sy = fy; var edgeAt = 0L; var key = ""; var since = 0L; var into: String? = null; var cell: Cell? = null; var pace = 0f; var ending = 0L; var ex = 0f; var ey = 0f; var told = false; var way = ""; var edged = false; var turned = false
        val not = what.map { it.path }.toSet() + what[0].path.substringBeforeLast('/')

        fun step(dt: Float) {
            if (!on) return
            val k = 480f - 310f * w; val dm = 2 * sqrt(k) * (.8f - .2f * w); var tx = fx; var ty = fy - (76 - 36 * w) * d
            if (ending > 0L) { tx = ex; ty = ey }
            cards.forEachIndexed { j, q -> val kk = if (j == 0) k * 1.8f else k * 1.2f; val dd = if (j == 0) dm * 1.4f else dm; q.vx += ((tx - q.x) * kk - q.vx * dd) * dt; q.vy += ((ty - q.y) * kk - q.vy * dd) * dt; q.x += q.vx * dt; q.y += q.vy * dt; tx = q.x + (if (j % 2 == 1) -5 else 6) * d; ty = q.y + (3 + 7 * w) * d }
            va += (((-cards[0].vx / d * .02f).coerceIn(-24f, 24f) - a) * k * .5f - va * dm * .5f) * dt; a += va * dt
            if (ending == 0L) watch()
        }

        private val s = 74 * d; private val r = RectF(); private val src = Rect()
        fun draw(c: Canvas) {
            if (!on) return; val gone = if (ending == 0L) 0f else ((SystemClock.uptimeMillis() - ending) / 170f).coerceIn(0f, 1f); val k = 1f - .55f * gone; val lean = floatArrayOf(0f, -5f, 4f, -8f, 7f); val sv = if (gone > 0f) c.saveLayerAlpha(null, ((1 - gone) * 255).toInt()) else c.save()
            for (j in cards.indices.reversed()) { val q = cards[j]; c.save(); c.translate(q.x, q.y); c.rotate(a + lean[j]); c.scale(k, k); r.set(-s / 2, -s / 2, s / 2, s / 2)
                p.reset(); p.isAntiAlias = true; p.setShadowLayer(12 * d, 0f, 6 * d, 0x80000000.toInt()); if (!q.i.dir) { p.color = Kit.SURFACE; c.drawRoundRect(r, 14 * d, 14 * d, p) }; p.clearShadowLayer()
                if (q.i.dir) { c.translate(r.left, r.top + 4 * d); c.scale(d, d); Folder.draw(c, 74f, 66f, Skin.of(q.i.path, Reader.HOME.path), q.i.path) } else { c.clipPath(android.graphics.Path().apply { addRoundRect(r, 14 * d, 14 * d, android.graphics.Path.Direction.CW) }); Thing.draw(c, q.i, q.pic, RectF(r), src, p) }; c.restore() }
            if (gone == 0f) {
                val t = act.ink(act.sp(14.5f), Tint.onFoil, 500); val say = way.ifEmpty { null } ?: into?.let { if (it == Pane.BIN) "Into the bin" else "Into ${Reader.title(it)}" } ?: "${if (what.size == 1) what[0].name else Words.count(what.size, "thing")}, ${Words.size(total)}"
                val word = android.text.TextUtils.ellipsize(say, t, minOf(width - 60 * d, 300 * d), android.text.TextUtils.TruncateAt.MIDDLE).toString(); val tw = t.measureText(word); val x = cards[0].x.coerceIn(tw / 2 + 24 * d, maxOf(tw / 2 + 24 * d, width - tw / 2 - 24 * d)); val y = maxOf(bars.top + 22 * d, cards[0].y - 62 * d)
                p.reset(); p.isAntiAlias = true; p.color = Tint.foil[1]; c.drawRoundRect(x - tw / 2 - 16 * d, y - 17 * d, x + tw / 2 + 16 * d, y + 17 * d, 17 * d, 17 * d, p); c.drawText(word, x - tw / 2, y - (t.ascent() + t.descent()) / 2, t)
            }
            // At an edge that leads somewhere, the edge itself is lit
            if (way.isNotEmpty() && gone == 0f) { p.reset(); p.color = Tint.champ; val x = if (fx < width / 2f) 0f else width - 3 * d; c.drawRect(x, fy - 60 * d, x + 3 * d, fy + 60 * d, p) }
            c.restoreToCount(sv)
        }

        /** Where it is held, and for how long: over a folder, a page, the bin, or an edge of the screen. */
        private fun watch() {
            val now = SystemClock.uptimeMillis(); val pane = paneAt(fx.coerceIn(rw + 1f, width - 1f), fy.coerceIn(1f, height - 1f)); var over: Cell? = null; val lx = fx - (pane?.x ?: 0f); val ly = fy - (pane?.y ?: 0f)
            // The inner edge turns to the other panel; the outer one goes up a folder (Mechack, 28 Dec 2026: "Yes that's correct")
            // Having just turned, the finger is on the new panel's outer edge: it must come away before that edge means anything
            val l = fx < 26 * d; val r = fx > width - 26 * d; val other = mode == Mode.ONE && !broad && !gliding && (if (this@Panes.now == 0) r else l)
            if (!l && !r) turned = false
            val glass = rw > 0 && rail.overBin(fx, fy); val out = !other && !glass && !turned && pane != null && !pane.atHome && pane.seek == null && (when (mode) { Mode.ONE -> if (this@Panes.now == 0 && !broad) l else r; Mode.SIDE -> if (pane.side == 0) l else r; else -> l })
            val bin = glass || !other && !out && pane != null && pane.overBin(lx, ly); panes.forEach { it.dock.offered = bin && !glass && it === pane }; rail.glass.offered = glass
            if (!other && !out && !bin && pane != null && !pane.atHome && pane.seek == null) { val b = pane.listBox; if (b.contains(lx.toInt(), ly.toInt())) over = pane.cellAt(lx - b.left, ly - b.top)?.takeIf { it.item?.dir == true && it.item!!.path.startsWith("/") && it.item!!.path !in not } }
            if (over !== cell) { cell?.offered = false; over?.offered = true; cell = over }
            // From Home there is only one way on: into the folders
            val folders = !other && !out && !bin && pane != null && pane.atHome; val whole = pane?.takeIf { !other && !out && !bin && over == null && !it.atHome && it.seek == null && !it.shut && it.real && it.path !in not }
            into = if (bin) Pane.BIN else over?.item?.path ?: whole?.path
            way = if (other) "To ${panes[1 - this@Panes.now].says}" else if (out) "Up to ${Reader.title(pane!!.above())}" else if (folders) "Opening Folders" else ""
            val k = "${pane?.side}|$into|$folders|$way"; if (k != key) { since = if (other || out) (if (edged && since > now) since else now) else now; edged = other || out; key = k; if (into != null && !bin) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
            val age = now - since
            if (other && age > 260) { since = now + 600; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); turned = true; settle(1 - this@Panes.now) }
            // After one folder it waits longer before another, or resting there would climb straight past where he meant
            if (out && age > 420) { since = now + 800; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); pane!!.climb() }
            if (folders && age > 420) { since = now + 1000; pane!!.go(Reader.HOME.path) }
            // Waited over, a folder opens, so a file can go deeper without being put down
            if (over != null && age > 900) { since = now + 400; pane!!.go(into!!) }
            if (pane != null && !other && !out && !bin && !pane.atHome) { val b = pane.listBox; val by = if (ly < b.top + 44 * d) (ly - b.top - 44 * d) / 7f else if (ly > b.bottom - 44 * d && ly < b.bottom) (ly - b.bottom + 44 * d) / 7f else 0f; if (by != 0f && pane.grid.canScrollVertically(if (by < 0) -1 else 1)) pane.grid.scrollListBy(by.coerceIn(-9 * d, 9 * d).toInt()) }
        }
    }
    private var carried: Carry? = null
    val carrying get() = carried?.on == true

    /** Picks up [what] at a point in [from]. The rest of this touch belongs to the pile. */
    fun lift(what: List<Item>, from: Pane, px: Float, py: Float) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); stop(); carried = Carry(what, from, from.x + px, from.y + py) }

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
        if (!c.on && c.far > slop) { if (c.told) return; calls.stays(c.what)?.let { c.told = true; low.post { said(it) }; return }; c.on = true; panes.forEach { it.called = true }; val set = c.what.map { it.path }.toSet(); c.from.cells().forEach { it.lifted = it.item?.path in set } }
        need()
    }
    /** Says why something stays put. Set by the screen that owns the words. */
    var said: (String) -> Unit = {}

    private fun letGo(c: Carry, dropped: Boolean) {
        val into = if (dropped && c.on) c.into else null; c.cell?.offered = false; rail.glass.offered = false; panes.forEach { it.dock.offered = false; it.called = false; it.cells().forEach { x -> x.lifted = false } }
        // Never carried: the menu came up with the hold, and stays now the finger has gone
        if (!c.on) { carried = null; need(); return }
        c.ending = SystemClock.uptimeMillis(); c.ex = c.fx; c.ey = c.fy + if (into != null) 10 * d else -40 * d
        postDelayed({ if (carried === c) carried = null; invalidate(); if (into != null) { performHapticFeedback(HapticFeedbackConstants.CONFIRM); calls.drop(c.what, into) }; need() }, if (still) 0 else 165); need()
    }

    /** Each dock knows what's lit, and the rail where he is. */
    fun tell() { panes.forEach { it.tellDock(broad, mode != Mode.ONE) }; if (rw > 0) rail.tell(if (here.seek != null) "" else here.path) }
    fun dress() { setBackgroundColor(Tint.ground); panes.forEach { it.dress() }; rail.dress(); invalidate() }

    /** The Homes that can be seen, for the light that leans across them. */
    val homes get() = panes.filter { it.atHome && it.visibility == VISIBLE }
    /** Every leaf that can be seen, Home's or Make room's. */
    val leaves: List<android.view.View> get() = panes.filter { it.visibility == VISIBLE && it.bare }.map { if (it.inRoom) it.den.leaf else it.start.leaf }
}

/**
 * What is deleted goes to dust. It drifts up into the leaf, whose room it gives back, or thins away where there is none
 * to go to. [from]: the pictures, and where each stands; [to]: the leaf's middle, in the same measure.
 */
class Dust(from: List<Pair<android.graphics.Bitmap, RectF>>, private val to: android.graphics.PointF?, private val d: Float, val then: () -> Unit) {
    private class Bit(val x: Float, val y: Float, val r: Float, val c: Int, val t: Float, val vx: Float, val vy: Float, val w: Float)
    private val bits = ArrayList<Bit>(); private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val t0 = SystemClock.uptimeMillis()
    init {
        val z = java.util.Random(7); val n = 14; from.take(8).forEachIndexed { k, (b0, at) -> val b = if (b0.config == android.graphics.Bitmap.Config.HARDWARE) b0.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b0; val s = android.graphics.Bitmap.createScaledBitmap(b, n, n, true)
            for (i in 0 until n * n) { val c = s.getPixel(i % n, i / n); if (c ushr 24 > 60) bits += Bit(at.left + (i % n + .5f) * at.width() / n, at.top + (i / n + .5f) * at.height() / n, maxOf(1.3f * d, at.width() / n * .55f), c or (255 shl 24), z.nextFloat() * .4f + i / n / n.toFloat() * .3f + k * .08f, (z.nextFloat() - .5f) * 70 * d, (-90 - z.nextFloat() * 170) * d, z.nextFloat() * 6) } }
    }
    /** False once the last of it has gone. */
    fun draw(c: Canvas): Boolean {
        val t = (SystemClock.uptimeMillis() - t0) / 1000f; val long = if (to != null) 1.35f else .95f; var live = false
        for (b in bits) {
            val u = (t - b.t) / long; if (u >= 1) continue; live = true; val k = maxOf(0f, u); val e = k * k; p.color = if (k > .4f) 0xFFF1D8A4.toInt() else b.c; p.alpha = ((if (to != null) minOf(1f, (1 - k) * 2.2f) else 1 - e) * 255).toInt(); val r = b.r * (1 - k * .7f)
            val s = kotlin.math.sin(k * 6 + b.w); val x: Float; val y: Float
            if (to != null) { val m = k * k * (3 - 2 * k); x = b.x + (to.x + b.vx * 1.3f - b.x) * m + s * 52 * d * k * (1 - k); y = b.y + (to.y + (b.w - 3) * 3 * d - b.y) * m - kotlin.math.sin(k * 3.14f) * 30 * d } else { x = b.x + b.vx * k + s * 13 * d * k; y = b.y + b.vy * e * 1.5f }
            if (k == 0f) c.drawRect(x - r, y - r, x + r, y + r, p) else c.drawCircle(x, y, r, p)
        }
        return live
    }
}

/** What was chosen drops into the dock, one just after another: on its way out, and still to be had back. */
class Fall(private val from: List<Pair<android.graphics.Bitmap, RectF>>, private val to: android.graphics.PointF, private val d: Float) {
    private val t0 = SystemClock.uptimeMillis(); private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF(); private val src = Rect(); private val q = android.graphics.Path()
    fun draw(c: Canvas): Boolean {
        var live = false; from.take(16).forEachIndexed { i, (b0, at) ->
            val u = (SystemClock.uptimeMillis() - t0 - i * 22) / 430f; if (u >= 1f) return@forEachIndexed; live = true; val k = maxOf(0f, u).let { it * it * (3 - 2 * it) }; val s = at.width() / 2 * (1 - .75f * k); val x = at.centerX() + (to.x - at.centerX()) * k; val y = at.centerY() + (to.y - at.centerY()) * k
            r.set(x - s, y - s, x + s, y + s); val m = minOf(b0.width, b0.height); src.set((b0.width - m) / 2, (b0.height - m) / 2, (b0.width + m) / 2, (b0.height + m) / 2); c.save(); q.rewind(); q.addRoundRect(r, 13 * d * (1 - .6f * k), 13 * d * (1 - .6f * k), android.graphics.Path.Direction.CW); c.clipPath(q); p.alpha = (255 * (1 - k * k)).toInt(); c.drawBitmap(b0, src, r, p); c.restore()
        }
        return live
    }
}
