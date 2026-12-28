package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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

/**
 * The drawer of cards (Mechack, 28 Dec 2026). One object in three states: on Home the packs stand pressed
 * together in a drawer as large as the phone, so the gap at its top is the free space; pulled up, they spread and
 * can be read; one opened parts from the rest and its own edge becomes the foot of the panel.
 *
 * Every line is level. It bends only under a finger or something carried. Each pack is a real button too.
 */
class Deck(ctx: Context, private val side: Int, private val calls: Calls) : ViewGroup(ctx) {
    interface Calls {
        fun need()
        fun tapped(r: Row)
        fun held(r: Row, x: Float, y: Float)
        fun choose(r: Row)
        /** The drawer has been pulled up, or pushed shut. */
        fun spread(on: Boolean)
    }
    enum class Cut(val word: String) { FOLDERS("Folders"), TYPES("Types"), CLEAR("Clear out") }
    enum class Sort { FOLDER, FILE, LOT, BIN }

    class Row(val item: Item, val sort: Sort, /** In the size's place: something to be done first. */ val ask: String? = null) {
        val path get() = item.path
        /** On Home, in the drawer. */
        var hy = 0f; var ht = 0f
        /** Spread out: where it belongs, and where it is on the way there. */
        var y = 0f; var t = 0f; var cy = -1f; var ct = 0f; var low = 0f
        /** Parted, to show what's in it: 0 to 1. */
        var part = 0f; var parts = false
        var dip = 0f; var dipV = 0f; var wants = 0f; var at = .5f
        var glow = 0f; var files: List<Item> = emptyList(); var layers: List<Layer> = emptyList(); val pics = HashMap<String, Bitmap>()
        val takes get() = sort == Sort.FOLDER
    }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val src = Rect(); private val dst = RectF()
    var rows: List<Row> = emptyList(); private set
    var bin: Row? = null; private set
    var cut = Cut.FOLDERS; private set
    var front = Front.AVORIO; set(v) { if (field != v) { field = v; invalidate() } }
    var chosen: Set<String> = emptySet(); set(v) { if (field != v) { field = v; tell(); invalidate() } }
    /** While something is looked for in the other panel: how many matches each folder holds. */
    var hits: Map<String, Int>? = null; set(v) { if (field != v) { field = v; invalidate() } }
    /** 0 on Home, 1 spread. A finger moves it directly; a spring finishes it. */
    var h = 0f; private set
    private var hV = 0f; private var goal = 0f; private var held = false
    val isSpread get() = goal > .5f
    val moving get() = h != goal || held
    /** The pack that is open, and how far: set by the panel. */
    var open: String? = null; var op = 0f

    private var l0 = 0f; private var r0 = 0f; private var tx = 0f; private var rx = 0f; private var y0 = 0f; private var b0 = 0f; private var drawerY = 0f; private var foldTop = 0f; private var footY = 0f; var aside = false; private set
    private var over = 0f; private var scroll = 0f; private val fling = OverScroller(ctx); private var plinth = 0f; private var system = 0L
    private var name = ctx.ink(ctx.sp(19f), Kit.INK); private var small = ctx.ink(ctx.sp(15.5f), Kit.CHAMPAGNE, 500); private var on = ctx.ink(ctx.sp(14.5f), Kit.INK, 500)

    init { setWillNotDraw(false); clipChildren = false; isMotionEventSplittingEnabled = false }

    fun recolour() { name = context.ink(context.sp(19f), Kit.INK); small = context.ink(context.sp(15.5f), Kit.CHAMPAGNE, 500); on = context.ink(context.sp(14.5f), Kit.INK, 500); invalidate() }

    // ---- Where every pack is ---------------------------------------------------------------------------------------

    /**
     * [left] to [right] the packs themselves, which run to the crease; [tl] to [tr] their words. [top] to [bottom] the
     * room they spread in; [drawer] where the drawer starts on Home; [fold] and [foot] where an open one ends up.
     */
    fun room(left: Float, right: Float, tl: Float, tr: Float, top: Float, bottom: Float, drawer: Float, fold: Float, foot: Float, beside: Boolean) {
        if (l0 == left && r0 == right && tx == tl && rx == tr && y0 == top && b0 == bottom && drawerY == drawer && foldTop == fold && footY == foot && aside == beside) return
        val same = b0 == bottom && y0 == top && l0 == left; l0 = left; r0 = right; tx = tl; rx = tr; y0 = top; b0 = bottom; drawerY = drawer; foldTop = fold; footY = foot; aside = beside; lay(!same)
    }

    /** What stands in the drawer. A new [cut] deals the same cards out again, from the top. */
    fun show(l: List<Row>, b: Row, c: Cut) {
        val old = (rows + listOfNotNull(bin)).associateBy { it.path }; val dealt = c != cut; cut = c
        fun keep(r: Row): Row { val o = old[r.path] ?: return r; if (o.item == r.item && o.ask == r.ask) return o; r.cy = o.cy; r.ct = o.ct; r.part = o.part; r.parts = o.parts; r.dip = o.dip; r.dipV = o.dipV; r.at = o.at; r.glow = o.glow; r.files = o.files; r.layers = o.layers; r.pics.putAll(o.pics); return r }
        rows = l.map(::keep); bin = keep(b); if (dealt) scroll = 0f; lay(false)
        if (dealt && h > .5f && android.animation.ValueAnimator.areAnimatorsEnabled()) rows.forEachIndexed { i, r -> r.cy = y0 + 34 * d + i * 3 * d; r.ct = 2 * d }
    }

    private fun lay(jump: Boolean) {
        if (b0 <= y0) return
        val low = maxOf(40 * d, context.sp(19f) * 1.32f + 15 * d); val n = rows.size
        val (at, high) = Hang.spread(rows.map { it.item.size }, b0 - y0, minOf(maxOf(low, (b0 - y0) * .72f / maxOf(1, n)), maxOf(low, 54 * d)), 7 * d, 96 * d, 2 * d)
        over = maxOf(0f, high - (b0 - y0)); scroll = scroll.coerceIn(0f, over)
        rows.forEachIndexed { i, r -> r.y = y0 + at[i].y; r.t = at[i].t; r.low = at[i].y - (if (i == 0) 0f else at[i - 1].y + at[i - 1].t + 7 * d); if (r.cy < 0f || jump || !android.animation.ValueAnimator.areAnimatorsEnabled()) { r.cy = r.y; r.ct = r.t } }
        // The drawer: everything on the phone to one scale, but for Android and the apps, which would fill it. They're its plinth
        val hD = maxOf(0f, b0 - drawerY); plinth = minOf(hD, maxOf(context.sp(14.5f) * 1.3f + 12 * d, 36 * d)); val room = hD - plinth; val free = Phone.free(); val mine = Phone.files; val binned = bin?.item?.size ?: 0L
        system = maxOf(0L, Phone.whole() - free - mine - binned); val k = room / maxOf(1L, mine + free + binned); var y = drawerY + room
        bin?.let { it.ht = it.item.size * k; y -= it.ht; it.hy = y; it.y = footY; it.t = 48 * d; it.cy = it.y; it.ct = it.t }
        for (r in rows.asReversed()) { r.ht = r.item.size * k; y -= r.ht; r.hy = y }
        // Whatever is chosen stays in sight when the menu comes up
        rows.lastOrNull { it.path in chosen }?.let { r -> val under = r.y + r.t - b0; if (under > scroll) scroll = under.coerceIn(0f, over) }
        while (childCount > rows.size) removeViewAt(childCount - 1)
        while (childCount < rows.size) addView(Key(context))
        rows.forEachIndexed { i, r -> (getChildAt(i) as Key).row = r }; tell(); place(); calls.need(); invalidate()
    }

    /** What each pack is made of, the newest first; pictures and colours come as they're ready. */
    fun fill(r: Row, files: List<Item>) {
        if (r.files.map { it.path to it.date } == files.map { it.path to it.date }) return
        r.files = files; r.pics.keys.retainAll(files.map { it.path }.toSet()); stack(r)
        files.forEachIndexed { i, f -> if (i < STRIP || r.item.size > 0 && f.size > r.item.size / 40) Reader.picture(context, f, PIC) { b -> if (b != null && f in r.files) { if (i < STRIP) r.pics[f.path] = b; Tone.learn(f, b) { stack(r) }; invalidate() } } }
    }
    private fun stack(r: Row) { val all = maxOf(1L, r.item.size); r.layers = r.files.map { Layer((it.size.toDouble() / all).toFloat().coerceIn(0f, 1f), Tone.of(it)) }; invalidate() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) = place()
    /** The packs are buttons only while they can be read. */
    fun reach() { val want = if (isSpread && op < .5f && !seeking) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; if (importantForAccessibility != want) importantForAccessibility = want }
    private fun place() {
reach()
        var push = 0f
        rows.forEachIndexed { i, r -> val v = getChildAt(i) ?: return; val y = (r.y - r.low - scroll + push).toInt(); val t = maxOf(48 * d, r.low + r.t + 6 * d).toInt(); v.measure(MeasureSpec.makeMeasureSpec((r0 - l0).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(t, MeasureSpec.EXACTLY)); v.layout(l0.toInt(), y, r0.toInt(), y + t); push += (if (r.parts) 1f else 0f) * PART * d }
    }
    private fun tell() = rows.forEachIndexed { i, r -> getChildAt(i)?.contentDescription = r.item.name + (if (r.sort == Sort.FOLDER) ", folder" else "") + ", " + said(r) + (if (r.path in chosen) ", chosen" else "") }
    private fun said(r: Row) = r.ask ?: if (r.item.size > 0) Words.size(r.item.size) else if (r.sort == Sort.LOT || r.item.newest < 0 && r.item.count >= 0) "" else if (r.item.count < 0) "Closed" else "Empty"

    private inner class Key(c: Context) : View(c) {
        lateinit var row: Row
        init { isClickable = true; isFocusable = true; setOnClickListener { calls.tapped(row) }; setOnLongClickListener { if (holds(row)) calls.choose(row); true } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun onDraw(c: Canvas) { if (isFocused) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawRect(d, d, width - d, height - d, p) } }
    }
    private fun holds(r: Row) = r.sort == Sort.FOLDER || r.sort == Sort.FILE

    // ---- How they move -------------------------------------------------------------------------------------------------

    fun spread(on: Boolean, v: Float = 0f, slowly: Boolean = true) { goal = if (on) 1f else 0f; hV = v; held = false; if (!on) rows.forEach { it.parts = false }; if (!slowly || !android.animation.ValueAnimator.areAnimatorsEnabled()) { h = goal; hV = 0f }; place(); calls.need(); invalidate() }
    /** Something has just gone in: light runs along its line. */
    fun glow(path: String) { rows.firstOrNull { it.path == path }?.let { it.glow = 1f; it.dipV = 130 * d; calls.need() } }

    /** One small step of time. True while anything is still moving. */
    fun step(dt: Float): Boolean {
        var live = false
        if (!held && h != goal) { hV += ((goal - h) * 225f - hV * 30f) * dt; h += hV * dt; if (abs(goal - h) < .0015f && abs(hV) < .03f) { h = goal; hV = 0f }; live = true }
        if (fling.computeScrollOffset()) { scroll = fling.currY.toFloat().coerceIn(0f, over); place(); live = true }
        for (r in rows) {
            val f = if (r.parts) 1f else 0f; if (abs(f - r.part) > .003f) { r.part += (f - r.part) * minOf(1f, dt * 16f); live = true } else r.part = f
            if (abs(r.y - r.cy) > .3f) { r.cy += (r.y - r.cy) * minOf(1f, dt * 14f); live = true } else r.cy = r.y
            if (abs(r.t - r.ct) > .3f) { r.ct += (r.t - r.ct) * minOf(1f, dt * 7f); live = true } else r.ct = r.t
            if (r.dip != r.wants || r.dipV != 0f) { r.dipV += ((r.wants - r.dip) * 520f - r.dipV * 17f) * dt; r.dip += r.dipV * dt; if (abs(r.wants - r.dip) < .1f * d && abs(r.dipV) < 2 * d) { r.dip = r.wants; r.dipV = 0f } else live = true }
            if (r.glow > 0f) { r.glow = maxOf(0f, r.glow - dt * 1.5f); live = true }
        }
        return live
    }

    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    /** The top of the open pack's room, and the line that ends it, for the panel to cut its list to. */
    var gapTop = 0f; private set
    var gapEnd = 0f; private set

    // ---- Drawing --------------------------------------------------------------------------------------------------------

    /** [seeking]: only the foot is wanted, under a page of answers. */
    var seeking = false
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val all = height.toFloat(); val hh = h.coerceIn(0f, 1.04f); val o = op.coerceIn(0f, 1.03f); val e = 1 - o.coerceAtMost(1f); val gold = Kit.CHAMPAGNE
        if (seeking) { if (!aside) foot(c, footY, bin?.layers.orEmpty(), "seek", 1f); return }
        val k = rows.indexOfFirst { it.path == open }; val mine = rows.getOrNull(k) ?: bin?.takeIf { open != null && o > 0f }
        c.save(); if (aside) c.clipRect(l0, 0f, w, all)
        // The drawer itself, and its plinth
        if (hh < 1f && o < 1f && b0 - drawerY > 20 * d) {
            val a = (1 - hh * 1.8f).coerceIn(0f, 1f) * e; val sy = b0 - plinth + hh * 90 * d
            if (a > .02f) {
                p.reset(); p.color = withAlpha(Kit.INK, .17f * a); c.drawRect(l0, drawerY, r0, drawerY + d, p); if (l0 > d) c.drawRect(l0, drawerY, l0 + d, b0, p); if (r0 < w - d) c.drawRect(r0 - d, drawerY, r0, b0, p)
                Pack.body(c, l0, r0, sy, plinth, "system", front, emptyList(), d, a * .4f); val base = sy + plinth / 2 - (on.ascent() + on.descent()) / 2; on.color = withAlpha(if (front == Front.AVORIO || front == Front.VETRO) (if (Kit.dark) Kit.INK else front.ink) else if (Kit.dark) front.ink else Kit.INK, a * .92f)
                val s = Words.size(system); c.drawText("Android and apps", maxOf(tx, l0 + 12 * d), base, on); c.drawText(s, minOf(rx, r0 - 12 * d) - on.measureText(s), base, on)
            }
        }
        val rolled = hh > .9f && o <= 0f && over > 0f; if (rolled) { c.save(); c.clipRect(0f, y0 - 2 * d, w, all) }
        var push = 0f; val put = FloatArray(rows.size) { i -> val r = rows[i]; (r.cy - scroll * hh + push).also { push += r.part * PART * d } }
        val from = if (k >= 0) put[k] else footY
        for (i in rows.indices.reversed()) {
            val r = rows[i]; var y = mix(r.hy, put[i], hh); val t = mix(r.ht, r.ct, hh); var a = 1f
            if (mine != null && o > 0f) { if (i == k) continue; if (k < 0 || i < k) { y -= (from - y0 + 60 * d) * o * (if (k < 0) .4f else 1f); a = (1 - o * 1.7f).coerceIn(0f, 1f) } else { y += (all - from) * o; a = (1 - o * 1.3f).coerceIn(0f, 1f) } }
            if (y > all || a <= 0f || hh > .6f && over > 0f && y - r.low > b0 + 14 * d) continue
            pack(c, r, y, t, a, hh)
        }
        // On Home the bin's share is a slice of the drawer; its own tray stands apart from it
        bin?.let { b -> val a = (1 - hh * 3).coerceIn(0f, 1f) * e; if (a > .02f && b.ht > .5f) { Pack.body(c, l0, r0, b.hy, b.ht, b.path, front, b.layers, d, a); Pack.edge(c, l0, r0, b.hy, d, Pack.red, a) } }
        if (rolled) { fades(c); c.restore() }
        if (mine != null && o > 0f) {
            val y = if (k >= 0) mix(mine.hy, put[k], hh) else footY; gapTop = mix(y, foldTop - 6 * d, o); gapEnd = if (aside) mix(y, all + 10 * d, o) else mix(y, footY, o)
            val a = if (aside) l0 else mix(l0, 0f, o); val z = if (aside) r0 else mix(r0, w, o)
            if (aside) { Pack.body(c, a, z, gapEnd, mine.ct, mine.path, front, mine.layers, d); Pack.edge(c, a, z, gapEnd, d, gold) } else foot(c, gapEnd, mine.layers, mine.path, o, a, z, mix(if (k >= 0) mine.ct else 0f, all - footY + 12 * d, o))
            if (e > .02f && k >= 0) { Pack.edge(c, l0, r0, gapTop, d, gold, e); label(c, mine, y, hh * (1 - o * 2.4f).coerceIn(0f, 1f)) }
        }
        if (over > 0f && hh > .98f && o <= 0f) handle(c)
        c.restore()
    }

    private fun pack(c: Canvas, r: Row, y: Float, t: Float, a: Float, hh: Float) {
        val part = r.part * PART * d; val gold = if (r.item.hidden) withAlpha(Kit.CHAMPAGNE, .5f) else Kit.CHAMPAGNE; val faint = if (hits != null && hits!![r.path] == null) .35f else 1f
        if (part > 1f) {
            c.save(); c.clipRect(l0, y, r0, y + part); p.reset(); p.color = withAlpha(if (Kit.dark) 0xFF070A09.toInt() else 0xFFCFC6B3.toInt(), a); c.drawRect(l0, y, r0, y + part, p); val s = r.files.take(STRIP); val high = 80 * d * Math.sin(r.part * Math.PI / 2).toFloat(); val wide = minOf(80 * d, (r0 - l0) / maxOf(4, s.size))
            s.forEachIndexed { i, f -> dst.set(l0 + i * wide, y + part - high + (part - high) * .1f, l0 + (i + 1) * wide - 1.5f * d, y + part); c.save(); Thing.draw(c, f, r.pics[f.path], dst, src, p); c.restore() }
            p.reset(); p.shader = LinearGradient(0f, y, 0f, y + part * .4f + 1, withAlpha(0xFF000000.toInt(), .55f * (1 - r.part) + .18f), 0, Shader.TileMode.CLAMP); c.drawRect(l0, y, r0, y + part, p); p.shader = null; c.restore()
        }
        Pack.body(c, l0, r0, y + part, t, r.path, front, r.layers, d, a * faint, r.dip, r.at)
        Pack.edge(c, l0, r0, y, d, gold, a * faint * (if (hh < .5f) .35f else 1f), if (part > 1f) 0f else r.dip, r.at); if (part > 1f) Pack.edge(c, l0, r0, y + part, d, gold, a * r.part, r.dip, r.at)
        if (hh > .05f) label(c, r, y, a * (hh * 2 - 1).coerceIn(0f, 1f))
        // Pressed together, only a pack thick enough to carry its name says it
        val near = a * (1 - hh * 3).coerceIn(0f, 1f); val line = context.sp(14.5f) * 1.25f
        if (near > .02f && t > line) { on.color = withAlpha(front.ink, near); val base = y + minOf(t / 2, line / 2 + 6 * d) - (on.ascent() + on.descent()) / 2; val s = Words.size(r.item.size); val sw = on.measureText(s); val x = maxOf(tx, l0 + 12 * d); val z = minOf(rx, r0 - 12 * d); c.drawText(TextUtils.ellipsize(r.item.name, on, z - x - sw - 14 * d, TextUtils.TruncateAt.END).toString(), x, base, on); c.drawText(s, z - sw, base, on) }
        if (r.glow > 0f && hh > .5f) Pack.run(c, l0, r0, y, if (side == 1) 1 - r.glow else r.glow, d)
    }

    private fun label(c: Canvas, r: Row, y: Float, alpha: Float) {
        if (alpha <= .01f) return; val n = hits?.get(r.path); val a = alpha * (if (hits != null && n == null) .35f else 1f) * (if (r.item.hidden) .55f else 1f); val picked = r.path in chosen; val base = y - 11 * d; var x = tx
        if (picked) { p.reset(); p.color = withAlpha(Kit.CHAMPAGNE, .16f * a); c.drawRect(l0, y - r.low + 4 * d, r0, y, p); p.color = withAlpha(Kit.CHAMPAGNE, a); c.drawRect(x, base - 15 * d, x + 17 * d, base + 2 * d, p); MarkView.draw(c, Mark.TICK, x + 8.5f * d, base - 6.5f * d, 15 * d, Kit.GROUND, p, android.graphics.Path()); x += 26 * d }
        val s = if (n != null) (if (n == 1) "1 match" else "$n matches") else said(r); val sw = small.measureText(s); small.color = withAlpha(Kit.CHAMPAGNE, a); name.color = withAlpha(Kit.INK, a)
        c.drawText(TextUtils.ellipsize(r.item.name, name, rx - x - sw - 16 * d, TextUtils.TruncateAt.END).toString(), x, base, name); c.drawText(s, rx - sw, base, small)
        if (r.item.size > 0 && r.sort != Sort.LOT || r.path.startsWith(Sets.TYPES)) Pack.lights(c, minOf(rx, r0), y, Pack.lamps(r.item.fresh), d, a)
    }

    /** The open pack's edge, across the foot of the panel; plain under the buttons, so they're easily read. */
    private fun foot(c: Canvas, y: Float, l: List<Layer>, id: String, a: Float, x0: Float = 0f, x1: Float = width.toFloat(), t: Float = height - y + 12 * d) {
        Pack.body(c, x0, x1, y, t, id, front, l, d); val m = com.cerniera.kit.blend(front.top, front.low, .45f)
        p.reset(); p.shader = LinearGradient(0f, y + 9 * d, 0f, y + 24 * d, withAlpha(m, 0f), withAlpha(m, .94f * a.coerceIn(0f, 1f)), Shader.TileMode.CLAMP); c.drawRect(x0, y + 9 * d, x1, maxOf(y + 9 * d, y + t), p); p.shader = null; Pack.edge(c, x0, x1, y, d, Kit.CHAMPAGNE)
    }

    private fun fades(c: Canvas) {
        val g = Kit.GROUND; p.reset(); if (scroll > d) { p.shader = LinearGradient(0f, y0 - 2 * d, 0f, y0 + 18 * d, g, withAlpha(g, 0f), Shader.TileMode.CLAMP); c.drawRect(0f, y0 - 2 * d, width.toFloat(), y0 + 18 * d, p) }
        if (over - scroll > d) { p.shader = LinearGradient(0f, b0 - 26 * d, 0f, b0 + 2 * d, withAlpha(g, 0f), g, Shader.TileMode.CLAMP); c.drawRect(0f, b0 - 26 * d, width.toFloat(), b0 + 2 * d, p) }
        p.shader = null; p.color = g; c.drawRect(0f, b0 + 2 * d, width.toFloat(), height.toFloat(), p)
    }

    /** Too many folders to see at once: a handle at the edge runs through them, and each parts as it's passed. */
    private fun handleY() = y0 + (b0 - y0 - RAIL * d) * (if (over > 0) scroll / over else 0f)
    private fun handle(c: Canvas) { val y = handleY() + RAIL * d / 2; p.reset(); p.color = withAlpha(Kit.CHAMPAGNE, if (doing == RUN) 1f else .75f); val x = width - (if (r0 < width - 10 * d) 5 else 7) * d; for (i in -2..2) c.drawRect(x - (if (doing == RUN) 16 else 11) * d, y + i * 7 * d, x, y + i * 7 * d + 1.5f * d, p) }

    // ---- Touch -------------------------------------------------------------------------------------------------------------

    private var touched: Row? = null; private var px = 0f; private var py = 0f; private var s0 = 0f; private var doing = 0; private var pace: VelocityTracker? = null; private var h0 = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val hold = Hold(this) { touched?.let { r -> if (doing == 0 && holds(r)) { r.wants = 0f; doing = DONE; calls.held(r, px, py) } } }
    private val shut = Runnable { rows.forEach { it.parts = false }; place(); calls.need() }

    fun rowAt(y: Float): Row? { if (h < .5f || op > .3f || y < y0 - 4 * d || y > b0 + 8 * d) return null; var push = 0f; for (r in rows) { val at = r.cy - scroll + push; val f = r.part * PART * d; if (y >= at - r.low && y < at + f + maxOf(r.ct, 6 * d) + 7 * d) return r; push += f }; return null }
    private fun u(x: Float) = ((x - l0) / (r0 - l0)).coerceIn(.05f, .95f)
    fun letGo() { hold.stop(); rows.forEach { it.wants = 0f }; touched = null; calls.need() }
    override fun onInterceptTouchEvent(e: MotionEvent) = true

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (op > .3f || seeking) return false
                val rolling = !fling.isFinished; fling.forceFinished(true); pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }; removeCallbacks(shut)
                px = e.x; py = e.y; s0 = scroll; h0 = h; doing = if (rolling) SCROLL else 0
                if (over > 0f && h > .9f && e.x > width - 40 * d && e.y in handleY() - 6 * d..handleY() + (RAIL + 6) * d) { doing = RUN; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true }
                val r = rowAt(e.y); touched = r; if (r != null && doing == 0) { r.wants = 5 * d; r.at = u(e.x); if (holds(r)) hold.start() }; if (h < .5f && e.y < drawerY - 6 * d) return false
                calls.need(); return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> { letGo(); if (doing != PULL) doing = DONE }
            MotionEvent.ACTION_MOVE -> {
                pace?.addMovement(e); val dx = e.x - px; val dy = e.y - py
                if (doing == 0 && hypot(dx, dy) > slop) {
                    hold.stop(); touched?.wants = 0f; val upright = abs(dy) >= abs(dx)
                    doing = if (!upright) DONE else if (h < .5f || !isSpread) PULL else if (over > 4 * d) SCROLL else RIFFLE
                    if (doing != DONE) parent?.requestDisallowInterceptTouchEvent(true); if (doing == PULL) held = true; py = e.y
                }
                when (doing) {
                    SCROLL -> { scroll = (s0 - (e.y - py)).coerceIn(0f, over); place(); invalidate() }
                    PULL -> { h = (h0 - (e.y - py) / (height * .34f)).coerceIn(0f, 1f); invalidate() }
                    RIFFLE -> pass(rowAt(e.y))
                    RUN -> { scroll = (over * (e.y - y0 - RAIL * d / 2) / maxOf(1f, b0 - y0 - RAIL * d)).coerceIn(0f, over); pass(rowAt(e.y)); invalidate() }
                }
                calls.need()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val r = touched; val was = doing; letGo(); doing = 0; pace?.addMovement(e); pace?.computeCurrentVelocity(1000, 14000f); val v = if (e.actionMasked == MotionEvent.ACTION_UP) pace?.yVelocity ?: 0f else 0f; val tap = e.actionMasked == MotionEvent.ACTION_UP && hypot(e.x - px, e.y - py) <= slop
                when (was) {
                    SCROLL -> if (abs(v) > 200 * d) { fling.fling(0, scroll.toInt(), 0, -v.toInt(), 0, 0, 0, over.toInt()); calls.need() }
                    PULL -> { held = false; val yes = v < -300 * d || h > .4f && v < 300 * d; spread(yes, -v / (height * .34f) * .4f); calls.spread(yes) }
                    // Left parted long enough to look, then closed again
                    RIFFLE, RUN -> { postDelayed(shut, 2600); invalidate() }
                    0 -> if (tap) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); if (r != null) calls.tapped(r) else if (h < .5f && py >= drawerY - 6 * d) { spread(true); calls.spread(true) } }
                }
            }
        }
        return true
    }
    /** The finger is over this one: it parts to show what's in it, and the last one closes. */
    private fun pass(r: Row?) { var new = false; for (q in rows) { val on = q === r && q.files.isNotEmpty(); if (on && !q.parts) new = true; q.parts = on }; if (new) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); place() } }

    /** Something is carried over the page: the line under it gives. Null when it can't take it. */
    fun aim(x: Float, y: Float, not: Set<String>): Row? {
        val r = rowAt(y)?.takeIf { x >= l0 - 8 * d && x <= r0 + 8 * d && it.takes && it.item.dir && it.path !in not }
        for (q in rows) q.wants = if (q === r) 16 * d else 0f; r?.at = u(x); calls.need(); return r
    }
    /** Over the shut drawer on Home, which opens to take something. */
    fun overDrawer(y: Float) = h < .5f && !isSpread && y > drawerY - 40 * d
    fun unaim() { rows.forEach { it.wants = 0f }; calls.need() }
    fun nudge(by: Float) { if (over > 0f && h > .9f) { scroll = (scroll + by).coerceIn(0f, over); place(); invalidate() } }
    val top get() = y0; val bottom get() = b0

    companion object { const val PIC = 192; const val STRIP = 6; private const val PART = 84f; private const val RAIL = 64f; private const val SCROLL = 1; private const val PULL = 2; private const val RIFFLE = 3; private const val RUN = 4; private const val DONE = 5 }
}
