package com.cerniera.schedario

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.cerniera.kit.Hinge
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.rounded
import com.cerniera.kit.text
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The two panes and everything that stays still around them.
 *
 * Main screen: a pane either side of the crease; turned, the crease runs across, so one above and one
 * below. Cover: one pane at a time, the right one first (the cover lies over the main screen's right
 * half), and a swipe carries you to the other. The controls and the title stay put; only files move.
 *
 * The swipe (Mechack, 26 Dec 2026: "the same or better" than Solid Explorer's): the pane is under the
 * finger exactly, from anywhere in the list; on release a spring takes over at the finger's speed; a
 * touch catches it mid-flight. [x] is how far the panes have come: 0 the right pane, the width the left.
 */
class Panes(private val act: Activity, host: Pane.Host, private val calls: Calls) : FrameLayout(act) {
    interface Calls {
        fun up(p: Pane)
        fun view(p: Pane)
        fun settings()
        /** A carried pile let go over a folder. */
        fun drop(what: List<Item>, into: String)
        /** Picked up and put straight down again: chosen instead. */
        fun choose(p: Pane, i: Item)
        fun turned()
    }
    enum class Mode { ONE, SIDE, STACK }

    val left = Pane(act, 0, host); val right = Pane(act, 1, host)
    val panes = listOf(left, right)
    /** The pane last used: 0 left, 1 right. Back, View and what is dropped by button all act on it. */
    var now = 1; private set
    val here get() = panes[now]
    val there get() = panes[1 - now]
    var mode = Mode.ONE; private set
    var short = false; private set
    /** On the turned cover, both panes at once: his choice, off to start. */
    var split = false; set(v) { if (field != v) { field = v; requestLayout() } }

    private val d = resources.displayMetrics.density
    private val shades = List(2) { View(act).apply { setBackgroundColor(-0x1000000); alpha = 0f; isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO } }
    private val seam = Seam(act)
    private val veilTop = Veil(act, true); private val veilLow = Veil(act, false); private val veilMid = Veil(act, true)
    private val heads = List(2) { Head(act, it) }
    val dock = Dock(act)
    val swatch = Swatch(act)
    private val tag = act.text("", 14f, Kit.INK, 500).apply { rotation = 90f; alpha = 0f; setPadding(act.px(14), act.px(7), act.px(14), act.px(7)); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    /** Bars that take the dock's place or sit over it: what's chosen, and what was just done. */
    val low = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
    /** Side by side, the bars belong to one pane, clear of the crease. */
    var lowSide = 1
    private var carried: Carry? = null

    private var bars = intArrayOf(0, 0, 0, 0)

    init {
        setBackgroundColor(Kit.GROUND); clipChildren = false; isMotionEventSplittingEnabled = false
        panes.forEachIndexed { i, p -> addView(p); addView(shades[i]) }
        addView(seam); addView(veilTop); addView(veilMid); addView(veilLow); addView(tag); heads.forEach { addView(it) }; addView(swatch); addView(dock); addView(low)
        setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val n = intArrayOf(b.left, b.top, b.right, b.bottom); if (!n.contentEquals(bars)) { bars = n; requestLayout() }
            i
        }
        tell()
    }

    // ---- Laying out -------------------------------------------------------------------------------

    private fun choose(w: Int, h: Int): Mode {
        val wd = w / d; val hd = h / d
        short = wd >= 600 && hd < 480
        return when {
            wd < 600 -> Mode.ONE
            short -> if (split) Mode.SIDE else Mode.ONE
            // Turned, the main screen's crease runs across. Only the whole screen has the crease in its middle
            Hinge.unfolded(act) && !act.isInMultiWindowMode && display?.rotation.let { it == 1 || it == 3 } -> Mode.STACK
            else -> Mode.SIDE
        }
    }

    private val headH get() = (if (short) 60f else 88f).let { (it * maxOf(1f, resources.configuration.fontScale * .94f) * d).toInt() }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs)
        val m = choose(w, h); if (m != mode) { mode = m; stop() }
        fun View.size(a: Int, b: Int) = measure(MeasureSpec.makeMeasureSpec(a.coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b.coerceAtLeast(0), MeasureSpec.EXACTLY))
        val pw = if (mode == Mode.SIDE) w / 2 else w; val ph = if (mode == Mode.STACK) h / 2 else h
        // Everything that changes a pane's or a title's own room is settled here, before it is measured. Done while
        // laying out, Android drops the next request to lay out, and a sheet or a bar is left where it was
        val side = act.px(14); val one = mode == Mode.ONE; val foot = if (one && !short) bars[3] + act.px(80) else bars[3] + act.px(14)
        panes.forEachIndexed { i, p ->
            // Kept clear of the crease on the side that meets it
            val fold = act.px(22)
            p.inset(if (mode == Mode.SIDE && i == 1) fold else side + bars[0], (if (mode == Mode.STACK && i == 1) act.px(4) else bars[1]) + headH,
                if (mode == Mode.SIDE && i == 0) fold else side + bars[2], if (mode == Mode.STACK && i == 0) act.px(20) else foot + (if (low.childCount > 0 && (mode != Mode.SIDE || i == lowSide)) act.px(64) else 0))
        }
        heads.forEachIndexed { i, x -> x.arrange(!one, if (!one && i == 1) act.px(66) else 0, if (mode == Mode.SIDE && i == 1) act.px(28) else act.px(20), bars[2] + act.px(16)) }
        panes.forEachIndexed { i, p -> p.size(if (mode == Mode.SIDE && i == 1) w - pw else pw, if (mode == Mode.STACK && i == 1) h - ph else ph); shades[i].size(pw, ph) }
        val dockH = act.px(56)
        val dockW = if (short) minOf(act.px(392), w / 2) else minOf(w - bars[0] - bars[2] - act.px(24), act.px(480))
        dock.size(dockW, dockH)
        heads.forEach { it.size(when { mode == Mode.SIDE -> pw; mode == Mode.STACK -> w; short -> w - dockW - act.px(96); else -> w - act.px(84) }, headH) }
        swatch.size(act.px(58), act.px(48))
        seam.size(if (mode == Mode.STACK) w else act.px(44), if (mode == Mode.STACK) act.px(44) else h)
        veilTop.size(w, bars[1] + headH + act.px(8)); veilMid.size(w, headH + act.px(8)); veilLow.size(w, bars[3] + act.px(84))
        tag.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        low.measure(MeasureSpec.makeMeasureSpec(if (mode == Mode.SIDE) minOf(pw - act.px(36) - maxOf(bars[0], bars[2]), act.px(560)) else minOf(w - bars[0] - bars[2] - act.px(20), act.px(560)), MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        carried?.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun View.at(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        val one = mode == Mode.ONE
        when (mode) {
            Mode.ONE -> panes.forEach { it.at(0, 0) }
            Mode.SIDE -> { left.at(0, 0); right.at(w / 2, 0) }
            Mode.STACK -> { left.at(0, 0); right.at(0, h / 2) }
        }
        panes.forEachIndexed { i, p ->
            shades[i].layout(p.left, p.top, p.right, p.bottom)
            p.translationZ = 0f
        }
        heads[0].at(if (one) bars[0] else bars[0].coerceAtMost(w), bars[1])
        when (mode) { Mode.ONE -> heads[1].at(bars[0], bars[1]); Mode.SIDE -> heads[1].at(w / 2, bars[1]); Mode.STACK -> heads[1].at(bars[0], h / 2 + act.px(4)) }
        if (short && one) dock.at(w - bars[2] - act.px(12) - dock.measuredWidth, bars[1] + (headH - dock.measuredHeight) / 2)
        else dock.at((w - dock.measuredWidth) / 2, h - bars[3] - act.px(12) - dock.measuredHeight)
        if (!one) dock.visibility = INVISIBLE else if (low.childCount == 0) dock.visibility = VISIBLE
        val sy = (headH - swatch.measuredHeight) / 2 - if (short) 0 else act.px(6)
        when {
            short && one -> swatch.at(dock.left - act.px(9) - swatch.measuredWidth, bars[1] + sy)
            one -> swatch.at(w - bars[2] - act.px(16) - swatch.measuredWidth, bars[1] + sy)
            else -> swatch.at(w - bars[2] - act.px(16 + 48 * 2 + 12) - swatch.measuredWidth, (if (mode == Mode.STACK) h / 2 + act.px(4) else bars[1]) + sy)
        }
        when (mode) { Mode.ONE -> seam.at(-seam.measuredWidth / 2, 0); Mode.SIDE -> seam.at(w / 2 - seam.measuredWidth / 2, 0); Mode.STACK -> seam.at(0, h / 2 - seam.measuredHeight / 2) }
        seam.across = mode == Mode.STACK
        veilTop.at(0, 0); veilMid.at(0, h / 2 + act.px(1)); veilMid.visibility = if (mode == Mode.STACK) VISIBLE else INVISIBLE
        veilLow.at(0, h - veilLow.measuredHeight); veilLow.visibility = if (one && !short) VISIBLE else INVISIBLE
        tag.at(0, 0)
        low.at(if (mode == Mode.SIDE) panes[lowSide].let { it.left + (it.width - low.measuredWidth) / 2 } else (w - low.measuredWidth) / 2, h - bars[3] - act.px(if (one && !short) 12 else 14) - low.measuredHeight)
        carried?.at(0, 0)
        if (raf == 0 && drag == null) x = if (now == 1) 0f else w.toFloat()
        place(); inert()
        post { calls.turned() }
    }

    // ---- The swipe ----------------------------------------------------------------------------------

    private var x = 0f
    private var raf = 0
    private var glide: Glide? = null; private var began = 0L; private var going = 1
    private class Drag(val from: Float) { var x0 = 0f; var y0 = 0f; var on = false }
    private var drag: Drag? = null
    private var pace: VelocityTracker? = null
    private var fy = 0f
    private val slop = ViewConfiguration.get(act).scaledTouchSlop.toFloat()

    private fun place() {
        val w = width.toFloat(); if (w == 0f) return
        if (mode != Mode.ONE) {
            panes.forEach { it.translationX = 0f }; shades.forEach { it.translationX = 0f; it.alpha = 0f }; seam.translationX = 0f; seam.depth = .8f
            heads.forEach { it.alpha = 1f; it.translationX = 0f; it.visibility = VISIBLE }; tag.alpha = 0f; return
        }
        val q = (x / w).coerceIn(0f, 1f); val mid = sin(PI * q).toFloat()
        left.translationX = x - w; right.translationX = x; shades[0].translationX = x - w; shades[1].translationX = x
        // The light goes with the finger, so whichever pane lands is already lit
        shades[0].alpha = .34f * (1 - q); shades[1].alpha = .34f * q
        left.visibility = if (x <= 0f) INVISIBLE else VISIBLE; right.visibility = if (x >= w) INVISIBLE else VISIBLE
        seam.translationX = x; seam.depth = .45f + .55f * mid
        floatArrayOf(q, 1 - q).forEachIndexed { i, v -> val o = (v * 2 - 1).coerceIn(0f, 1f); heads[i].alpha = o; heads[i].visibility = if (o > 0f) VISIBLE else INVISIBLE; heads[i].translationX = (if (i == 1) 1 else -1) * (1 - v) * 46 * d }
        dock.pair.at(q, mid)
        // The folder being pulled in says its name at the join, until its title has taken over
        val pull = if (now == 1) q else 1 - q
        tag.alpha = (pull * 9 - .35f).coerceIn(0f, 1f) * ((.62f - pull) * 8).coerceIn(0f, 1f)
        val tw = tag.measuredWidth; val th = tag.measuredHeight
        tag.pivotX = tw / 2f; tag.pivotY = th / 2f
        tag.translationX = x + (if (now == 1) -1 else 1) * (th / 2f + 6 * d) - tw / 2f
        tag.translationY = (fy - th / 2f).coerceIn(headH + bars[1] + tw / 2f, maxOf(headH + bars[1] + tw / 2f, height - bars[3] - 100 * d - tw / 2f))
    }

    private val frame = object : Runnable {
        override fun run() {
            val g = glide ?: return
            val s = (SystemClock.uptimeMillis() - began + 8) / 1000f
            if (g.done(s)) { x = g.to; stop(); land(); return }
            x = g.at(s); place(); raf++; postOnAnimation(this)
        }
    }
    private fun stop() { removeCallbacks(frame); glide = null; raf = 0 }

    /** Sends the panes to rest with [side] showing, starting at [speed] px a second. */
    fun settle(side: Int, speed: Float = 0f) {
        if (mode != Mode.ONE) { now = side; tell(); return }
        stop(); going = side; val to = if (side == 1) 0f else width.toFloat()
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || width == 0) { x = to; land(); return }
        fy = if (drag == null && speed == 0f) height / 2f else fy
        glide = Glide(x, to, speed); began = SystemClock.uptimeMillis(); raf = 1; postOnAnimation(frame)
    }

    private fun land() {
        val moved = going != now; now = going; hush(false); place(); inert(); tell()
        if (moved) { performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK); calls.turned() }
    }

    private fun inert() = panes.forEachIndexed { i, p -> p.importantForAccessibility = if (mode != Mode.ONE || i == now) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    /** Concentrato: at speed, only names and pictures are left. */
    private var hushed = false
    private fun hush(on: Boolean) {
        if (hushed == on) return; hushed = on
        android.animation.ValueAnimator.ofFloat(Cell.quiet, if (on) 0f else 1f).setDuration(160).apply { addUpdateListener { Cell.quiet = it.animatedValue as Float; heads.forEach { h -> h.meta.alpha = Cell.quiet }; panes.forEach { p -> if (p.way() == Cell.Way.ROW) p.cells().forEach(View::invalidate) } } }.start()
    }

    private fun paneAt(px: Float, py: Float): Pane? = panes.firstOrNull { it.visibility == VISIBLE && px >= it.x && px < it.x + it.width && py >= it.y && py < it.y + it.height }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mode != Mode.ONE) paneAt(e.x, e.y)?.let { if (it.side != now) { now = it.side; tell() } }
                pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }
                drag = null
                if (mode != Mode.ONE || e.y < headH + bars[1] && short || onControls(e.x, e.y)) return false
                val caught = glide != null
                stop()
                drag = Drag(x).apply { x0 = e.x; y0 = e.y; on = caught }; fy = e.y
                return caught
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (drag?.on != true) drag = null
            MotionEvent.ACTION_MOVE -> { pace?.addMovement(e); return begins(e) }
            // A swipe so quick, or a phone so busy, that the lift is the first sign of it
            MotionEvent.ACTION_UP -> { if (begins(e)) { onTouchEvent(e); return true }; drag = null }
            MotionEvent.ACTION_CANCEL -> drag = null
        }
        return false
    }

    private fun onControls(px: Float, py: Float) = listOf(dock, low, swatch).any { it.visibility == VISIBLE && it.height > 0 && px >= it.left && px < it.right && py >= it.top && py < it.bottom }

    /** A sideways move is the panes'; anything else belongs to the list. */
    private fun begins(e: MotionEvent): Boolean {
        val g = drag ?: return false
        if (g.on) return true
        val dx = e.x - g.x0; val dy = e.y - g.y0
        if (hypot(dx, dy) < slop) return false
        if (abs(dx) < abs(dy) * 1.05f) { drag = null; return false }
        // It starts from where the finger is now, less only the slop, so a quick swipe loses nothing
        g.on = true; g.x0 += if (dx > 0) slop else -slop
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        pace?.addMovement(e)
        val g = drag ?: return e.actionMasked == MotionEvent.ACTION_DOWN
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (begins(e)) {
                follow(g, e); pace?.computeCurrentVelocity(1000); hush(abs(pace?.xVelocity ?: 0f) > 1100 * d)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Where the finger left counts, even if no move told of it
                if (e.actionMasked == MotionEvent.ACTION_UP && begins(e)) follow(g, e)
                pace?.computeCurrentVelocity(1000, 12000f); val v = if (e.actionMasked == MotionEvent.ACTION_UP && g.on) pace?.xVelocity ?: 0f else 0f
                drag = null; settle(if (Glide.onward(x, width.toFloat(), v, 360 * d)) 0 else 1, v)
            }
        }
        return true
    }

    private fun follow(g: Drag, e: MotionEvent) {
        fy = e.y; val w = width.toFloat(); val raw = g.from + e.x - g.x0
        x = if (raw < 0) Glide.give(raw, w) else if (raw > w) w + Glide.give(raw - w, w) else raw
        place()
    }

    // ---- Carrying -------------------------------------------------------------------------------------

    private inner class Carry(val what: List<Item>, val from: Pane, val cell: Cell) : View(act) {
        val pic: android.graphics.Bitmap? = Reader.ready(what[0], 192) ?: Reader.ready(what[0], 256) ?: Reader.ready(what[0], 128)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); var far = 0f; var over: Cell? = null; var pane: Pane? = null; var edge = 0L; var last: MotionEvent? = null
        override fun onMeasure(a: Int, b: Int) = setMeasuredDimension(act.px(96), act.px(96))
        override fun onDraw(c: Canvas) {
            val s = 72 * d
            for (k in minOf(what.size, 3) - 1 downTo 0) {
                c.save(); c.translate(12 * d + k * 4 * d, 14 * d - k * 4 * d); c.rotate(k * 3f, s / 2, s / 2); val r = RectF(0f, 0f, s, s)
                p.reset(); p.isAntiAlias = true; p.setShadowLayer(9 * d, 0f, 5 * d, 0x73000000); p.color = Kit.RAISED; c.drawRoundRect(r, 9 * d, 9 * d, p); p.clearShadowLayer()
                c.clipPath(Path().apply { addRoundRect(r, 9 * d, 9 * d, Path.Direction.CW) })
                if (k == 0 && pic != null) { val m = minOf(pic.width, pic.height); c.drawBitmap(pic, android.graphics.Rect((pic.width - m) / 2, (pic.height - m) / 2, (pic.width + m) / 2, (pic.height + m) / 2), r, p) }
                else if (what[k].dir) { p.shader = LinearGradient(0f, 0f, 0f, s / 2, Materials.HOLE, Materials.HOLE_NEAR, Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null; val fh = (s * .62f).toInt(); c.drawBitmap(Materials.front(if (front.glass) Front.AVORIO else front, s.toInt(), fh, d, 0), 0f, s - fh, null) }
                else Art.draw(c, r, what[k].kind, what[k].name.hashCode(), p)
                c.restore()
            }
            if (what.size > 1) { p.reset(); p.isAntiAlias = true; p.color = Kit.Fixed.CHAMPAGNE; val t = what.size.toString(); p.typeface = Kit.sans(act, 600); p.textSize = act.sp(14f); val tw = maxOf(24 * d, p.measureText(t) + 14 * d); c.drawRoundRect(width - tw, 0f, width.toFloat(), 24 * d, 12 * d, 12 * d, p); p.color = Kit.Fixed.VISCONTI_GROUND; p.textAlign = Paint.Align.CENTER; c.drawText(t, width - tw / 2, 12 * d - (p.ascent() + p.descent()) / 2, p) }
        }
    }
    var front = Front.AVORIO; set(v) { field = v; swatch.front = v }
    val carrying get() = carried != null

    /** Picks up [what] from [from]. The rest of this touch belongs to the pile. */
    fun lift(what: List<Item>, from: Pane, cell: Cell) {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); stop()
        carried = Carry(what, from, cell).also { addView(it) }
        from.cells().forEach { c -> c.lifted = what.any { it.path == c.item?.path } }
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val c = carried ?: return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> carry(c, e)
            MotionEvent.ACTION_UP -> { carry(c, e); letGo(c, true); lapse(e) }
            MotionEvent.ACTION_CANCEL -> { letGo(c, false); lapse(e) }
        }
        return true
    }
    /** The list that was first touched is told the touch has ended, so nothing stays pressed. */
    private fun lapse(e: MotionEvent) { val x = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(x); x.recycle(); drag = null }

    private var sx = 0f; private var sy = 0f; private var set = false
    private fun carry(c: Carry, e: MotionEvent) {
        if (!set) { sx = e.x; sy = e.y; set = true }
        c.far = maxOf(c.far, hypot(e.x - sx, e.y - sy))
        c.last?.recycle(); c.last = MotionEvent.obtain(e)
        if (c.far > slop && c.scaleX < 1.01f) c.animate().scaleX(1.06f).scaleY(1.06f).setDuration(140).start()
        c.translationX = e.x - 48 * d; c.translationY = e.y - 92 * d
        aim(c, e.x, e.y)
        // At the cover's edge the other pane comes in to take it
        val at = 30 * d; val want = if (mode != Mode.ONE) -1 else if (e.x < at && now == 1) 0 else if (e.x > width - at && now == 0) 1 else -1
        if (want < 0) c.edge = 0L else if (c.edge == 0L) c.edge = SystemClock.uptimeMillis() else if (SystemClock.uptimeMillis() - c.edge > 320 && glide == null) { settle(want); c.edge = SystemClock.uptimeMillis() + 500 }
        removeCallbacks(nudge); post(nudge)
    }

    /** Near the top or foot of a pane the list moves under the pile; a finger held still at an edge still counts. */
    private val nudge = object : Runnable {
        override fun run() {
            val c = carried ?: return; val e = c.last ?: return; val p = paneAt(e.x, e.y)
            if (p != null) {
                val y = e.y - p.y; val top = p.grid.paddingTop + 44 * d; val low = p.height - p.grid.paddingBottom - 44 * d
                val by = if (y < top) -(top - y) / 7f else if (y > low) (y - low) / 7f else 0f
                if (by != 0f && p.grid.canScrollVertically(by.toInt().coerceIn(-1, 1))) { p.grid.scrollListBy(by.toInt()); aim(c, e.x, e.y) }
            }
            if (c.edge > 0L) { val x = MotionEvent.obtain(e); carry(c, x); x.recycle() } else postDelayed(this, 16)
        }
    }

    private fun aim(c: Carry, ex: Float, ey: Float) {
        val p = paneAt(ex, ey).takeIf { !onControls(ex, ey) }
        val cell = p?.cellAt(ex - p.x, ey - p.y)?.takeIf { it.item?.dir == true && c.what.none { w -> w.path == it.item?.path } }
        if (cell !== c.over) { c.over?.offered = false; cell?.offered = true; c.over = cell; if (cell != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        val whole = p?.takeIf { cell == null && it.path != c.what[0].path.substringBeforeLast('/') && !it.shut }
        if (whole !== c.pane) { c.pane = whole; panes.forEach { it.foreground = if (it === whole) Take(d) else null }; if (whole != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    }

    private fun letGo(c: Carry, dropped: Boolean) {
        carried = null; set = false; removeCallbacks(nudge); c.last?.recycle(); c.last = null
        val into = if (!dropped || c.far <= slop) null else c.over?.item?.path ?: c.pane?.path
        c.over?.offered = false; panes.forEach { it.foreground = null; it.cells().forEach { x -> x.lifted = false } }
        val end = c.over?.let { o -> val p = o.parent as View; val q = p.parent as View; floatArrayOf(q.x + o.x + o.width / 2f - 48 * d, q.y + o.y + o.height * .55f - 48 * d) }
        c.animate().alpha(0f).scaleX(.5f).scaleY(.5f).setDuration(if (into != null) 170 else 120).setInterpolator(Kit.ease).apply { if (into != null && end != null) { translationX(end[0]); translationY(end[1]) } }.withEndAction { removeView(c) }.start()
        when { into != null -> { performHapticFeedback(HapticFeedbackConstants.CONFIRM); calls.drop(c.what, into) }; dropped && c.far <= slop -> calls.choose(c.from, c.what[0]) }
    }

    /** The pane about to take what is held over it: a champagne edge, just inside. */
    private class Take(val d: Float) : android.graphics.drawable.Drawable() {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = Kit.CHAMPAGNE }
        override fun draw(c: Canvas) { val i = 5 * d; c.drawRoundRect(bounds.left + i, bounds.top + i, bounds.right - i, bounds.bottom - i, 22 * d, 22 * d, p) }
        override fun setAlpha(a: Int) {}; override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    // ---- What stays still --------------------------------------------------------------------------------

    /** Everything that names a folder says the right one. */
    fun tell() {
        heads.forEachIndexed { i, h -> h.tell(panes[i]) }
        dock.back.isEnabled = here.path != Reader.HOME.path; dock.pair.tell(); val o = there; tag.text = Reader.title(o.path)
        tag.background = rounded(Kit.RAISED, 14 * d, Materials.BRASS, act.px(1)); tag.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED); tag.layout(0, 0, tag.measuredWidth, tag.measuredHeight)
    }

    /** A folder's name in Italiana, and under it how much it holds and in what order. */
    inner class Head(c: Context, private val side: Int) : LinearLayout(c) {
        val title: TextView = c.text("", 36f, Kit.INK, displayFace = true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }
        val meta: TextView = c.text("", 14f, Kit.MUTED).apply { isSingleLine = true; setPadding(0, c.px(2), 0, 0) }
        private val gap = View(c)
        private val back = MarkView(c, Mark.BACK, "Back to the folder above") { settleOn(); calls.up(panes[side]) }
        private val view = MarkView(c, Mark.VIEW, "View and sort") { settleOn(); calls.view(panes[side]) }
        private fun settleOn() { now = side; tell() }
        init {
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(c).apply { orientation = VERTICAL; addView(title); addView(meta) }, LayoutParams(0, -2, 1f)); addView(gap, LayoutParams(0, 1))
            addView(back, LayoutParams(c.px(48), c.px(48))); addView(view, LayoutParams(c.px(48), c.px(48)).apply { marginStart = c.px(4) })
        }
        fun arrange(own: Boolean, room: Int, start: Int, end: Int) {
            setPadding(start, 0, if (own) end else 0, if (short) 0 else act.px(8)); val v = if (own) VISIBLE else GONE; val size = if (short) 28f else 36f
            if (gap.layoutParams.width != room || back.visibility != v || title.tag != size) { title.tag = size; back.visibility = v; view.visibility = v; gap.layoutParams = LayoutParams(room, 1); title.textSize = size }
        }
        fun tell(p: Pane) {
            title.text = Reader.title(p.path); back.isEnabled = p.path != Reader.HOME.path
            meta.text = when { !p.loaded -> ""; p.shut -> "Kept closed by Android"; else -> { val f = p.items.count { it.dir }; val n = p.items.size - f; (if (n == 0 && f > 0) Words.count(f, "folder") else if (f == 0) Words.count(n, "file") else "${Words.count(f, "folder")}, ${Words.count(n, "file")}") + ", by ${p.look.by.word}" } }
        }
    }

    /** Within a thumb's reach on the cover: back, the two folders, and how this one is shown. */
    inner class Dock(c: Context) : LinearLayout(c) {
        val back = MarkView(c, Mark.BACK, "Back to the folder above") { calls.up(here) }
        val pair = Pair(c)
        init {
            gravity = Gravity.CENTER_VERTICAL
            addView(back, LayoutParams(c.px(56), c.px(56))); addView(pair, LayoutParams(0, c.px(52), 1f).apply { marginStart = c.px(5); marginEnd = c.px(5) })
            addView(MarkView(c, Mark.VIEW, "View and sort") { calls.view(here) }, LayoutParams(c.px(56), c.px(56)))
        }
    }

    /** The two folders by name, and a thumb that travels between them with the finger. */
    inner class Pair(c: Context) : FrameLayout(c) {
        private val names = List(2) { i -> c.text("", 15.5f, Kit.INK, 500).apply { gravity = Gravity.CENTER; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(c.px(12), 0, c.px(12), 0); isClickable = true; isFocusable = true; setOnClickListener { settle(i) } } }
        private val p = Paint(); private var q = 0f; private var mid = 0f
        init { setWillNotDraw(false); addView(LinearLayout(c).apply { names.forEach { addView(it, LinearLayout.LayoutParams(0, -1, 1f)) } }, LayoutParams(-1, -1)) }
        fun at(k: Float, m: Float) { q = k; mid = m; invalidate() }
        fun tell() = names.forEachIndexed { i, n -> n.text = Reader.title(panes[i].path); n.isSelected = i == now; n.contentDescription = "${n.text}, ${if (i == 0) "left" else "right"} pane${if (i == now) ", showing" else ""}" }
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); Materials.well(cv, RectF(0f, 0f, w, h), h / 2, d, p)
            val g = 4 * d; val half = w / 2 - g; val stretch = half * .16f * mid; val l = g + (1 - q) * half
            Materials.raised(cv, RectF((l - stretch / 2).coerceAtLeast(g), g, (l + half + stretch / 2).coerceAtMost(w - g), h - g), h / 2 - g, d, p, brass = true)
        }
    }

    /** The finish in use, as a small drawer: the way to settings. */
    inner class Swatch(c: Context) : FrameLayout(c) {
        var front = Front.AVORIO; set(v) { field = v; face.invalidate() }
        private val face = object : View(c) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(cv: Canvas) { sample(cv, RectF(1.5f * d, 2.5f * d, width - 1.5f * d, height - 2.5f * d), front, d, p); p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = Materials.BRASS; cv.drawRoundRect(1.5f * d, 2.5f * d, width - 1.5f * d, height - 2.5f * d, 10 * d, 10 * d, p) }
        }
        init { addView(face, LayoutParams(-1, -1)); isClickable = true; isFocusable = true; contentDescription = "Settings and finish"; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); calls.settings() } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    }

    /** The join between the panes, drawn as the crease it stands for. */
    private class Seam(c: Context) : View(c) {
        var across = false; set(v) { if (field != v) { field = v; invalidate() } }
        var depth = .5f; set(v) { if (field != v) { field = v; invalidate() } }
        private val p = Paint(); private val d = resources.displayMetrics.density
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val tones = intArrayOf(0, 0x1F000000, 0x66000000, 0, 0x1CFFFFFF, 0x1A000000, 0); val at = floatArrayOf(0f, .32f, .49f, .5f, .51f, .6f, 1f)
            p.alpha = (255 * depth).toInt(); p.shader = if (across) LinearGradient(0f, 0f, 0f, h, tones, at, Shader.TileMode.CLAMP) else LinearGradient(0f, 0f, w, 0f, tones, at, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p)
            val b = Materials.BRASS; val ends = intArrayOf(b and 0xFFFFFF, b, b, b and 0xFFFFFF); val e = floatArrayOf(0f, .18f, .82f, 1f); p.alpha = 255
            if (across) { p.shader = LinearGradient(0f, 0f, w, 0f, ends, e, Shader.TileMode.CLAMP); c.drawRect(0f, h / 2 - d / 2, w, h / 2 + d / 2, p) } else { p.shader = LinearGradient(0f, 0f, 0f, h, ends, e, Shader.TileMode.CLAMP); c.drawRect(w / 2 - d / 2, 0f, w / 2 + d / 2, h, p) }
        }
    }

    /** The ground, fading out: files pass beneath the title and the dock without a line drawn anywhere. */
    private class Veil(c: Context, val top: Boolean) : View(c) {
        private val p = Paint()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val g = Kit.GROUND; val o = g and 0xFFFFFF; val h = height.toFloat()
            p.shader = if (top) LinearGradient(0f, 0f, 0f, h, intArrayOf(g, g, o), floatArrayOf(0f, .88f, 1f), Shader.TileMode.CLAMP) else LinearGradient(0f, 0f, 0f, h, intArrayOf(o, g, g), floatArrayOf(0f, .36f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), h, p)
        }
    }

    companion object {
        /** A small drawer in a finish, with three cards standing in it: the swatch, and the picker's tiles. */
        fun sample(c: Canvas, r: RectF, f: Front, d: Float, p: Paint) {
            c.save(); c.clipPath(Path().apply { addRoundRect(r, 10 * d, 10 * d, Path.Direction.CW) }); c.translate(r.left, r.top); val w = r.width(); val h = r.height()
            p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(0f, 0f, 0f, h * .5f, Materials.HOLE, Materials.HOLE_NEAR, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p); p.shader = null
            val tones = intArrayOf(0xFFA9CBD6.toInt(), 0xFF5B3A46.toInt(), 0xFFF2C48D.toInt(), 0xFFBBD0C4.toInt())
            fun cards(soft: Boolean) = tones.forEachIndexed { i, t -> p.color = t; val x = w * (.08f + .21f * i); if (soft) { p.shader = LinearGradient(x - w * .1f, 0f, x + w * .31f, 0f, intArrayOf(t and 0xFFFFFF, t, t and 0xFFFFFF), null, Shader.TileMode.CLAMP) }; c.drawRoundRect(if (soft) x - w * .1f else x, h * floatArrayOf(.17f, .1f, .15f, .08f)[i], if (soft) x + w * .31f else x + w * .21f, h * 1.1f, 2 * d, 2 * d, p); p.shader = null }
            cards(false)
            val fh = Math.round(h * .62f); c.translate(0f, h - fh)
            if (f.glass) { c.save(); c.clipPath(Materials.outline(w, fh.toFloat(), d)); c.translate(0f, fh - h); p.color = Materials.HOLE_NEAR; c.drawRect(0f, 0f, w, h, p); cards(true); c.restore() }
            c.drawBitmap(Materials.front(f, w.toInt(), fh, d, 0), 0f, 0f, null); c.restore()
        }
    }
}
