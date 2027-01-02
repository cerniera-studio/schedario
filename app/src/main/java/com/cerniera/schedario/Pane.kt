package com.cerniera.schedario

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.FileObserver
import android.os.SystemClock
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import com.cerniera.kit.withAlpha
import java.io.File
import kotlin.math.abs
import kotlin.math.log2

/**
 * One panel: Home, or a page whose head is made of the folder's own material, with the dock at its foot. Each panel
 * has its own place, its own order for each folder, its own search and its own choice of files.
 */
class Pane(ctx: Context, val side: Int, private val host: Host) : ViewGroup(ctx) {
    interface Host {
        val hidden: Boolean
        /** What he keeps to hand, by path. */
        val kept: List<String>
        fun chosen(p: Pane): Set<String>
        fun choosing(p: Pane): Boolean
        fun look(p: Pane, path: String): Look
        fun setCols(p: Pane, n: Int)
        fun opened(p: Pane, i: Item)
        fun swapped(copy: Item)
        fun held(p: Pane, i: Item, x: Float, y: Float)
        fun choose(p: Pane, i: Item)
        /** Exactly these, as a finger slides across them. */
        fun rubbed(p: Pane, s: Set<String>)
        /** Everything under one heading. */
        fun together(p: Pane, l: List<Item>)
        fun changed(p: Pane)
        fun sort(p: Pane)
        fun settings(p: Pane)
        fun up(p: Pane)
        fun headAct(p: Pane)
        /** Usage access is needed before apps can be weighed. */
        fun allow()
        fun did(p: Pane, a: Dock.Do)
        fun named(p: Pane, s: String)
        /** One pile, whichever of Make room's pages it is chosen on; and what has just gone from it to the bin. */
        val pile: Set<String>; val just: Long
        fun look(p: Pane, i: Item, of: List<Item>); fun lodge(i: Item, cache: Boolean)
        /** The folder he was in last, other than this one. */
        fun last(p: Pane): String?
    }

    private val d = resources.displayMetrics.density
    private fun dp(v: Number) = context.px(v)
    var path = START; private set
    val home get() = path == START
    /** A folder on the disk, where things can be put. */
    val real get() = path.startsWith("/")
    /** On Home, and nothing being looked for. */
    val atHome get() = home && seek == null
    /** On Make room itself, and on any page of it that holds files. */
    val inRoom get() = path == Sets.ROOM && seek == null
    val piling get() = seek == null && Sets.gathers(path)
    /** The page's own ground is behind its words, rather than a folder's dark. */
    val bare get() = atHome || inRoom
    var items: List<Item> = emptyList(); private set
    private var twins: List<Pair<Item, Item>> = emptyList()
    var look = Look(); private set
    var shut = false; private set
    var loaded = false; private set
    /** What is being looked for, or null when nothing is. */
    var seek: String? = null; private set
    private val places = HashMap<String, Int>()
    /** Where a place was jumped to from, when that isn't the folder above it: Back goes there. */
    private val came = HashMap<String, String>()
    /** It has held something since it was opened: once all of that has gone, there's nothing to stay for. */
    private var had = false
    private var watch: FileObserver? = null; private var turn = 0

    // ---- Home ------------------------------------------------------------------------------------------------

    val start = Home(ctx, object : Home.Calls {
        override fun go(to: String, from: View?) { if (from is Home.Tile) fly(from); this@Pane.go(to) }
        override fun find() = this@Pane.find()
        override fun settings() = host.settings(this@Pane)
        override fun empty() = host.headAct(this@Pane)
    })
    private val roll = object : ScrollView(ctx) { init { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; isFillViewport = false; clipChildren = false; clipToPadding = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(ctx.px(18)); addView(start, LayoutParams(-1, -2)) }; override fun getBottomFadingEdgeStrength() = 0f }

    /** Making room has a page of its own, as Home does. */
    val den = Room(ctx, object : Room.Calls {
        override fun back() = host.up(this@Pane)
        override fun go(to: String) = this@Pane.go(to)
        override fun empty() = host.headAct(this@Pane)
        override fun allow() = host.allow()
        override fun pick(i: Item) = host.choose(this@Pane, i)
        override fun all(l: List<Item>) = host.together(this@Pane, l)
        override fun slid(s: Set<String>) = host.rubbed(this@Pane, s)
        override fun look(i: Item, of: List<Item>) = host.look(this@Pane, i, of)
        override fun app(i: Item, cache: Boolean) = host.lodge(i, cache)
        override val pile get() = host.pile; override val just get() = host.just
    }).apply { visibility = INVISIBLE }

    // ---- The list ------------------------------------------------------------------------------------------

    /** The hold is timed here, not by the list, which forgets it when it is refreshed under the finger. */
    private var touched: String? = null; private var hx = 0f; private var hy = 0f; private var finger = false
    private val holding = Hold(this) { val was = touched ?: return@Hold; cellAt(hx, hy)?.item?.takeIf { it.path == was && !Sets.known(was) }?.let { touched = null; if (!piling && host.choosing(this) && was !in host.chosen(this)) (grid as Grid).rub(was) else if (piling) host.look(this, it, items) else host.held(this, it, hx + grid.left, hy + grid.top) } }

    /** A finger sliding across while files are being chosen takes all it passes, from the first to where it is. */
    private inner class Rub(val at: Int, val on: Boolean, val was: Set<String>) { var x = 0f; var y = 0f }
    private var rub: Rub? = null
    private val rolling = object : Runnable { override fun run() { val r = rub ?: return; val low = dockTop - grid.top - 60 * d; val by = if (r.y < grid.paddingTop + 50 * d) -9 else if (r.y > low) 9 else 0; if (by != 0) { grid.scrollListBy((by * d).toInt()); rubbed(r) }; postOnAnimation(this) } }
    private fun rubbed(r: Rub) { val c = cellAt(r.x.coerceIn(grid.paddingLeft + 1f, grid.width - grid.paddingRight - 2f), r.y.coerceIn(grid.paddingTop + 1f, grid.height - 2f)) ?: return; val b = items.indexOfFirst { it.path == c.item?.path }; if (b < 0) return; val l = items.subList(minOf(r.at, b), maxOf(r.at, b) + 1).map { it.path }.toSet(); val now = if (r.on) r.was + l else r.was - l; if (now != host.chosen(this)) { tick(); host.rubbed(this, now) } }

    private inner class Grid(c: Context) : ListView(c) {
        private val slop = ViewConfiguration.get(c).scaledTouchSlop
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { finger = true; rub = null; hx = e.x; hy = e.y; touched = cellAt(hx, hy)?.item?.path; holding.stop(); if (touched != null && !Sets.isApps(path)) holding.start() }
                MotionEvent.ACTION_MOVE -> {
                    rub?.let { it.x = e.x; it.y = e.y; rubbed(it); return true }
                    val dx = abs(e.x - hx); val dy = abs(e.y - hy)
                    if (dx > slop || dy > slop) {
                        holding.stop(); val t = touched; touched = null
                        if (t != null && host.choosing(this@Pane) && dx > dy * 1.15f) { val n = items.indexOfFirst { it.path == t }; if (n >= 0) { hx = e.x; hy = e.y; rub(t); return true } }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { finger = false; holding.stop(); if (rub != null) { rub = null; removeCallbacks(rolling); return true } }
                else -> holding.stop()
            }
            return super.dispatchTouchEvent(e)
        }
        /** Held, or slid from, while choosing: from here every file the finger passes is taken with it, up, down or across. */
        fun rub(t: String) { val n = items.indexOfFirst { it.path == t }; if (n < 0) return; val was = host.chosen(this@Pane); val r = Rub(n, t !in was, was).also { it.x = hx; it.y = hy }; rub = r; parent.requestDisallowInterceptTouchEvent(true); val now = SystemClock.uptimeMillis(); val x = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, hx, hy, 0); super.dispatchTouchEvent(x); x.recycle(); rubbed(r); postOnAnimation(rolling) }
        // Files fade as they go up under the head, and never at the foot, where the dock floats over them
        override fun getBottomFadingEdgeStrength() = 0f
    }
    val grid: ListView = Grid(ctx).apply {
        id = if (side == 0) R.id.pane_left else R.id.pane_right; divider = null; dividerHeight = 0; itemsCanFocus = true; isScrollingCacheEnabled = false; clipToPadding = false; clipChildren = false; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; selector = android.graphics.drawable.ColorDrawable(0); isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(ctx.px(20)); visibility = INVISIBLE
    }
    private val empty = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = GONE }
    private val emptyBig = ctx.text("", 30f, Kit.INK, displayFace = true); private val emptySay = ctx.text("", 16.5f, Kit.MUTED).apply { setPadding(0, ctx.px(8), 0, 0) }
    private val rail = Rail(ctx, object : Rail.Calls {
        override fun range() = (room() - dp(64)).toFloat().coerceAtLeast(0f)
        override fun to(share: Float) = rollTo((share * most()).toInt())
        override fun says(): String { val y = rolledBy() + (if (most() > 0) rolledBy().toFloat() / most() else 0f) * room(); val i = lines.getOrNull(tops.indexOfLast { it <= y }.coerceAtLeast(0))?.l?.slots?.firstOrNull() ?: return ""; return groups?.getOrNull(i.group)?.name ?: items.getOrNull(i.item)?.let { if (it.dir) "Folders" else if (path == BIN) Words.day(it.date) else Guide.name(it, look.by, java.time.LocalDate.now()) } ?: "" }
    })
    private var named = false
    var groups: List<Guide.Group>? = null; private set
    private var lines: List<Strip.Set> = emptyList(); private var tops = IntArray(1)

    private val adapter = object : BaseAdapter() {
        override fun getCount() = lines.size
        override fun getItem(n: Int): Any = lines[n]
        override fun getItemId(n: Int) = n.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(n: Int) = if (lines[n].l.heads) 1 else 0
        override fun getView(n: Int, old: View?, parent: ViewGroup): View {
            val l = lines[n]; val s = old as? Strip ?: Strip(context)
            if (l.l.heads) s.set(l, { Heading(context).also { h -> h.setOnClickListener { tick(); groups?.getOrNull(h.group)?.let { q -> if (q.items.none { Sets.known(it.path) }) host.together(this@Pane, q.items) } } } }) { v, k -> groups?.getOrNull(k.group)?.let { q -> (v as Heading).show(k.group, q.name, if (l.l.slots.size > 1) "" else "${Words.count(q.items.size, "item")}, ${Words.size(q.items.sumOf { it.size })}") } }
            else s.set(l, { Cell(context).also { c -> c.isClickable = true; c.isFocusable = true; c.setOnClickListener { tapped(c) }; c.setOnLongClickListener { if (!finger && !Sets.isApps(path)) c.item?.let { if (!Sets.known(it.path)) host.choose(this@Pane, it) }; true } } }) { v, k -> cell(v as Cell, k.item, l.way) }
            return s
        }
    }
    private fun cell(c: Cell, n: Int, w: Cell.Way) {
        if (w == Cell.Way.TWIN) { val (k, t) = twins.getOrNull(n) ?: return; c.green = true; c.show(t, w, false, false, k); c.choosing = true; c.choose(t.path in host.chosen(this), false) }
        else { val i = items.getOrNull(n) ?: return; c.green = piling; c.dull = stuck(i); c.show(i, w, named, seek != null || Sets.has(path) || path == Sets.RECENT || path == Sets.KEPT); c.choosing = host.choosing(this); c.choose(i.path in host.chosen(this), false); c.fresh = given[i.path] }
    }
    /** Where the finger came down, across the list: a pair is two things side by side. */
    private val finger0 get() = (hx - grid.paddingLeft).let { x -> cellAt(hx, hy)?.let { x - it.left } ?: Float.MAX_VALUE }
    /** In hand, on the way to where they'll be put: only what can take them stays bright. */
    var carry: Set<String>? = null; set(v) { if (field != v) { field = v; cells().forEach { c -> c.item?.let { c.dull = stuck(it) } } } }
    private fun stuck(i: Item) = carry?.let { !i.dir || Sets.known(i.path) || i.path in it } == true
    private fun tapped(c: Cell) { tick(); val i = c.item ?: return; if (path == TWINS && seek == null && finger0 < c.width / 2) host.swapped(i) else if (i.path == Sets.CACHE && i.count < 0 || i.path == Sets.APPS && i.count < 0) host.allow() else host.opened(this, i) }

    /** The names they are about to have, shown where they are as they're typed. */
    private var given: Map<String, String> = emptyMap()
    fun give(m: Map<String, String>) { given = m; cells().forEach { it.fresh = m[it.item?.path] } }

    /** How the files here are laid: folders have their own way. */
    fun way() = if (path == TWINS && seek == null) Cell.Way.TWIN else if (across <= 1) Cell.Way.ROW else Cell.Way.TILE
    /** How many files sit side by side now, for the pinch and the sort sheet. */
    var across = 1; private set
    private fun inner() = (grid.width - grid.paddingLeft - grid.paddingRight).coerceAtLeast(1)
    private fun headTall() = maxOf(dp(50), (context.sp(15.5f) * 1.35f).toInt() + dp(30))

    /** The page is set: folders in their materials first, then the files under their headings, how many across. */
    private fun fit() {
        if (grid.width == 0 || inRoom) return
        val iw = inner() / d; val out = ArrayList<Strip.Set>(); val pinned = seek != null || path == TWINS || Sets.isApps(path); val files = items.filter { !it.dir }; named = !Look.pictured(files); val rowTall = dp(70).coerceAtLeast((context.sp(17f) + context.sp(14f)).toInt() + dp(28))
        val asked = if (pinned) 1 else look.cols; across = if (asked > 0) asked else if (files.isNotEmpty() && !named) (if (iw > 640) 5 else if (iw > 500) 4 else 3) else 1; val lists = if (iw > 680) 2 else 1
        // How one line of each sort is set: the space between, the height, and what's left clear below
        fun cut(l: Guide.Line, cols: Int, way: Cell.Way): Strip.Set {
            val gap = dp(when (way) { Cell.Way.FOLDER -> 12; Cell.Way.TILE -> if (named) 10 else 8; else -> if (cols > 1) 26 else 0 }); val one = (inner() - gap * (cols - 1)) / cols; if (l.heads) return Strip.Set(l, cols, way, gap, headTall(), dp(4))
            val high = when (way) { Cell.Way.FOLDER -> (Cell.deep(one / d) * d).toInt() + if (one / d < Cell.WIDE) (6 * d + context.sp(Cell.letters(one / d)) * 1.3f + context.sp(12.5f) * 1.35f).toInt() else 0; Cell.Way.TILE -> one + if (named) dp(9) + (context.sp(Cell.letters(one / d)) * 1.36f * Cell.LINES).toInt() else 0; Cell.Way.TWIN -> dp(76).coerceAtLeast((context.sp(15f) + context.sp(13.5f)).toInt() + dp(30)); else -> rowTall }
            return Strip.Set(l, cols, way, gap, high, if (way == Cell.Way.FOLDER) dp(12) else if (way == Cell.Way.TILE) gap else 0)
        }
        fun moved(l: Guide.Line, g: Int, n: Int) = Guide.Line(l.heads, l.slots.map { Guide.Slot(it.group + g, it.item + n, it.col, it.wide) })
        fun run(n: Int, from: Int, cols: Int, way: Cell.Way) { Guide.lines(n, null, cols, false).forEach { out += cut(moved(it, 0, from), cols, way) } }
        fun head(g: Int) { out += Strip.Set(Guide.Line(true, listOf(Guide.Slot(g, -1, 0, 1))), 1, Cell.Way.ROW, 0, headTall(), dp(4)) }
        fun folders(n: Int, from: Int) { if (asked == 1) run(n, from, lists, Cell.Way.ROW) else run(n, from, if (asked > 1) minOf(asked, (iw / 84).toInt().coerceAtLeast(2)) else Math.round(iw / 172).coerceIn(2, 6), Cell.Way.FOLDER) }
        val g = groups; val ways = if (path == TWINS && seek == null) Cell.Way.TWIN else if (across <= 1) Cell.Way.ROW else Cell.Way.TILE; val cols = if (ways == Cell.Way.TILE) across else lists
        if (path == TWINS && seek == null) run(twins.size, 0, lists, Cell.Way.TWIN)
        else if (seek != null) run(items.size, 0, lists, Cell.Way.ROW)
        else if (g == null) { val n = items.indexOfFirst { !it.dir }.let { if (it < 0) items.size else it }; if (n > 0) folders(n, 0); if (n < items.size) run(items.size - n, n, cols, ways) }
        else {
            var from = 0; var k = 0; while (k < g.size && g[k].items.firstOrNull()?.dir == true) { head(k); folders(g[k].items.size, from); from += g[k].items.size; k++ }
            // Groups small enough share a line, so none leaves a hole beside it
val rest = g.drop(k); if (rest.isNotEmpty()) Guide.lines(rest.sumOf { it.items.size }, rest, cols, ways == Cell.Way.TILE, if (iw / cols < 84) 2 else 1).forEach { out += cut(moved(it, k, from), cols, ways) }
        }
        lines = out; tops = IntArray(out.size + 1); out.forEachIndexed { i, l -> tops[i + 1] = tops[i] + l.tall }; adapter.notifyDataSetChanged(); rolled()
    }
    /** In order, and grouped: folders first, together. What's on the page and what the viewer swipes through are this one list. */
    private fun arranged(all: List<Item>): List<Item> {
        if (seek != null || path == TWINS || Sets.isApps(path)) { groups = null; return Order.sort(all, look) }
        if (path == Sets.ROOM) return all
        val files = all.filter { !it.dir }; val dirs = Order.sort(all.filter { it.dir }, look).let { l -> if (path == Reader.HOME.path) { val k = host.kept; l.sortedByDescending { it.path in k } } else l }; val g = if (path == Sets.KEPT) null else Guide.of(files, look)
        groups = if (dirs.isEmpty()) g else if (files.isEmpty()) null else listOf(Guide.Group("Folders", dirs)) + (g ?: listOf(Guide.Group(if (path == Reader.HOME.path) "Loose files" else "Files", Order.sort(files, look))))
        return groups?.flatMap { it.items } ?: (dirs + Order.sort(files, look))
    }

    // ---- How far down it is ------------------------------------------------------------------------------------------

    private fun room() = dockTop - grid.top - grid.paddingTop
    private fun most() = maxOf(0, tops.last() - (grid.height - grid.paddingTop - grid.paddingBottom))
    private fun rolledBy(): Int { val v = grid.getChildAt(0) ?: return 0; return (tops.getOrElse(grid.firstVisiblePosition) { 0 } + grid.paddingTop - v.top).coerceIn(0, maxOf(0, most())) }
    private fun rollTo(y: Int) { val n = tops.indexOfLast { it <= y }.coerceIn(0, maxOf(0, lines.size - 1)); grid.setSelectionFromTop(n, tops[n] - y) }
    private var reading = -1
    private fun rolled() {
        val m = most(); val on = m > 90 * d && !bare && lines.isNotEmpty(); rail.visibility = if (on || rail.busy) VISIBLE else INVISIBLE; if (on) rail.at(rolledBy().toFloat() / m)
        // The heading being read is said in the page's head, until the next one takes its place
        val y = rolledBy(); val k = if (groups == null || y < dp(30)) -1 else { var n = tops.indexOfLast { it <= y + dp(20) }.coerceIn(0, lines.size - 1); while (n > 0 && !lines[n].l.heads) n--; lines.getOrNull(n)?.l?.takeIf { it.heads }?.slots?.first()?.group ?: -1 }
        if (k != reading) { reading = k; tellHead() }
    }

    // ---- The page's head -----------------------------------------------------------------------------------------------

    /** The folder's own material, flowing into the page, with its name on it. */
    private inner class Hero(c: Context) : ViewGroup(c) {
        val back = Knob(c, Ico.BACK, "Back", false, -1) { host.up(this@Pane) }; val by = Pill(c, "", Ico.DOWN, Pill.How.OVER, 48, 15f) { host.sort(this@Pane) }; val act = Pill(c, "Empty", null, Pill.How.FOIL, 48) { host.headAct(this@Pane) }; val seeks = Knob(c, Ico.FIND, "Search", false, -1) { host.did(this@Pane, Dock.Do.FIND) }
        val title = c.text("", 33f, -1, displayFace = true).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; isAccessibilityHeading = true; includeFontPadding = false; setShadowLayer(5 * d, 0f, d, 0xA0000000.toInt()) }
        val say = c.text("", 15f, -1).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; setShadowLayer(4 * d, 0f, d, 0xB0000000.toInt()) }
        private val p = Paint(); private var key = ""; private var hide: BitmapShader? = null; private val m = Matrix(); private val f = Path(); private val e = Path()
        init { setWillNotDraw(false); listOf(title, say, back, by, act, seeks).forEach { addView(it) } }
        val k get() = if (aside) .74f else 1f
        override fun onMeasure(ws: Int, hs: Int) {
            val w = MeasureSpec.getSize(ws); setMeasuredDimension(w, edge.top + (168 * k * d).toInt()); fun View.most(a: Int) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.AT_MOST), 0)
            listOf(back, seeks).forEach { it.measure(MeasureSpec.makeMeasureSpec(dp(48), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(52), MeasureSpec.EXACTLY)) }; by.most(w / 2); act.most(w / 2); title.textSize = if (aside) 27f else 33f; val r = room(w); title.most(r); say.most(r)
        }
        private fun room(w: Int) = w - edge.left - dp(if (outer) 40 else 6) - dp(48) - edge.right - dp(10) - (if (by.visibility == VISIBLE) by.measuredWidth else 0) - (if (act.visibility == VISIBLE) act.measuredWidth + dp(8) else 0) - if (seeks.visibility == VISIBLE) seeks.measuredWidth else 0
        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
            fun View.put(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
            val w = r - l; val x = edge.left + dp(if (outer) 34 else 6); val y = edge.top + dp(if (aside) 6 else 14); val all = title.measuredHeight + dp(2) + say.measuredHeight; val mid = y + maxOf(all, dp(52)) / 2; back.put(x, mid - back.measuredHeight / 2); title.put(x + dp(48), mid - all / 2); say.put(x + dp(48), mid - all / 2 + title.measuredHeight + dp(2)); val e = w - edge.right - dp(8); by.put(e - by.measuredWidth, mid - by.measuredHeight / 2); act.put(e - dp(6) - act.measuredWidth, mid - act.measuredHeight / 2); seeks.put(e - seeks.measuredWidth, mid - seeks.measuredHeight / 2)
        }
        private fun wave(q: Path, w: Float, close: Boolean) { q.rewind(); val t = edge.top.toFloat(); fun y(v: Float) = t + v * k * d
            if (close) { q.moveTo(0f, 0f); q.lineTo(w, 0f); q.lineTo(w, y(98f)) } else q.moveTo(w, y(98f)); q.cubicTo(w * .8f, y(82f), w * .72f, y(128f), w * .5f, y(120f)); q.cubicTo(w * .3f, y(113f), w * .24f, y(146f), 0f, y(140f)); if (close) q.close() }
        override fun draw(c: Canvas) { val q = shored; if (q == null) super.draw(c) else { val s = c.save(); c.clipPath(q); super.draw(c); c.restoreToCount(s) } }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val at = if (seek != null) Sets.DOWNLOADS else path; val s = Skin.of(at, Reader.HOME.path); val z = "$at|$s|$width|$height"
            if (z != key) { key = z; val b = Skin.picture(s); val q = Cut.of(at, s); val j = maxOf(w / b.width, h * 1.25f / b.height) * if (s == Skin.FILMS) 1.02f else 1.18f; m.setTranslate(-b.width / 2f, -b.height * (if (s == Skin.FILMS) .40f else .42f)); m.postScale(if (q.flip) -j else j, j); if (s != Skin.FILMS) m.postRotate(((q.turn + 90) % 180 - 90) * .5f); m.postTranslate(w * (.5f + q.dx * .2f), h * .5f); hide = BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { setLocalMatrix(m) }; wave(f, w, true); wave(e, w, false) }
            p.reset(); p.isAntiAlias = true; p.isFilterBitmap = true; p.shader = hide; p.colorFilter = Cut.of(at, s).shade; c.drawPath(f, p); p.colorFilter = null
            p.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0xB8030806.toInt(), 0x68030806, 0x88030806.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP); c.drawPath(f, p); p.shader = LinearGradient(0f, h * .3f, 0f, h * .9f, 0x00030806, 0x90030806.toInt(), Shader.TileMode.CLAMP); c.drawPath(f, p)
            if (edge.top > 0) { p.shader = LinearGradient(0f, 0f, 0f, edge.top * 1.6f, 0x80030806.toInt(), 0x00030806, Shader.TileMode.CLAMP); c.drawPath(f, p) }
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0x70FFFFFF, 0xD0FFE9B8.toInt(), 0x50FFFFFF), null, Shader.TileMode.CLAMP); p.setShadowLayer(9 * d, 0f, 0f, 0xFFFFD98A.toInt()); c.drawPath(e, p)
        }
    }
    private val hero = Hero(ctx).apply { visibility = INVISIBLE }

    /** A line of explanation some pages need, and what can be done with all of it. */
    private val note = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = GONE }
    private val noteSay = ctx.text("", 15f, Kit.MUTED); private val noteAct = Pill(ctx, "", null, Pill.How.FOIL, 50) { host.headAct(this) }

    private val asks = EditText(ctx).apply {
        background = null; isSingleLine = true; textSize = 18f; hint = "films over 1 GB"; typeface = Kit.sans(ctx, 400); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; contentDescription = "Search the phone"
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI; setPadding(ctx.px(4), 0, 0, 0)
        addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun afterTextChanged(s: Editable?) { if (seek != null && seek != s.toString()) { seek = s.toString(); removeCallbacks(looking); postDelayed(looking, 90) } } })
        setOnEditorActionListener { _, _, _ -> keys(false); true }
    }
    private val well = object : LinearLayout(ctx) {
        val p = Paint(); init { gravity = Gravity.CENTER_VERTICAL; setWillNotDraw(false); visibility = GONE }
        override fun onDraw(c: Canvas) { val r = RectF(d / 2, d / 2, width - d / 2, height - d / 2); val q = height / 2f; p.reset(); p.isAntiAlias = true; p.color = Tint.glass or (255 shl 24); c.drawRoundRect(r, q, q, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = withAlpha(Tint.champ, .7f); c.drawRoundRect(r, q, q, p); Ico.draw(c, Ico.FIND, 26 * d, q, 22 * d, Tint.champ, p) }
    }.apply { setPadding(ctx.px(44), 0, ctx.px(4), 0); addView(asks, LinearLayout.LayoutParams(0, -1, 1f)); addView(Knob(ctx, Ico.CLOSE, "Close search", false) { if (asks.text.isNotEmpty()) asks.setText("") else endFind() }, LinearLayout.LayoutParams(ctx.px(48), ctx.px(48))) }

    // ---- The dock ------------------------------------------------------------------------------------------------------

    val dock = Dock(ctx, object : Dock.Calls { override fun did(a: Dock.Do) = host.did(this@Pane, a)
    override fun named(s: String) = host.named(this@Pane, s) })
    private var wide = false; private var split = false
    /** On the main screen the third key splits the page in two; on the cover it goes to the other panel. */
    fun tellDock(wide: Boolean, split: Boolean) {
        this.wide = wide; this.split = split; val l = if (outer) host.last(this) else null
        dock.tell(if (seek != null) Dock.Do.FIND else if (home) Dock.Do.HOME else if (path == Sets.KEPT) Dock.Do.KEPT else null, wide, split, side, !piling && !Sets.isApps(path), outer, outer && aside && atHome, l?.let(Reader::title), outer && sorted)
    }
    /** A page whose order is his to set. */
    private val sorted get() = seek == null && !home && path != BIN && path != TWINS && !piling && !Sets.isApps(path) && path != Sets.RECENT && path != Sets.KEPT

    init {
        clipChildren = false; empty.addView(emptyBig); empty.addView(emptySay); note.addView(noteSay); note.addView(noteAct, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.px(12) }); grid.adapter = adapter; listOf(roll, den, grid, empty, rail, hero, note, well, dock).forEach { addView(it) }; dress()
        grid.setOnScrollListener(object : AbsListView.OnScrollListener { override fun onScrollStateChanged(v: AbsListView?, s: Int) {}; override fun onScroll(v: AbsListView?, a: Int, b: Int, c: Int) { if (this@Pane.width > 0) rolled() } })
    }

    /** Day or night: everything takes its colour again. */
    fun dress() { start.dress(); den.dress(); dock.dress(); rail.invalidate(); emptyBig.setTextColor(Tint.ink); listOf(emptySay, noteSay).forEach { it.setTextColor(Tint.mute) }; asks.setTextColor(Tint.ink); asks.setHintTextColor(Tint.mute); well.invalidate(); noteAct.invalidate(); adapter.notifyDataSetChanged() }

    // ---- Laying it out --------------------------------------------------------------------------------------------------

    /** Room kept clear at each edge: the phone's own bars, or nothing where the panel meets the crease or the rail. */
    private var edge = Rect(); private var ime = 0
    /** Beside the rail, whose edge flows into the page. */
    private var outer = false
    /** A short, wide panel: Home in two columns, the dock under the left one. */
    var aside = false; private set
    private var listTop = 0; private var dockTop = 0
    /** How much of the foot the dock takes, for what floats above it. */
    val footH get() = height - dockTop

    /** With a rail beside it, a page's head flows up to the rail's own bright edge and stops there. */
    private var shored: Path? = null; private var shoreOf: Triple<Float, Float, Float>? = null
    fun shore(t: Triple<Float, Float, Float>?) { if (t == shoreOf) return; shoreOf = t; shored = t?.let { (w, h, r) -> Sky.shore(w, h, r).apply { lineTo(w + 60, h + 40); lineTo(w + 60, -40f); close(); transform(Matrix().apply { setTranslate(-r, 0f); postScale(d, d) }) } }; hero.invalidate() }
    fun arrange(e: Rect, rail: Boolean, keyboard: Int) { if (edge != e || outer != rail || ime != keyboard) { val was = outer; edge = Rect(e); outer = rail; ime = keyboard; requestLayout(); if (was != rail) post { tellHead() } } }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h); if (w == 0 || h == 0) return
        fun View.at(a: Int, b: Int) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxOf(0, b), MeasureSpec.EXACTLY))
        val inH = h - edge.top - edge.bottom; val inW = w - edge.left - edge.right; aside = inH < 520 * d && inW >= 520 * d
        dock.at(if (aside && inW < 700 * d) dp(296) else if (aside) maxOf(dp(304), minOf(dp(430), (inW * .44f).toInt() - dp(if (outer) 34 else 12))) else minOf(inW - dp(24), dp(430)), 0); val low = if (ime > edge.bottom) ime + dp(8) else edge.bottom + dp(if (edge.bottom > 0) 6 else 12); dockTop = h - low - dock.room
        // Android keeps a page's last measure while its width is the same, so it's told when anything else has changed
        val foot = edge.bottom + dp(12) + dock.slim + dp(8); val clear0 = Rect(edge.left, 0, edge.right, edge.bottom); if (start.safe != clear0 || start.rail != outer || start.room != h - edge.top || start.foot != foot) { start.safe = clear0; start.rail = outer; start.room = h - edge.top; start.foot = foot; start.forceLayout(); roll.forceLayout() }
        // It rolls away under the phone's own bar, never through it
        roll.at(w, h - edge.top); hero.at(w, 0); den.safe = clear0; den.foot = foot; den.rail = outer; den.aside = aside; den.dock = if (aside) edge.left + dp(if (outer) 26 else 12) + dock.measuredWidth else 0; den.low = inH < 700 * d; den.forceLayout(); den.at(w, h - edge.top)
        val l = edge.left + dp(if (outer) 38 else 20); val r = edge.right + dp(20); val cw = w - l - r; val head = hero.measuredHeight - (56 * hero.k * d).toInt(); listTop = head
        if (well.visibility == VISIBLE) { well.at(cw, dp(54)); listTop = hero.measuredHeight - (16 * hero.k * d).toInt() + dp(54) }
        if (note.visibility == VISIBLE) { note.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), 0); listTop = hero.measuredHeight - dp(6) + note.measuredHeight }
        // Settled here, before the list is measured: done while laying out, Android drops the next request
        val top = dp(if (well.visibility == VISIBLE || note.visibility == VISIBLE) 10 else if (groups == null) 30 else 14); val clear = h - dockTop + dp(18); if (grid.paddingLeft != l || grid.paddingRight != r || grid.paddingTop != top || grid.paddingBottom != clear) grid.setPadding(l, top, r, clear)
        grid.at(w, h - listTop); empty.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), 0); rail.at(dp(230), dp(64))
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun View.put(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        val x = edge.left + dp(if (outer) 38 else 20); roll.put(0, edge.top); den.put(0, edge.top); grid.put(0, listTop); hero.put(0, 0); if (well.visibility == VISIBLE) well.put(x, hero.measuredHeight - (16 * hero.k * d).toInt()); if (note.visibility == VISIBLE) note.put(x, hero.measuredHeight - dp(6)); empty.put(x, listTop + dp(34)); rail.put(w - edge.right - rail.measuredWidth + dp(1), listTop + dp(10))
        // It grows upwards from where it stands
        dock.put(if (aside) edge.left + dp(if (outer) 26 else 12) else edge.left + (w - edge.left - edge.right - dock.measuredWidth) / 2, dockTop + dock.room - dock.measuredHeight)
        // Beside the folders it stops short of them; elsewhere it runs to the page's own edge
        dock.reach(dock.left, if (aside) dp(4) else w - dock.right)
        // Only when the room itself has changed: setting the list again asks for another layout
        val k = "${grid.width}|${grid.paddingLeft}|${grid.paddingRight}|${resources.configuration.fontScale}"; if (k != fitted) { fitted = k; post { fit() } } else post { rolled() }
    }
    private var fitted = ""
    /** Everything keeps to its own place but the dock, which runs out into the page's line of light. */
    override fun drawChild(c: Canvas, v: View, t: Long): Boolean { if (v === dock) return super.drawChild(c, v, t); val s = c.save(); c.clipRect(v.left, v.top, v.right, v.bottom); val r = super.drawChild(c, v, t); c.restoreToCount(s); return r }

    /** The dock steps back while something is carried and stands as the bin's mouth, and is itself again after. */
    var called = false; set(v) { if (field != v) { field = v; dock.called = v && path != BIN } }

    // ---- From page to page ----------------------------------------------------------------------------------------------------

    /** Which is showing: Home, Make room, or a page under its folder's own head. */
    private enum class Face { HOME, ROOM, PAGE }
    private var face = Face.HOME
    private fun turn(slowly: Boolean) {
        val was = face; val to = if (seek != null) Face.PAGE else if (home) Face.HOME else if (inRoom) Face.ROOM else Face.PAGE; face = to; val parts = mapOf(Face.HOME to listOf<View>(roll), Face.ROOM to listOf<View>(den), Face.PAGE to listOf<View>(grid, hero))
        parts.values.flatten().forEach { it.animate().cancel(); it.alpha = 1f; it.translationY = 0f; it.scaleX = 1f; it.scaleY = 1f }; if (to == Face.ROOM) den.open()
        if (still || width == 0 || !slowly) parts.forEach { (f, l) -> l.forEach { it.visibility = if (f == to) VISIBLE else INVISIBLE } }
        else {
            parts.getValue(to).forEach { it.visibility = VISIBLE; it.alpha = 0f }
            when (to) { Face.PAGE -> { grid.translationY = 42 * d; grid.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(Kit.ease).start(); hero.animate().alpha(1f).setDuration(if (was == to) 240 else 380).start() }
                Face.ROOM -> den.animate().alpha(1f).setDuration(280).start(); Face.HOME -> { roll.animate().alpha(1f).setDuration(320).setInterpolator(Kit.ease).start(); start.band.again() } }
            parts.filterKeys { it != to }.forEach { (f, l) -> l.forEach { v -> if (v.visibility == VISIBLE && f == was) { v.animate().alpha(0f).setDuration(if (to == Face.PAGE) 220 else 180).withEndAction { if (face != f) { v.visibility = INVISIBLE; v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f } }.also { a -> if (to != Face.HOME && v === roll) a.scaleX(1.03f).scaleY(1.03f) }.start() } else v.visibility = INVISIBLE } }
        }
        rail.visibility = INVISIBLE; if (to != Face.PAGE) empty.visibility = GONE
    }

    /** The folder that was tapped grows into the page, and its material becomes the head of it. */
    private class Flight(val s: Skin, val r: RectF, val deep: Float) { val t0 = SystemClock.uptimeMillis() }
    private var flight: Flight? = null; private val fp = Paint()
    private fun fly(t: Home.Tile) { if (still) return; val a = IntArray(2); val b = IntArray(2); t.getLocationInWindow(a); getLocationInWindow(b); val x = (a[0] - b[0]).toFloat(); val y = (a[1] - b[1]).toFloat(); flight = Flight(t.s, RectF(x, y, x + t.width, y + t.height), t.height / d); invalidate() }
    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c); val f = flight ?: return; val u = (SystemClock.uptimeMillis() - f.t0) / 440f; if (u >= 1f) { flight = null; return }
        val k = Kit.ease.getInterpolation(u); val x = f.r.left * (1 - k) - width * .06f * k; val y = f.r.top * (1 - k) - 90 * d * k; val sx = 1 + (width * 1.12f / f.r.width() - 1) * k; val sy = 1 + (minOf(sx, 300 * d / f.r.height()) - 1) * k
        val s = c.saveLayerAlpha(null, ((1 - k) * 255).toInt()); c.translate(x, y); c.scale(sx * d, sy * d); Folder.draw(c, f.r.width() / d, f.deep, f.s, null); c.restoreToCount(s); postInvalidateOnAnimation()
    }

    /** Goes to a folder, a kind, what could go, the bin or the copies; or Home. */
    fun go(to: String, slowly: Boolean = true, jump: Boolean = true) {
        if (seek != null) endFind(to == path && home); if (to == path && (loaded || home)) { if (inRoom) return; if (home) roll.smoothScrollTo(0, 0) else grid.smoothScrollToPosition(0); return }
        val was = path; if (!home) places[path] = grid.firstVisiblePosition; if (jump && to != START && !(real && to.startsWith("$path/"))) came[to] = was; if (to == START) came.clear()
        enter(to, slowly); host.changed(this)
    }
    /** What Back does here: to where this was opened from, else the folder above, else Home. */
    fun up() { val was = path; val to = came.remove(path)?.takeIf { it != path && (!it.startsWith("/") || File(it).isDirectory) } ?: above(); if (home) return; places.remove(was); if (to == START) came.clear(); enter(to, true); host.changed(this); post { bring(was) } }
    /** The folder above this one. */
    fun above(): String = if (path.startsWith(Sets.CLEAR) && path != Sets.ROOM || path == TWINS) Sets.ROOM else if (!real || path == Reader.HOME.path) START else File(path).parent ?: START
    fun climb() { came.remove(path); up() }

    private fun enter(to: String, slowly: Boolean) {
        path = to; had = false; given = emptyMap(); reading = -1; loaded = false; shut = false; items = emptyList(); twins = emptyList(); groups = null; empty.visibility = GONE; note.visibility = GONE; watchIt(); if (home) { fit(); start.tell(); turn(slowly); tellHead(); return }
        look = host.look(this, to); fit(); tellHead(); requestLayout(); turn(slowly); hero.invalidate(); load(places[to] ?: 0)
    }

    fun reload() { if (seek != null) looking.run() else if (!home) load(null); start.tell() }
    /** Gone from here at once, before the phone has been read again: a kind, or what was found, is only a list of files. */
    fun without(gone: Set<String>) { if (home || real && seek == null || items.none { it.path in gone }) return; if (path == TWINS) { twins = twins.filter { it.second.path !in gone }; items = twins.map { it.second } } else items = arranged(items.filter { it.path !in gone }); fit(); tellHead() }

    /** Folders wear what they really hold, once the phone has been read. */
    private fun weighed(l: List<Item>) = l.map { i -> if (!i.dir || Sets.known(i.path)) i else Phone.total(i.path)?.let { i.copy(size = it.size, newest = it.newest) } ?: i.copy(newest = if (Phone.read) 0 else -1) }

    /** The phone has been read again, or a job has changed it. */
    fun heard() { start.tell(); if (piling && !inRoom && had && Phone.room[path] == null) { host.up(this); return }; if (seek != null) looking.run() else if (!home && !real) load(null) else if (!home && loaded) { items = arranged(weighed(items)); fit() }; tellHead() }

    private fun load(at: Int?) {
        val mine = ++turn; val of = path
        fun take(l: List<Item>?, sorted: Boolean = false) {
            if (mine != turn || of != path || seek != null) return
            shut = l == null; loaded = true; if (!l.isNullOrEmpty()) had = true
            if (!sorted) { look = host.look(this, of); items = arranged(weighed(l.orEmpty())) } else items = l.orEmpty()
            fit(); if (at != null && at < adapter.count) grid.setSelection(at); nothing(!inRoom && items.isEmpty()); tellHead(); host.changed(this)
        }
        when {
            of == BIN -> take(Phone.binned.map { b -> Item(b.file.path, b.file.name, b.file.isDirectory, Phone.binWeights[b.id] ?: 0L, b.at, from = b.from.path) })
            of == TWINS -> { twins = Phone.twins.flatMap { g -> g.drop(1).map { g[0].item() to it.item() } }; take(twins.map { it.second }, true) }
            of == Sets.ROOM -> { den.tell(); take(Phone.room.values.flatMap { l -> l.map { it.item() } }, true) }
            of == Sets.RECENT -> take(Phone.recent.map { it.item() })
            of == Sets.KEPT -> take(host.kept.map(::File).filter { it.exists() }.map { f -> Item(f.path, f.name, f.isDirectory, if (f.isDirectory) 0L else f.length(), f.lastModified(), count = if (f.isDirectory) f.list()?.size ?: -1 else 0) })
            of == Sets.CACHE -> take(Apps.all.filter { it.cache > 0 }.map { it.item(true) }); of == Sets.APPS -> take(Apps.unused.map { it.item(false) }); of == Sets.ALL_APPS -> take(Apps.all.map { it.item(false) })
            Sets.gathers(of) -> { val k = host.look(this, of); look = k; val all = Phone.room[of].orEmpty().map { it.item() }; val g = Guide.of(all, k); groups = g; take(g?.flatMap { it.items } ?: Order.sort(all, k), true) }
            // Thousands of files, so they're put in order off the main thread
            Sets.has(of) -> { val lot = Sets.lot(Phone.lots, of); val k = host.look(this, of); look = k; if (lot == null && !Phone.read || lot != null && lot.files > 0 && lot.all.isEmpty()) { items = emptyList(); fit(); tellHead() } else Reader.later { val all = lot?.all.orEmpty().map { it.item() }; val g = Guide.of(all, k); val l = g?.flatMap { it.items } ?: Order.sort(all, k); Reader.main.post { if (mine == turn && of == path && seek == null) { groups = g; take(l, true) } } } }
            else -> Reader.folder(context, of, host.hidden, ::take)
        }
    }

    private fun nothing(yes: Boolean) {
        val ask = seek == null && Sets.isApps(path) && !Apps.known && !Apps.allowed(context); empty.visibility = if (yes && !ask) VISIBLE else GONE; if (!yes) return
        val (a, b) = when { seek?.isBlank() == true -> "Ask for it plainly" to "A name, or something like \"films over 1 GB\", \"pdf this week\" or \"photos today\"."; seek != null -> (if (Phone.read) "Nothing matches that" else "Still reading the phone") to (if (Phone.read) "Try fewer words, or part of the name." else "Results come in as soon as it's done.")
            path == BIN -> "The bin is empty" to "What you delete waits here until you empty it."; path == TWINS -> (if (Phone.looking) "Looking for copies" else "No copies") to (if (Phone.looking) "Each file is read and compared, so this can take a few minutes." else "Every file on the phone is the only one of its kind.")
            path == Sets.APPS -> "All in use" to "Every app of yours has been opened in the last month."; Sets.isApps(path) && !Apps.known -> "Weighing your apps" to "This takes a moment the first time."
            path == Sets.KEPT -> "Nothing here yet" to "Select a file or folder, then More, then Add to Favourites."; path == Sets.RECENT -> (if (Phone.read) "Nothing yet" else "Reading the phone") to "Your newest files gather here, from every folder."; Sets.has(path) || path == Sets.ROOM -> (if (Phone.read) "None" else "Reading the phone") to (if (Phone.read) "Nothing on the phone fits here now." else "This takes a moment the first time.")
            shut -> "Kept closed" to "Android keeps this folder closed to every other app."; else -> "Nothing in here yet" to "Press + to add a folder or a text file." }
        emptyBig.text = a; emptySay.text = b
    }

    /** The order, the headings or the columns changed: the same files, set again. */
    fun again() { if (home) return; look = host.look(this, path); if (path != TWINS && !inRoom) items = arranged(items); fit(); tellHead(); host.changed(this) }
    fun refresh() { if (inRoom) { den.marks(); return }; val s = host.chosen(this); val on = host.choosing(this); cells().forEach { it.choosing = on; it.choose(it.item?.path in s) } }
    /** What's chosen isn't left under the dock that has just grown over it. */
    fun reveal(path: String) = post { val c = cells().firstOrNull { it.item?.path == path } ?: return@post; val s = c.parent as Strip; val under = grid.top + s.top + c.bottom + dp(8) - dockTop; if (under > 0) grid.smoothScrollBy(under, 180) }

    // ---- Search ------------------------------------------------------------------------------------------------------------------------------------

    fun find() {
        if (seek != null) { keys(true); return }; val was = home; if (!home) places[path] = grid.firstVisiblePosition
        seek = ""; asks.setText(""); items = emptyList(); twins = emptyList(); groups = null; note.visibility = GONE; well.visibility = VISIBLE; hero.invalidate(); requestLayout(); if (was || path == Sets.ROOM) turn(true); looking.run(); tellHead(); keys(true); host.changed(this)
    }
    fun endFind(stay: Boolean = true) {
        if (seek == null) return; keys(false); seek = null; well.visibility = GONE; items = emptyList(); groups = null; loaded = false; empty.visibility = GONE; hero.invalidate(); requestLayout(); fit()
        if (stay) { if (home) turn(true) else { if (path == Sets.ROOM) turn(true); load(places[path] ?: 0) } }; tellHead(); host.changed(this)
    }
    fun keys(on: Boolean) { val m = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java); if (on) { asks.requestFocus(); asks.postDelayed({ m.showSoftInput(asks, 0) }, 60) } else { m.hideSoftInputFromWindow(windowToken, 0); asks.clearFocus() } }
    private var asked = ""
    private val looking: Runnable = Runnable {
        val q = seek ?: return@Runnable; val s = Phone.snap; val mine = ++turn; val hid = host.hidden
        if (s == null || q.isBlank()) { items = emptyList(); asked = "Say it as you would"; fit(); nothing(true); tellHead(); host.changed(this); return@Runnable }
        Reader.later { val w = Seek(q); val all = w.run(s, hid); val l = all.take(400).map { it.item() }; val say = Words.count(all.size, "thing") + (if (w.says.isEmpty()) "" else ", ${w.says}") + if (all.size > 400) ", the newest 400" else ""
            Reader.main.post { if (mine == turn && seek == q) { items = weighed(l); asked = say; loaded = true; fit(); nothing(items.isEmpty()); tellHead(); host.changed(this) } } }
    }

    // ---- Words ------------------------------------------------------------------------------------------------------------------------------------------

    fun tellHead() {
        if (bare) return; val g = groups?.getOrNull(reading); val total = items.sumOf { it.size }; hero.title.text = if (seek != null) "Search" else Reader.title(path)
        hero.say.text = if (seek != null) asked else if (g != null) "${g.name}, ${Words.count(g.items.size, "item")}" else when {
            !loaded -> "Reading"; shut -> "Kept closed"; path == TWINS -> Words.count(twins.size, "pair"); path == Sets.CACHE -> Words.size(Apps.cache); path == Sets.ALL_APPS && !Apps.known -> Words.size(Phone.apps(maxOf(1L, Phone.whole() - Phone.free()))) + " with Android"
            else -> Words.count(items.size, if (Sets.isApps(path)) "app" else Sets.said[path] ?: "item") + (if (total > 0) ", ${Words.size(total)}" else "") + (Sets.why[path]?.let { ", $it" } ?: "") }
        val own = !sorted; hero.by.visibility = if (own || outer) GONE else VISIBLE; hero.seeks.visibility = if (outer && seek == null && !piling && path != BIN) VISIBLE else GONE; hero.by.words = Words.order(look).replaceFirstChar { it.uppercaseChar() }; hero.by.contentDescription = "${hero.by.words}. Order, headings and columns"
        hero.act.visibility = if (seek == null && path == BIN && items.isNotEmpty() && !host.choosing(this)) VISIBLE else GONE; hero.act.contentDescription = "Empty the bin, ${Words.size(total)}"; hero.requestLayout()
        val say = if (seek != null) "" else when { path == TWINS && twins.isNotEmpty() -> "The same contents, whatever they're called. The one on the left is kept. Tap the one on the right to let it go, or the left to keep the other instead." + if (Phone.waiting > 0) " ${Phone.waiting} large ones are still being read." else ""
            path == Sets.CACHE && loaded && Apps.known -> "Android lets Schedario clear the shared part at once. For the rest, tap an app and clear its cache under Storage."; path == Sets.APPS && loaded && items.isNotEmpty() -> "Not opened for a month. Tap one to see it or remove it."; Sets.isApps(path) && !Apps.known && !Apps.allowed(context) -> "Android keeps each app's size to itself until you allow it. With usage access they stand here by size, with their cache and those you no longer open."; else -> "" }
        val act = if (seek != null) "" else when { path == Sets.CACHE && Apps.shared > 0 -> "Clear the shared part, ${Words.size(Apps.shared)}"; Sets.isApps(path) && !Apps.known && !Apps.allowed(context) -> "Allow access"; else -> "" }
        noteSay.text = say; noteSay.visibility = if (say.isEmpty()) GONE else VISIBLE; noteAct.words = act; noteAct.visibility = if (act.isEmpty()) GONE else VISIBLE; val v = if (say.isEmpty() && act.isEmpty()) GONE else VISIBLE; if (note.visibility != v) note.visibility = v; note.requestLayout()
    }
    /** This panel by name. */
    val says get() = if (seek != null) "Search" else Reader.title(path)

    // ---- Two fingers: how many across --------------------------------------------------------------------------------------------------------------

    private var pinching = false; private var n0 = 1; private var spread = 1f
    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(g: ScaleGestureDetector): Boolean { spread = 1f; n0 = if (items.none { !it.dir } && look.cols == 0) lines.firstOrNull { !it.l.heads }?.cols ?: 2 else across; return true }
        override fun onScale(g: ScaleGestureDetector): Boolean { spread *= g.scaleFactor; val n = Math.round(n0 - log2(spread) * 2.4f).coerceIn(1, Look.MOST); if (n != across || look.cols == 0 && n != n0) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.setCols(this@Pane, n) }; return true }
    }).apply { isQuickScaleEnabled = false }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val can = seek == null && !home && path != TWINS && !inRoom && !Sets.isApps(path)
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2 && can && !pinching && rub == null) { pinching = true; parent?.requestDisallowInterceptTouchEvent(true); val x = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(x); x.recycle(); holding.stop() }
        if (can || pinching) pinch.onTouchEvent(e)
        if (pinching) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) pinching = false; return true }
        return super.dispatchTouchEvent(e)
    }
    override fun shouldDelayChildPressedState() = false

    // ---- Keeping up with the disk -------------------------------------------------------------------------------------------------------------------------------------

    private fun observer(of: String, then: () -> Unit): FileObserver { val soon = Runnable(then); return object : FileObserver(File(of), CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE) { override fun onEvent(e: Int, name: String?) { if (name == null || name.startsWith(Hands.PART) || name.startsWith(Hands.ASIDE)) return; Reader.main.removeCallbacks(soon); Reader.main.postDelayed(soon, 350) } }.also { runCatching { it.startWatching() } } }
    private fun watchIt() { watch?.stopWatching(); watch = null; if (real) watch = observer(path) { load(null); Phone.soon() } }
    fun rest() { watch?.stopWatching(); keys(false) }
    fun wake() { watchIt(); reload() }

    /** A sideways finger here belongs to the files, not to the two panels: they're being chosen. In the screen's own measure. */
    fun slides(x: Float, y: Float): Boolean { if (inRoom) return den.slides(x, y); if (bare || !host.choosing(this)) return false; val a = IntArray(2); grid.getLocationOnScreen(a); return y > a[1] && cellAt(x - a[0], y - a[1]) != null }

    fun strips() = (0 until grid.childCount).mapNotNull { grid.getChildAt(it) as? Strip }
    fun cells() = strips().flatMap { it.cells }
    /** In the list's own measure. */
    fun cellAt(x: Float, y: Float): Cell? { val s = strips().firstOrNull { y >= it.top && y < it.bottom } ?: return null; return s.cells.firstOrNull { x >= s.left + it.left && x < s.left + it.right && y < s.top + it.bottom } }
    fun bring(path: String) { val i = items.indexOfFirst { it.path == path }; if (i < 0) return; val n = lines.indexOfFirst { l -> !l.l.heads && l.l.slots.any { it.item == i } }; if (n >= 0 && (tops[n] < rolledBy() || tops[n + 1] > rolledBy() + room())) grid.setSelectionFromTop(n, headTall()) }
    /** Where the list can be seen, for what is carried over it. */
    val listBox get() = Rect(grid.left, listTop, grid.right, dockTop)
    fun overBin(x: Float, y: Float) = dock.called && x >= dock.left && x < dock.right && y > dock.top - 10 * d

    companion object { const val START = "start:"; const val BIN = "bin:"; const val TWINS = Sets.COPIES }
}
