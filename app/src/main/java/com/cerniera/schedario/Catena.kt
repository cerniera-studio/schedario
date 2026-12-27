package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import com.cerniera.kit.Kit
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10

/**
 * The first page: every folder a line hung from the crease (Catena, Mechack, 27 Dec 2026: "brilliant").
 *
 * How deep it sags is how much it holds, on one measure for the whole phone. How far along it is alight is
 * how recently anything in it changed. Straight is empty. It bends to a finger, gives way to what is carried
 * near it, and rings when let go. Each line is a real button too, for TalkBack and a keyboard.
 */
class Catena(ctx: Context, private val side: Int, private val calls: Calls) : ViewGroup(ctx) {
    interface Calls {
        fun need()
        fun tapped(r: Row, u: Float)
        fun held(r: Row, x: Float, y: Float)
        fun choose(r: Row)
        /** Drawn out far enough to open: the finger still has it. */
        fun drawn(r: Row, u: Float, y: Float)
        fun drawing(y: Float)
        fun released(speed: Float)
    }

    class Row(val item: Item, val bin: Boolean) {
        val s = Strand(); var tx = 0f; var rx = 0f; var ty = 0f; var h = 0f; var wants = 0f; var lift = 0
        /** Where it is now, on the way to where it belongs, with its own speed. */
        var y = 0f; var sag = 0f; var sagV = 0f; var a = 0f; var v = 0f; var b = .5f
        var held = false; var ha = 0f; var hb = .5f; var open = 0f; var want = 0f; var push = 0f; var weight = 0f
        var files: List<Item> = emptyList(); val pics = HashMap<String, Bitmap>(); var haze: Bitmap? = null; var hazeOf = -1
        /** Kept in view at the foot while the rest scroll: the bin, when not everything fits. */
        var pinned = false
        val path get() = item.path
        /** Struck, as a string is: it rings and settles, a light one quicker and longer. */
        fun ring(speed: Float, at: Float = .5f) { v = speed; b = at }
    }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val src = Rect(); private val dst = RectF()
    var rows: List<Row> = emptyList(); private set
    private var items: List<Item> = emptyList(); private var bin: Item? = null
    var front = Front.AVORIO; set(v) { if (field != v) { field = v; invalidate() } }
    var cols = 0; set(v) { if (field != v) { field = v; lay() } }
    var chosen: Set<String> = emptySet(); set(v) { if (field != v) { field = v; tell(); invalidate() } }
    /** While something is being looked for: how many matches each folder holds. The others go dark. */
    var hits: Map<String, Int>? = null; set(v) { if (field != v) { field = v; invalidate() } }
    /** 1: everything as it is. Towards 0 as a pile flies past: only what matters is left (Concentrato). */
    var quiet = 1f
    /** The line that is open, drawn by the panel instead. */
    var away: String? = null
    /** How much of the page shows, as the open folder covers it. */
    var dim = 1f
    private var box = RectF(); private var over = 0f; private var foot = 0f; private var scroll = 0f; private val fling = OverScroller(ctx)
    private var meets = false; private var clip = 0f
    private var name = ctx.ink(ctx.sp(18.5f), Kit.INK); private var small = ctx.ink(ctx.sp(15f), Kit.CHAMPAGNE)
    val shown get() = colsNow()

    init { setWillNotDraw(false); clipChildren = false; isMotionEventSplittingEnabled = false }

    // ---- Hanging them ------------------------------------------------------------------------------------

    fun show(l: List<Item>, b: Item?) { items = l; bin = b; lay() }
    fun recolour() { name = context.ink(context.sp(18.5f), Kit.INK); small = context.ink(context.sp(15f), Kit.CHAMPAGNE); lay() }

    /** The room the lines have, and whether they reach the crease at the panel's inner edge. */
    fun room(r: RectF, toCrease: Boolean) { if (box != r || meets != toCrease) { box = RectF(r); meets = toCrease; lay() } }
    fun most() = if (box.width() / d >= 400) 3 else 2
    private fun colsNow() = (if (cols > 0) cols else if (box.width() / d > 520) 2 else 1).coerceIn(1, most())

    private fun lay() {
        if (box.width() <= 0f) return
        val all = items.map { it to false } + listOfNotNull(bin?.let { it to true }); val n = colsNow(); val cw = box.width() / n; val tight = cw < 190 * d
        val low = maxOf(48 * d, context.sp(18.5f) + context.sp(if (tight) 34f else 16f)); val heavy = items.maxOfOrNull { it.size } ?: 0L
        val w = all.map { (i, _) -> Hang.weight(i.size, heavy) }
        var (at, high) = Hang.place(w, n, box.height(), low, 190 * d, 58 * d); over = maxOf(0f, high - box.height()); foot = 0f
        if (over > 0f && bin != null) {
            // The bin is never out of sight: it keeps a line of its own across the foot, and the rest scroll above it
            foot = low + 4 * d; val rest = Hang.place(w.dropLast(1), n, box.height() - foot, low, 190 * d, 58 * d); over = maxOf(0f, rest.second - box.height() + foot); at = rest.first + Hang.Spot(0, box.height() - foot, foot, minOf(9 * d, w.last() * 58 * d))
        }
        scroll = scroll.coerceIn(0f, over)
        val old = rows.associateBy { it.path }; val m = 22 * d; val mast = if (side == 1) 0 else n - 1; val still = !android.animation.ValueAnimator.areAnimatorsEnabled()
        rows = all.mapIndexed { k, (i, isBin) ->
            val q = at[k]; val was = old[i.path]; val r = if (was != null && was.item == i) was else Row(i, isBin).also { r -> was?.let { o -> r.y = o.y; r.sag = o.sag; r.sagV = o.sagV; r.a = o.a; r.v = o.v; r.b = o.b; r.files = o.files; r.pics.putAll(o.pics) } }
            val left = box.left + q.col * cw; val end = meets && q.col == mast; val far = was == null || abs(r.tx - (left + m)) > 2 && was === r
            r.lift = if (!end) 0 else if (side == 1) 1 else -1
            r.pinned = isBin && foot > 0f; val wide = if (r.pinned) box.width() else cw; if (r.pinned && meets) r.lift = if (side == 1) 1 else -1
            r.s.x0 = left + if (r.lift == 1) 0f else m; r.s.x1 = left + wide - if (r.lift == -1) 0f else m; r.tx = left + m; r.rx = left + wide - m
            r.ty = box.top + q.y; r.h = q.h; r.wants = q.sag; r.weight = w[k]
            if (was == null) r.y = r.ty else if (far) r.y = r.ty
            if (still) { r.y = r.ty; r.sag = r.wants }
            r
        }
        // Whatever is chosen stays in sight when the bar comes up
        rows.lastOrNull { it.path in chosen && !it.pinned }?.let { r -> val under = r.ty + r.h - (box.bottom - foot); if (under > scroll) scroll = under.coerceIn(0f, over) }
        while (childCount > rows.size) removeViewAt(childCount - 1)
        while (childCount < rows.size) addView(Key(context))
        rows.forEachIndexed { k, r -> (getChildAt(k) as Key).row = r }
        tell(); place(); calls.need(); invalidate()
    }

    /** What each line holds, the newest first; their pictures come as they're ready. */
    fun fill(r: Row, files: List<Item>) {
        if (r.files.map { it.path to it.date } == files.map { it.path to it.date }) return
        r.files = files; r.hazeOf = -1; r.pics.keys.retainAll(files.map { it.path }.toSet())
        files.forEach { f -> Reader.picture(context, f, PIC) { b -> if (b != null && f in r.files) { r.pics[f.path] = b; r.hazeOf = -1; invalidate() } } }; invalidate()
    }

    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) = place()
    private fun place() { rows.forEachIndexed { k, r -> val v = getChildAt(k) ?: return; val y = (r.ty - off(r)).toInt(); val w = (r.rx - r.tx + 20 * d).toInt(); v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(r.h.toInt(), MeasureSpec.EXACTLY)); v.layout((r.tx - 10 * d).toInt(), y, (r.tx - 10 * d).toInt() + w, y + r.h.toInt()) } }
    private fun tell() = rows.forEachIndexed { k, r -> getChildAt(k)?.contentDescription = r.item.name + (if (r.bin) "" else ", folder") + (if (r.item.size > 0) ", ${Words.size(r.item.size)}" else if (r.bin) ", empty" else "") + if (r.path in chosen) ", chosen" else "" }

    private inner class Key(c: Context) : View(c) {
        lateinit var row: Row
        init { isClickable = true; isFocusable = true; isLongClickable = true; setOnClickListener { calls.tapped(row, .5f) }; setOnLongClickListener { calls.choose(row); true } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun onDraw(c: Canvas) { if (isFocused) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawRoundRect(d, d, width - d, height - d, 12 * d, 12 * d, p) } }
    }

    // ---- How they move ---------------------------------------------------------------------------------------

    /** One small step of time. True while anything is still moving. */
    fun step(dt: Float): Boolean {
        var live = false
        if (fling.computeScrollOffset()) { scroll = fling.currY.toFloat().coerceIn(0f, over); place(); live = true }
        for (r in rows) {
            r.sagV += ((r.wants - r.sag) * 170f - r.sagV * 17f) * dt; r.sag += r.sagV * dt
            if (abs(r.wants - r.sag) < .1f * d && abs(r.sagV) < d) { r.sag = r.wants; r.sagV = 0f } else live = true
            if (abs(r.ty - r.y) > .2f) { r.y += (r.ty - r.y) * minOf(1f, dt * 13f); live = true } else r.y = r.ty
            if (r.held) { r.a += (r.ha - r.a) * minOf(1f, dt * 30f); r.b += (r.hb - r.b) * minOf(1f, dt * 26f); r.v = 0f; if (abs(r.ha - r.a) > .1f) live = true }
            else if (r.a != 0f || r.v != 0f) { val w = 46f - 24f * r.weight; r.v += (-w * w * r.a - r.v * (5.5f + 1.5f * r.weight)) * dt; r.a += r.v * dt; if (abs(r.a) < .15f * d && abs(r.v) < 4 * d) { r.a = 0f; r.v = 0f } else live = true }
            if (abs(r.want - r.open) > .01f) { r.open += (r.want - r.open) * minOf(1f, dt * 16f); live = true } else r.open = r.want
            // The ones below give way, the nearest most
            var push = 0f; for (q in rows) if (q !== r && q.tx == r.tx && q.ty < r.ty && (q.a > 0f || q.open > 0f)) push += (maxOf(0f, q.a) * .35f + q.open * 20 * d) / (1 + (r.ty - q.ty) / (160 * d))
            if (abs(r.push - push) > .2f) { r.push += (push - r.push) * minOf(1f, dt * 20f); live = true } else r.push = push
        }
        return live
    }

    private fun off(r: Row) = if (r.pinned) 0f else scroll
    /** Too narrow for a name and a size side by side: the size goes above. */
    private fun narrow(r: Row) = r.rx - r.tx < 146 * d
    fun hang(r: Row, s: Strand = r.s): Strand {
        val y = r.y - off(r) + context.sp(18.5f) + 15 * d + (if (narrow(r)) context.sp(16f) else 0f) + if (r.pinned) 0f else r.push; val k = 6 * d
        s.x0 = r.s.x0; s.x1 = r.s.x1; s.y0 = y + if (r.lift == -1) k else if (r.lift == 0) k / 2 else 0f; s.y1 = y + if (r.lift == 1) k else if (r.lift == 0) k / 2 else 0f
        s.sag = maxOf(0f, r.sag + r.open * 22 * d); s.aside = r.a; s.at = r.b; return s
    }

    // ---- Drawing ------------------------------------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        if (dim <= .01f) return
        // More lines than fit fade out above the foot, so no name ever runs under its buttons
        val more = over - scroll > d; val end = if (over > 0f) box.bottom - foot + 4 * d else height.toFloat()
        c.save(); c.clipRect(0f, box.top - 3 * d, width.toFloat(), end)
        for (r in rows) {
            if (r.path == away) continue; if (r.pinned) { c.restore(); if (more) fade(c, end); c.save() }
            val s = hang(r); if (s.y0 - 40 * d > height || s.y0 + s.sag + 20 * d < box.top) continue
            val faint = dim * if (r.item.hidden) .5f else 1f; val layer = if (faint < 1f) c.saveLayerAlpha(0f, s.y0 - 50 * d, width.toFloat(), s.y0 + s.sag + 90 * d, (faint * 255).toInt()) else 0
            val picked = r.path in chosen; val n = hits?.get(r.path)
            if (!r.bin) Skin.sling(c, s, front, d, if (front == Front.VETRO) hazed(r) else null, if (r.files.isEmpty()) null else { k, b -> files(k, r, b) })
            Skin.thread(c, s, d, if (r.bin && r.item.size > 0) Kit.ROSSO else Kit.CHAMPAGNE, if (picked) 3f else 1.5f, r.item.hidden)
            if (!r.bin) Skin.lamp(c, s, d, if (hits != null) (if (n != null) 1f else 0f) else if (r.item.size > 0) recent(r.item.fresh) else 0f)
            p.reset(); p.isAntiAlias = true; p.color = Kit.CHAMPAGNE; if (r.lift != 1) c.drawCircle(s.x0, s.y0, 2.4f * d, p); if (r.lift != -1) c.drawCircle(s.x1, s.y1, 2.4f * d, p)
            words(c, r, s, picked, n); if (layer != 0) c.restoreToCount(layer)
        }
        if (more && foot == 0f) fade(c, end)
        c.restore()
    }

    private fun fade(c: Canvas, end: Float) { p.reset(); p.shader = android.graphics.LinearGradient(0f, end - 34 * d, 0f, end, withAlpha(Kit.GROUND, 0f), Kit.GROUND, android.graphics.Shader.TileMode.CLAMP); c.drawRect(box.left, end - 34 * d, box.right, end, p); p.shader = null }

    private fun words(c: Canvas, r: Row, s: Strand, picked: Boolean, n: Int?) {
        val near = r.open > .15f || picked; val a = if (near) 1f else .22f + .78f * quiet
        val base = minOf(s.y0, s.y1) - 11 * d; val tight = narrow(r)
        val said = if (n != null) (if (n == 1) "1 match" else "$n matches") else if (r.item.size > 0) Words.size(r.item.size) else if (r.bin) "Empty" else if (r.item.newest < 0) "" else if (r.item.count < 0) "Closed" else "Empty"
        small.color = withAlpha(if (r.bin && r.item.size > 0) Kit.ROSSO else Kit.CHAMPAGNE, a); name.color = withAlpha(if (near) Kit.CHAMPAGNE else Kit.INK, a)
        val sw = small.measureText(said); val left = if (picked) { MarkView.draw(c, Mark.TICK, r.tx + 8 * d, base - 6 * d, 19 * d, Kit.CHAMPAGNE, p, android.graphics.Path()); r.tx + 21 * d } else r.tx
        if (tight) c.drawText(said, r.tx, base + context.sp(17.5f) - context.sp(18.5f) * 1.95f, small) else c.drawText(said, r.rx - sw, base, small)
        c.drawText(TextUtils.ellipsize(r.item.name, name, r.rx - left - if (tight) 0f else sw + 12 * d, TextUtils.TruncateAt.END).toString(), left, base, name)
    }

    private fun files(c: Canvas, r: Row, b: RectF) {
        val w = b.width() / r.files.size
        r.files.forEachIndexed { k, f -> dst.set(b.left + k * w, b.top, b.left + (k + 1) * w - 1.2f * d, b.bottom); Thing.draw(c, f, r.pics[f.path], dst, src, p) }
    }

    /** The files again, very small and so already soft: frosted glass without blurring anything while it moves. */
    private fun hazed(r: Row): Bitmap? {
        if (r.files.isEmpty()) return null; val key = r.pics.size + r.files.size * 31
        if (r.hazeOf != key) { val b = Bitmap.createBitmap(42, 9, Bitmap.Config.ARGB_8888); files(Canvas(b), r, RectF(0f, 0f, 42f + 1.2f * d, 9f)); r.haze = b; r.hazeOf = key }
        return r.haze
    }

    private fun recent(ms: Long): Float { if (ms <= 0) return 0f; val h = maxOf(0.0, (System.currentTimeMillis() - ms) / 3_600_000.0); return (1 - log10(1 + h) / 2.35).toFloat().coerceIn(0f, 1f) }

    // ---- Touch -----------------------------------------------------------------------------------------------------

    private var touched: Row? = null; private var x0 = 0f; private var y0 = 0f; private var s0 = 0f; private var on = 0; private var pace: VelocityTracker? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val hold = Runnable { touched?.let { r -> if (on == 0 && !r.bin) { r.held = false; on = DONE; calls.held(r, x0, y0) } } }

    fun rowAt(x: Float, y: Float) = rows.sortedBy { !it.pinned }.firstOrNull { val t = it.ty - off(it); y >= t && y < t + it.h && x >= it.tx - 22 * d && x < it.rx + 22 * d && y >= box.top }
    private fun u(r: Row, x: Float) = ((x - r.s.x0) / (r.s.x1 - r.s.x0)).coerceIn(.05f, .95f)
    fun letGo() { removeCallbacks(hold); rows.forEach { it.held = false }; touched = null; calls.need() }

    override fun onInterceptTouchEvent(e: MotionEvent) = true

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val rolling = !fling.isFinished; fling.forceFinished(true); pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }
                x0 = e.x; y0 = e.y; s0 = scroll; on = if (rolling) SCROLL else 0; val r = rowAt(e.x, e.y); touched = r
                if (r != null && on == 0) { r.held = true; r.ha = 7 * d; r.hb = u(r, e.x); postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
                calls.need(); return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> { letGo(); on = DONE }
            MotionEvent.ACTION_MOVE -> {
                pace?.addMovement(e); val r = touched; val dx = e.x - x0; val dy = e.y - y0
                if (on == 0 && hypot(dx, dy) > slop) {
                    removeCallbacks(hold); val upright = abs(dy) >= abs(dx)
                    on = if (upright && dy > 0 && scroll <= 0f && r != null && chosen.isEmpty()) PULL else if (upright && over > 0f) SCROLL else STRUM
                    if (on == SCROLL) { r?.held = false; y0 = e.y }; parent?.requestDisallowInterceptTouchEvent(on != STRUM)
                }
                when (on) {
                    SCROLL -> { scroll = (s0 - (e.y - y0)).coerceIn(0f, over); place(); invalidate() }
                    PULL -> r?.let { val far = e.y - y0; it.ha = minOf(110 * d, far * .85f); it.hb = u(it, e.x); if (far > 68 * d) { on = DRAWN; it.held = false; it.a = maxOf(it.a, 48 * d); calls.drawn(it, u(it, e.x), e.y) } }
                    DRAWN -> calls.drawing(e.y)
                    // A finger run across the lines plays them, one after another
                    STRUM -> { val q = rowAt(e.x, e.y); if (q != null && q !== r) { r?.held = false; touched = q; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }; touched?.let { it.held = true; it.ha = (e.y - hang(it, Strand()).y0).coerceIn(-12 * d, 20 * d); it.hb = u(it, e.x) } }
                }
                calls.need()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val r = touched; val was = on; letGo(); pace?.addMovement(e); pace?.computeCurrentVelocity(1000, 14000f); val v = pace?.yVelocity ?: 0f
                if (was == DRAWN) calls.released(if (e.actionMasked == MotionEvent.ACTION_UP) v else 0f)
                else if (was == SCROLL && over > 0f && abs(v) > 200 * d) { fling.fling(0, scroll.toInt(), 0, -v.toInt(), 0, 0, 0, over.toInt()); calls.need() }
                else if (was == 0 && r != null && e.actionMasked == MotionEvent.ACTION_UP && hypot(e.x - x0, e.y - y0) <= slop) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); calls.tapped(r, u(r, e.x)) }
                on = 0
            }
        }
        return true
    }

    /** Something is carried over the page: the lines near it open a little, the one under it most. Null when none can take it. */
    fun aim(x: Float, y: Float, not: Set<String>): Row? {
        var hit: Row? = null
        for (r in rows.sortedBy { !it.pinned }) {
            if (r.path in not) { r.want = 0f; continue }
            val t = r.ty - off(r); val dx = maxOf(r.tx - 22 * d - x, 0f, x - r.rx - 22 * d); val dy = maxOf(t - y, 0f, y - t - r.h); val far = hypot(dx, dy)
            if (far == 0f && hit == null) { hit = r; r.want = 1f; r.b = u(r, x) } else r.want = .4f * (1 - far / (90 * d)).coerceIn(0f, 1f)
        }
        calls.need(); return hit
    }
    fun unaim() { rows.forEach { it.want = 0f }; calls.need() }
    /** Carried to the top or foot of a long page: it moves on under the pile. */
    fun nudge(by: Float) { if (over > 0f) { scroll = (scroll + by).coerceIn(0f, over); place(); invalidate() } }

    companion object { const val PIC = 192; private const val SCROLL = 1; private const val PULL = 2; private const val DRAWN = 3; private const val STRUM = 4; private const val DONE = 5 }
}

/** A file as itself: its own picture if it has one, else the paper, ledger or waveform it is. */
object Thing {
    fun draw(c: Canvas, i: Item, pic: Bitmap?, at: RectF, src: Rect, p: Paint) {
        if (at.width() <= 0f || at.height() <= 0f) return
        // Off screen, pictures held in graphics memory can't be drawn; a copy can
        val b = pic?.let { if (!c.isHardwareAccelerated && it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        if (b == null) { c.save(); c.clipRect(at); Art.draw(c, at, i.kind, i.name.hashCode(), p); c.restore(); return }
        val k = maxOf(at.width() / b.width, at.height() / b.height); val sw = at.width() / k; val sh = at.height() / k
        // A page is read from its top; a picture from its middle
        val sx = (b.width - sw) / 2; val sy = if (i.kind == Kind.PDF) 0f else (b.height - sh) / 2
        src.set(sx.toInt(), sy.toInt(), Math.ceil((sx + sw).toDouble()).toInt().coerceAtMost(b.width), Math.ceil((sy + sh).toDouble()).toInt().coerceAtMost(b.height))
        p.reset(); p.isFilterBitmap = true; p.isAntiAlias = true; c.drawBitmap(b, src, at, p)
    }
}
