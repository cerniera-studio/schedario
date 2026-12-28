package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.FileObserver
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.rounded
import com.cerniera.kit.text
import java.io.File
import kotlin.math.abs
import kotlin.math.log2

/**
 * One panel, in three depths: Home, the drawer pulled up ([Deck]), and what one pack holds. Pushing the foot back
 * up, or Back, goes the other way. Each panel has its own place, its own order for each folder, its own search
 * and its own choice of files.
 */
class Pane(ctx: Context, val side: Int, private val host: Host) : FrameLayout(ctx), Deck.Calls {
    interface Host {
        val front: Front
        val hidden: Boolean
        fun chosen(p: Pane): Set<String>
        fun look(p: Pane, path: String): Look
        fun setCols(p: Pane, n: Int)
        fun opened(p: Pane, i: Item)
        fun seen(p: Pane, i: Item)
        fun swapped(copy: Item)
        fun held(p: Pane, i: Item, x: Float, y: Float)
        fun choose(p: Pane, i: Item)
        /** Everything under one heading. */
        fun together(p: Pane, l: List<Item>)
        fun changed(p: Pane)
        fun need()
        fun sort(p: Pane)
        fun make(p: Pane)
        fun settings(p: Pane)
        fun up(p: Pane)
        fun headAct(p: Pane)
        /** Usage access is needed before apps can be weighed. */
        fun allow()
        fun to(side: Int)
    }

    private val d = resources.displayMetrics.density
    var path = Reader.HOME.path; private set
    val home get() = path == Reader.HOME.path
    /** A folder on the disk, where things can be put. */
    val real get() = path.startsWith("/")
    /** 0 Home, 1 the drawer pulled up, 2 inside something. */
    val depth get() = if (!home) 2 else if (deck.isSpread) 1 else 0
    var items: List<Item> = emptyList(); private set
    private var twins: List<Pair<Item, Item>> = emptyList()
    var look = Look(); private set
    var shut = false; private set
    var loaded = false; private set
    /** What is being looked for, or null when nothing is. */
    var seek: String? = null; private set
    private val places = HashMap<String, Int>()
    private var watch: FileObserver? = null; private var watchHome: FileObserver? = null
    private var turn = 0; private var turnHome = 0
    private var cols = 1

    val deck = Deck(ctx, side, this)

    // ---- The list ------------------------------------------------------------------------------------------

    /** The hold is timed here, not by the list, which forgets it when it is refreshed under the finger. */
    private var touched: String? = null; private var hx = 0f; private var hy = 0f; private var finger = false
    private val holding = Hold(this) { val was = touched ?: return@Hold; cellAt(hx, hy)?.item?.takeIf { it.path == was }?.let { touched = null; host.held(this, it, hx + fold.left, hy + fold.top) } }
    private inner class Grid(c: Context) : ListView(c) {
        private val slop = ViewConfiguration.get(c).scaledTouchSlop
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { finger = true; hx = e.x; hy = e.y; touched = cellAt(hx, hy)?.item?.path; holding.stop(); if (touched != null && way() != Cell.Way.TWIN && !Sets.isApps(path)) holding.start() }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.x - hx, e.y - hy) > slop) holding.stop()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { finger = false; holding.stop() }
                else -> holding.stop()
            }
            return super.dispatchTouchEvent(e)
        }
    }
    val grid: ListView = Grid(ctx).apply {
        id = if (side == 0) R.id.pane_left else R.id.pane_right; divider = null; dividerHeight = 0; itemsCanFocus = true; isScrollingCacheEnabled = false
        clipToPadding = false; clipChildren = false; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; selector = android.graphics.drawable.ColorDrawable(0); isVerticalFadingEdgeEnabled = false
    }
    private val empty = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = GONE; setPadding(ctx.px(22), ctx.px(26), ctx.px(22), 0) }
    private val emptyBig = ctx.text("", 30f, Kit.INK, displayFace = true); private val emptySay = ctx.text("", 16.5f, Kit.MUTED).apply { setPadding(0, ctx.px(8), 0, 0) }
    private val stick = Heading(ctx).apply { visibility = INVISIBLE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val rail = Rail(ctx, object : Rail.Calls {
        override fun range() = (room() - context.px(64)).toFloat().coerceAtLeast(0f)
        override fun to(share: Float) = rollTo((share * most()).toInt())
        override fun says(): String { val y = rolledBy() + (if (most() > 0) rolledBy().toFloat() / most() else 0f) * room(); val i = lines.getOrNull(tops.indexOfLast { it <= y }.coerceAtLeast(0))?.slots?.firstOrNull() ?: return ""; return groups?.getOrNull(i.group)?.name ?: items.getOrNull(i.item)?.let { if (path == BIN) Words.day(it.date) else Guide.name(it, look.by, java.time.LocalDate.now()) } ?: "" }
    })
    private val fold = FrameLayout(ctx)
    private var named = false; private var heavy = 1L
    var groups: List<Guide.Group>? = null; private set
    private var lines: List<Guide.Line> = emptyList(); private var tops = IntArray(1); private var across1 = 1

    private val adapter = object : BaseAdapter() {
        override fun getCount() = lines.size
        override fun getItem(n: Int): Any = lines[n]
        override fun getItemId(n: Int) = n.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(n: Int) = if (lines[n].heads) 1 else 0
        override fun getView(n: Int, old: View?, parent: ViewGroup): View {
            val l = lines[n]; val s = old as? Strip ?: Strip(context)
            if (l.heads) s.set(l, across1, gapX(), headTall(), context.px(if (way() == Cell.Way.TILE) 8 else 0), { Heading(context).also { h -> h.setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); groups?.getOrNull(h.group)?.let { host.together(this@Pane, it.items) } } } }) { v, k -> head(v as Heading, k.group, k.wide) }
            else s.set(l, across1, gapX(), tall(), gapY(), { Cell(context).also { c -> c.isClickable = true; c.isFocusable = true; c.setOnClickListener { tapped(c) }; c.setOnLongClickListener { if (!finger && path != TWINS && !Sets.isApps(path)) c.item?.let { host.choose(this@Pane, it) }; true } } }) { v, k -> cell(v as Cell, k.item) }
            return s
        }
    }
    private fun head(h: Heading, g: Int, wide: Int) { val q = groups?.getOrNull(g) ?: return; h.show(g, q.name, "${Words.count(q.items.size, "item")}, ${Words.size(q.items.sumOf { it.size })}", if (way() == Cell.Way.TILE && wide == across1) context.px(22).toFloat() else 0f) }
    private fun cell(c: Cell, n: Int) {
        if (path == TWINS && seek == null) { val (k, t) = twins.getOrNull(n) ?: return; c.show(t, Cell.Way.TWIN, host.front, false, 0f, false, k); c.chosen = false }
        else { val i = items.getOrNull(n) ?: return; c.show(i, way(), host.front, named, if (i.dir) Hang.weight(i.size, heavy) else 0f, seek != null || Sets.has(path)); c.chosen = i.path in host.chosen(this) }
    }
    private fun tapped(c: Cell) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); val i = c.item ?: return; if (way() == Cell.Way.TWIN) host.swapped(i) else host.opened(this, i) }

    fun way() = if (seek != null) Cell.Way.ROW else if (path == TWINS) Cell.Way.TWIN else if (cols <= 1) Cell.Way.ROW else Cell.Way.TILE
    /** How many across it is now, for the pinch and the sort sheet. */
    val across get() = if (home && seek == null) 1 else cols
    private fun inner() = (grid.width - grid.paddingLeft - grid.paddingRight).coerceAtLeast(1)
    private fun gapX() = context.px(if (way() == Cell.Way.TILE) (if (named) 10 else 4) else if (across1 > 1) 26 else 0)
    private fun gapY() = context.px(if (way() == Cell.Way.TILE) (if (named) 6 else 4) else 0)
    private fun headTall() = maxOf(context.px(48), (context.sp(15.5f) * 1.35f).toInt() + context.px(28))
    private fun tall(): Int = when (way()) {
        Cell.Way.ROW -> context.px(68).coerceAtLeast((context.sp(17f) + context.sp(14f)).toInt() + context.px(26))
        Cell.Way.TWIN -> context.px(76).coerceAtLeast((context.sp(15f) + context.sp(13.5f)).toInt() + context.px(30))
        Cell.Way.TILE -> { val w = (inner() - gapX() * (across1 - 1)) / across1; w + if (named) context.px(9) + (context.sp(Cell.letters(w / d)) * 1.36f * Cell.LINES).toInt() else 0 }
    }
    /** The page is set: which files, under which headings, how many across. */
    private fun fit() {
        if (grid.width == 0) return
        named = !Look.pictured(items); heavy = maxOf(1L, items.filter { it.dir }.maxOfOrNull { it.size } ?: 1L); cols = if (seek != null || path == TWINS || Sets.isApps(path)) 1 else Look.cols(look, items)
        // A list across a very wide panel is two, side by side, rather than one with a gulf in it
        across1 = if (way() != Cell.Way.TILE) (if (inner() / d > 680) 2 else 1) else cols
        val n = if (path == TWINS && seek == null) twins.size else items.size; lines = Guide.lines(n, if (seek == null) groups else null, across1, way() == Cell.Way.TILE, if (inner() / across1 / d < 84) 2 else 1)
        val a = tall() + gapY(); val b = headTall() + context.px(if (way() == Cell.Way.TILE) 8 else 0); tops = IntArray(lines.size + 1); lines.forEachIndexed { i, l -> tops[i + 1] = tops[i] + if (l.heads) b else a }
        adapter.notifyDataSetChanged(); rolled()
    }
    /** In order, and grouped. What's on the page and what the viewer swipes through are this one list. */
    private fun arranged(all: List<Item>): List<Item> { groups = if (seek != null || path == TWINS || Sets.isApps(path)) null else Guide.of(all, look); return groups?.flatMap { it.items } ?: Order.sort(all, look) }

    // ---- How far down it is ------------------------------------------------------------------------------------------

    private fun room() = grid.height - grid.paddingTop - grid.paddingBottom
    private fun most() = maxOf(0, tops.last() - room())
    private fun rolledBy(): Int { val v = grid.getChildAt(0) ?: return 0; return (tops.getOrElse(grid.firstVisiblePosition) { 0 } + grid.paddingTop - v.top).coerceIn(0, maxOf(0, most())) }
    private fun rollTo(y: Int) { val n = tops.indexOfLast { it <= y }.coerceIn(0, maxOf(0, lines.size - 1)); grid.setSelectionFromTop(n, tops[n] - y) }
    private fun rolled() {
        val m = most(); val on = m > 60 * d && op >= 1f && lines.isNotEmpty(); rail.visibility = if (on || rail.busy) VISIBLE else INVISIBLE; if (on) rail.at(rolledBy().toFloat() / m)
        val side = context.px(22); val right = if (m > 60 * d && way() != Cell.Way.TILE) context.px(34) else side; if (grid.paddingRight != right) post { grid.setPadding(side, grid.paddingTop, right, grid.paddingBottom) }
        // In a list, the heading being read stays at the top until the next one pushes it off
        val g = groups; val y = rolledBy(); val n = grid.firstVisiblePosition; val now = lines.getOrNull(n)
        if (g == null || seek != null || way() != Cell.Way.ROW || now == null || y <= 0 || across1 > 1) { stick.visibility = INVISIBLE; return }
        var k = n; while (k > 0 && !lines[k].heads) k--; if (!lines[k].heads) { stick.visibility = INVISIBLE; return }; head(stick, lines[k].slots[0].group, 1)
        var next = n + 1; while (next < lines.size && !lines[next].heads) next++; val until = if (next < lines.size) tops[next] - y else Int.MAX_VALUE; stick.translationY = minOf(0, until - headTall()).toFloat(); stick.visibility = VISIBLE
    }

    // ---- What's written round it ----------------------------------------------------------------------------------

    private fun sortKey() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = context.px(48); isClickable = true; isFocusable = true
        addView(context.text("", 15f, Kit.MUTED).apply { tag = "n"; isSingleLine = true }); addView(context.text("", 15f, Kit.CHAMPAGNE, 500).apply { tag = "by"; setPadding(context.px(5), 0, context.px(3), 0); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(-2, -2).apply { weight = 0f }); addView(MarkView(context, Mark.DOWN, "", false, Kit.CHAMPAGNE) {}.apply { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; scaleX = .62f; scaleY = .62f }, LinearLayout.LayoutParams(context.px(20), context.px(24)))
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.sort(this@Pane) }
    }
    private class Head(c: Context) : LinearLayout(c) { init { orientation = VERTICAL; gravity = Gravity.START } }
    private val start = Home(ctx, { go(it) }, { host.seen(this, it) }) { cut(Deck.Cut.CLEAR); pull(true) }
    /** The drawer's own words on Home: how many are in it, and the way up. */
    private val cap = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL; isClickable = true; isFocusable = true; addView(ctx.text("", 15.5f, Kit.INK, 500).apply { tag = "n"; isSingleLine = true }); addView(ctx.text("your files to scale", 15f, Kit.MUTED).apply { tag = "say"; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(ctx.px(9), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(MarkView(ctx, Mark.DOWN, "", false, Kit.CHAMPAGNE) {}.apply { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; rotation = 180f; scaleX = .8f; scaleY = .8f }, LinearLayout.LayoutParams(ctx.px(26), ctx.px(26))); setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); pull(true) }
    }

    private val cuts = Deck.Cut.entries.map { k -> ctx.text(k.word, 25f, Kit.MUTED, displayFace = true).apply { isSingleLine = true; includeFontPadding = false; gravity = Gravity.BOTTOM; minHeight = ctx.px(48); minWidth = ctx.px(48); setPadding(0, 0, 0, ctx.px(3)); isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); cut(k) } } }
    private val cutRow = LinearLayout(ctx).apply { gravity = Gravity.BOTTOM; isBaselineAligned = false; cuts.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = ctx.px(18) }) } }
    private val deckSort = sortKey(); private val deckSay = ctx.text("", 15f, Kit.MUTED).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = ctx.px(48); visibility = GONE }
    private val deckHead = Head(ctx).apply { addView(cutRow, LinearLayout.LayoutParams(-1, -2)); addView(deckSort); addView(deckSay) }

    private val title = ctx.text("", 38f, Kit.INK, displayFace = true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; isAccessibilityHeading = true }
    private val foldSort = sortKey(); private val foldSay = ctx.text("", 15f, Kit.MUTED).apply { visibility = GONE; setPadding(0, ctx.px(4), 0, ctx.px(8)) }
    private val foldAct = ctx.text("", 15.5f, Kit.GROUND, 500).apply { visibility = GONE; gravity = Gravity.CENTER; setPadding(ctx.px(20), 0, ctx.px(20), 0); minHeight = ctx.px(48); isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.headAct(this@Pane) } }
    private val foldHead = Head(ctx).apply { addView(title); addView(foldSort); addView(foldSay); addView(foldAct, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ctx.px(8) }) }

    private val asks = EditText(ctx).apply {
        background = null; isSingleLine = true; textSize = 20f; hint = "Search the phone"; typeface = Kit.sans(ctx, 400); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI; setPadding(ctx.px(6), 0, 0, 0); minHeight = ctx.px(52)
        addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun afterTextChanged(s: Editable?) { if (seek != null && seek != s.toString()) { seek = s.toString(); removeCallbacks(looking); postDelayed(looking, 90) } } })
        setOnEditorActionListener { _, _, _ -> keys(false); true }
    }
    private val asked = ctx.text("", 15f, Kit.MUTED).apply { setPadding(0, ctx.px(8), 0, ctx.px(4)) }
    private val findRow = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; addView(MarkView(ctx, Mark.FIND, "") {}.apply { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(ctx.px(28), ctx.px(28))); addView(asks, LinearLayout.LayoutParams(0, -2, 1f)) }
    private val rule = View(ctx)
    private val findHead = Head(ctx).apply { visibility = INVISIBLE; addView(findRow, LinearLayout.LayoutParams(-1, -2)); addView(rule, LinearLayout.LayoutParams(-1, ctx.px(1.5f))); addView(asked) }

    /** The material in use, as a small card: how it works, the finish and the light. */
    private val gear = object : View(ctx) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { isClickable = true; isFocusable = true; contentDescription = "How it works, finish and light"; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.settings(this@Pane) } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun onDraw(c: Canvas) {
            val x = width / 2f; val y = height / 2f; val f = host.front; val k = 12 * d; p.color = -1; p.shader = android.graphics.LinearGradient(0f, y - k, 0f, y + k, f.top, f.low, android.graphics.Shader.TileMode.CLAMP); p.style = Paint.Style.FILL; c.drawRect(x - k, y - k, x + k, y + k, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = Kit.CHAMPAGNE; c.drawRect(x - k, y - k, x + k, y + k, p)
        }
    }

    // ---- The foot ---------------------------------------------------------------------------------------------------

    private val back = MarkView(ctx, Mark.BACK, "Back") { host.up(this) }
    private val find = MarkView(ctx, Mark.FIND, "Search") { if (seek != null) endFind() else find() }
    private val plus = MarkView(ctx, Mark.PLUS, "New folder or file", true) { host.make(this) }
    val pair = Duo(ctx)
    private val foot = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; addView(back, LinearLayout.LayoutParams(ctx.px(52), ctx.px(52))); addView(pair, LinearLayout.LayoutParams(0, ctx.px(52), 1f)); addView(find, LinearLayout.LayoutParams(ctx.px(52), ctx.px(52))); addView(plus, LinearLayout.LayoutParams(ctx.px(52), ctx.px(52)).apply { marginStart = ctx.px(4) }) }
    /** In the foot's place while anything is chosen. */
    val bar = FrameLayout(ctx).apply { visibility = GONE; clipChildren = false }
    val tray = Tray(ctx) { go(BIN) }

    /** On the cover, the two panels by name, and which one this is. */
    inner class Duo(c: Context) : FrameLayout(c) {
        val names = List(2) { i -> c.text("", 15.5f, Kit.INK, 500).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP); setPadding(c.px(2), 0, c.px(2), 0); isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.to(i) } } }
        private val row = LinearLayout(c).apply { names.forEach { addView(it, LinearLayout.LayoutParams(0, -1, 1f)) } }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var q = 0f; var ink = Kit.INK; var mark = Kit.CHAMPAGNE
        init { setWillNotDraw(false); addView(row, LayoutParams(-1, -1)) }
        /** [k]: 0 the right panel, 1 the left, and everywhere between as the finger goes. */
        fun at(k: Float) { q = k; names[0].alpha = .5f + .5f * k; names[1].alpha = 1f - .5f * k; invalidate() }
        /** With no room for two, only the panel that can be gone to. */
        private var lone = false
        fun slim(yes: Boolean) { if (lone == yes) return; lone = yes; names[side].visibility = if (yes) GONE else VISIBLE; invalidate() }
        fun show(on: Boolean) { row.visibility = if (on) VISIBLE else INVISIBLE; invalidate() }
        fun tell(l: String, r: String, now: Int) = listOf(l, r).forEachIndexed { i, t -> names[i].text = t; names[i].isSelected = i == now; names[i].contentDescription = "$t, ${if (i == 0) "left" else "right"} panel${if (i == now) ", showing" else ""}" }
        fun colour(a: Int, b: Int) { ink = a; mark = b; names.forEach { it.setTextColor(a) }; invalidate() }
        override fun onDraw(c: Canvas) { if (row.visibility != VISIBLE || lone) return; val h = width / 2f; val x = (1 - q) * h + h / 2; val r = minOf(h * .19f, 22 * d); p.color = mark; c.drawRoundRect(x - r, height - 9 * d, x + r, height - 7 * d, d, d, p) }
    }

    init {
        clipChildren = true; setBackgroundColor(Kit.GROUND)
        empty.addView(emptyBig); empty.addView(emptySay); grid.adapter = adapter
        fold.visibility = INVISIBLE; fold.addView(grid, LayoutParams(-1, -1)); fold.addView(stick, LayoutParams(-1, -2)); fold.addView(empty, LayoutParams(-1, -2)); fold.addView(rail, LayoutParams(ctx.px(230), ctx.px(64), Gravity.TOP or Gravity.END))
        listOf(deck, start, cap, fold, deckHead, foldHead, findHead, gear, foot, tray, bar).forEach { addView(it) }
        dress()
        grid.setOnScrollListener(object : AbsListView.OnScrollListener { override fun onScrollStateChanged(v: AbsListView?, s: Int) {}; override fun onScroll(v: AbsListView?, a: Int, b: Int, c: Int) { if (width > 0) rolled() } })
    }

    /** Day or night, or another finish: everything takes its colour again. */
    fun dress() {
        setBackgroundColor(Kit.GROUND); deck.front = host.front; deck.recolour(); start.dress(); tray.invalidate(); stick.invalidate(); rail.invalidate()
        listOf(title, emptyBig, cap.findViewWithTag<TextView>("n")).forEach { it.setTextColor(Kit.INK) }; listOf(asked, emptySay, foldSay, deckSay, cap.findViewWithTag<TextView>("say")).forEach { it.setTextColor(Kit.MUTED) }; (cap.getChildAt(2) as MarkView).tint = Kit.CHAMPAGNE
        listOf(deckSort, foldSort).forEach { s -> s.findViewWithTag<TextView>("n").setTextColor(Kit.MUTED); s.findViewWithTag<TextView>("by").setTextColor(Kit.CHAMPAGNE); (s.getChildAt(2) as MarkView).tint = Kit.CHAMPAGNE }
        foldAct.setTextColor(Kit.GROUND); asks.setTextColor(Kit.INK); asks.setHintTextColor(Kit.MUTED); rule.setBackgroundColor(Kit.CHAMPAGNE); tint(); gear.invalidate(); adapter.notifyDataSetChanged(); if (width > 0) tellHead()
    }
    private var tinted = -1
    private fun tint() {
        val o = if (op > .55f || seek != null) 1 else 0; val f = host.front; val onSkin = o == 1 && !aside
        val ink = if (onSkin) f.ink else Kit.INK; val mark = if (onSkin) f.mark else Kit.CHAMPAGNE; back.tint = ink; find.tint = ink; plus.tint = mark; pair.colour(ink, mark); tinted = o
    }

    // ---- Laying it out --------------------------------------------------------------------------------------------------

    /** Room kept clear at each edge: the phone's own bars, or nothing where the panel meets the crease. */
    private var edge = Rect(); private var one = true; private var stacked = false; private var ime = 0
    /** A short, wide panel keeps its words and buttons in a column of their own beside the packs. */
    var aside = false; private set
    private var foldTop = 0; private var findTop = 0; private var column = 0; private var footLine = 0; private var top0 = 0; private var capTop = 0
    /** Too narrow for the three cuts beside the finish: they stand on the line below it. */
    private var under = false
    var footH = 0; private set

    fun arrange(e: Rect, cover: Boolean, stack: Boolean, keyboard: Int) { if (edge != e || one != cover || stacked != stack || ime != keyboard) { edge = Rect(e); one = cover; stacked = stack; ime = keyboard; requestLayout() } }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h); if (w == 0 || h == 0) return
        val inH = h - edge.top - edge.bottom; val inW = w - edge.left - edge.right
        aside = inH < 500 * d && inW >= 480 * d; column = if (aside) minOf(ctx(400), (inW * (if (inW < 600 * d) .47f else .4f)).toInt()) else 0
        fun View.at(a: Int, b: Int, exact: Boolean = true) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.EXACTLY), if (exact) MeasureSpec.makeMeasureSpec(maxOf(0, b), MeasureSpec.EXACTLY) else MeasureSpec.UNSPECIFIED)
        val hw = if (aside) column - ctx(34) else inW - ctx(44); val gearRoom = if (gear.visibility == VISIBLE) ctx(48) else 0; val low = inH < 560 * d
        footLine = h - edge.bottom - ctx(88); top0 = edge.top + ctx(if (aside || low) 8 else 14); val trayTop = footLine - ctx(if (aside) 48 else 52)
        // Home fits itself round the drawer, which keeps at least enough height to be read
        val capH = maxOf(ctx(48), (context.sp(15.5f) * 1.4f + ctx(16)).toInt()); start.fit(hw, trayTop - ctx(8) - top0, if (aside) 0 else capH + ctx(100), aside, gearRoom)
        capTop = if (aside) edge.top + ctx(4) else top0 + start.measuredHeight + ctx(4); cap.at(if (aside) inW - column - ctx(44) else hw, capH)
        title.textSize = if (low && !aside) 30f else 38f; (title.layoutParams as LinearLayout.LayoutParams).rightMargin = gearRoom; under = gearRoom > 0 && aside && hw - gearRoom < ctx(215); letters(if (under) hw else hw - gearRoom)
        deckHead.at(hw, 0, false); foldHead.at(hw, 0, false); findHead.at(hw, 0, false); gear.at(ctx(48), ctx(48))
        val deckTop = if (aside) edge.top + ctx(10) else top0 + deckHead.measuredHeight + ctx(2); foldTop = if (aside) edge.top + ctx(4) else top0 + foldHead.measuredHeight; findTop = if (aside) edge.top + ctx(4) else top0 + findHead.measuredHeight + ctx(2)
        pair.slim((if (aside) column - ctx(20) else inW - ctx(24)) - ctx(160) < ctx(170)); foot.at(if (aside) column - ctx(20) else inW - ctx(24), ctx(56)); pair.show(one); tray.at(hw, ctx(48))
        val bw = if (aside) column - ctx(2) else minOf(inW - ctx(18), ctx(560)); bar.measure(MeasureSpec.makeMeasureSpec(bw, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED); footH = if (bar.visibility == VISIBLE) bar.measuredHeight else ctx(56)
        // The packs run to the crease, and stop short of the outer edge
        val inset = ctx(22).toFloat(); val l = edge.left + column + (if (aside) 0f else if (side == 0 && !stacked) inset else 0f); val r = w - edge.right - (if (side == 1 && !stacked || aside && one) inset else 0f)
        val lift = if (bar.visibility == VISIBLE && !aside) maxOf(0, bar.measuredHeight + ctx(20) - ctx(148)) else 0
        deck.room(l, r, maxOf(l + (if (aside) inset else 0f), edge.left + column + inset), minOf(r, w - edge.right - inset), deckTop.toFloat(), (if (aside) h - edge.bottom - ctx(10) else trayTop - ctx(8) - lift).toFloat(), (capTop + capH).toFloat(), (if (seek != null) findTop else foldTop).toFloat(), if (aside) h.toFloat() else footLine.toFloat(), aside)
        deck.at(w, h); val ft = if (seek != null) findTop else foldTop
        // Settled here, before the list is measured: done while laying out, Android drops the next request
        val clear = if (aside) maxOf(ime + ctx(12), edge.bottom + ctx(14)) else maxOf(ctx(14), ime - (h - footLine) + ctx(12), if (bar.visibility == VISIBLE) bar.measuredHeight + ctx(24) - ctx(88) else 0)
        if (grid.paddingBottom != clear || grid.paddingLeft != ctx(22)) grid.setPadding(ctx(22), 0, maxOf(ctx(22), grid.paddingRight), clear)
        stick.setPadding(0, 0, 0, 0); (stick.layoutParams as LayoutParams).let { it.leftMargin = ctx(22); it.rightMargin = ctx(34); it.height = headTall() }
        fold.at(inW - column, (if (aside) h else footLine) - ft)
    }
    /** The three ways to cut the drawer, as large as fits on one line. */
    private fun letters(room: Int) {
        var k = 1f
        while (true) {
            cuts.forEachIndexed { i, v -> v.textSize = (if (i == deck.cut.ordinal) 34f else 25f) * k; if (i > 0) (v.layoutParams as LinearLayout.LayoutParams).marginStart = ctx(if (k < .9f) 12 else 18) }
            // Asked of the words themselves, as they'll be set, rather than reckoned
            cutRow.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED); if (cutRow.measuredWidth + ctx(2) <= room || k < .5f) break; k -= .04f
        }
        val deep = cuts.maxOf { it.paint.fontMetrics.descent }; cuts.forEach { it.setPadding(0, 0, 0, ctx(3) + Math.round(deep - it.paint.fontMetrics.descent)); it.requestLayout() }
    }
    private fun ctx(v: Number) = context.px(v)

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t; fun View.put(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        deck.put(0, 0); val x = edge.left + ctx(22)
        start.put(x, top0); deckHead.put(x, top0 + if (under) ctx(36) else 0); foldHead.put(x, top0); findHead.put(x, top0); cap.put(if (aside) edge.left + column + ctx(22) else x, capTop); gear.put(if (aside) edge.left + column - ctx(50) else w - edge.right - ctx(12) - gear.measuredWidth, top0 - ctx(2))
        fold.put(edge.left + column, if (seek != null) findTop else foldTop); tray.put(x, footLine - ctx(if (aside) 48 else 52))
        foot.put(edge.left + ctx(if (aside) 10 else 12), h - edge.bottom - ctx(12) - foot.measuredHeight)
        bar.put(if (aside) edge.left + ctx(6) else edge.left + (w - edge.left - edge.right - bar.measuredWidth) / 2, h - edge.bottom - ctx(10) - bar.measuredHeight)
        if (moving == 0 && !held) shape()
        // Only when the room itself has changed: setting the list again asks for another layout
        val k = "${grid.width}|${grid.paddingRight}|${resources.configuration.fontScale}"; if (k != fitted) { fitted = k; post { fit() } } else post { rolled() }
    }
    private var fitted = ""
    fun withFoot(on: Boolean) { foot.visibility = if (on) VISIBLE else INVISIBLE }
    fun withGear(on: Boolean) { val v = if (on) VISIBLE else GONE; if (gear.visibility != v) { gear.visibility = v; requestLayout() } }
    /** The menu steps aside while what it's for is being carried, and is back if that goes nowhere. */
    fun hush(yes: Boolean) { if (bar.visibility == VISIBLE) bar.animate().alpha(if (yes) 0f else 1f).setDuration(140).start(); called = yes; shape() }
    /** Something is being carried, so the bin comes up in whichever place this is. */
    var called = false; set(v) { if (field != v) { field = v; tray.called = v; shape() } }

    // ---- Opening and shutting --------------------------------------------------------------------------------------------------
    //
    // op runs 0, a pack among the others, to 1, parted from them with its edge as the foot of the panel. A finger
    // moves it directly; a spring finishes it.

    private var op = 0f; private var opV = 0f; private var goal = 0f; private var moving = 0; private var held = false; private var top: String? = null
    private fun topOf(p: String) = if (!p.startsWith("/")) p else p.removePrefix(Reader.HOME.path + "/").substringBefore('/').let { Reader.HOME.path + "/" + it }
    private fun still() = !android.animation.ValueAnimator.areAnimatorsEnabled() || width == 0

    private fun send(to: Float, v: Float = 0f) { goal = to; opV = v; moving = 1; held = false; if (still()) { op = to; land() } else host.need(); post { host.need() } }
    private fun land() {
        moving = 0; opV = 0f; op = goal
        if (op <= 0f) { top = null; items = emptyList(); twins = emptyList(); groups = null; loaded = false; fit(); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        shape(); tint(); tellHead(); rolled(); host.changed(this); host.need()
    }

    /** Pulls the drawer up from Home, or pushes it shut. */
    fun pull(up: Boolean, slowly: Boolean = true) { if (!up && deck.cut == Deck.Cut.CLEAR) cut(Deck.Cut.FOLDERS); deck.spread(up, 0f, slowly); if (up && deck.cut == Deck.Cut.CLEAR) Phone.apps(); shape(); tellHead(); host.changed(this) }
    override fun spread(on: Boolean) { tellHead(); host.changed(this) }
    /** The same cards, dealt another way. */
    fun cut(c: Deck.Cut) { if (c == deck.cut) return; stand(c); if (c == Deck.Cut.CLEAR) Phone.apps(); tellHead(); requestLayout(); host.changed(this) }

    /** Everything set for where the drawer and the open pack are now. */
    private fun shape() {
        if (width == 0) return
        val h = deck.h.coerceIn(0f, 1f); val o = op.coerceIn(0f, 1.03f); val at = seek != null; fun View.see(a: Float) { alpha = a.coerceIn(0f, 1f); val v = if (a > .02f && !at) VISIBLE else INVISIBLE; if (visibility != v) visibility = v }
        start.see(if (o > .02f) 0f else 1 - h * 2.4f); start.translationY = -h * 40 * d; cap.see(if (o > .02f) 0f else 1 - h * 3); deckHead.see(minOf((h * 2 - 1), 1 - o * 2)); foldHead.see(o * 2 - 1); findHead.visibility = if (at) VISIBLE else INVISIBLE
        fold.visibility = if (o > 0f || at) VISIBLE else INVISIBLE; if ((if (o > .55f || at) 1 else 0) != tinted) tint()
        deck.op = op; deck.open = top; deck.seeking = at; deck.reach(); deck.invalidate()
        tray.show(!at && (o < .3f || called && path != BIN), width > 0)
        if (o >= 1f && moving == 0 && !held || at) { fold.clipBounds = null; fold.alpha = 1f } else if (o > 0f) { val y = fold.top; fold.clipBounds = Rect(0, maxOf(0, deck.gapTop.toInt() - y), fold.width, maxOf(0, deck.gapEnd.toInt() - y)); fold.alpha = (o * 3.5f).coerceIn(0f, 1f) }
    }

    /** Light along the line of whatever has just taken something. */
    fun took(row: String) { if (row == BIN) tray.take() else deck.glow(topOf(row)); host.need() }

    /** One small step of time. True while anything here is still moving. */
    fun step(dt: Float): Boolean {
        var live = deck.step(dt); if (deck.moving) live = true
        if (moving == 1 && !held) { opV += ((goal - op) * 289f - opV * 34f) * dt; op += opV * dt; live = true; if (abs(goal - op) < .002f && abs(opV) < .06f || goal == 0f && op <= 0f) land() }
        return live
    }
    private var wasMoving = false
    fun paint() { val m = moving == 1 || held || deck.moving; if (m || wasMoving) shape() else deck.invalidate(); if (wasMoving && !m) { tellHead(); deck.reach() }; wasMoving = m }

    // ---- What the packs ask -----------------------------------------------------------------------------------------------------------

    override fun need() = host.need()
    override fun tapped(r: Deck.Row) {
        if (r.ask != null) { host.allow(); return }
        if (host.chosen(this).isNotEmpty() && (r.sort == Deck.Sort.FOLDER || r.sort == Deck.Sort.FILE)) { host.choose(this, r.item); return }
        if (r.sort == Deck.Sort.FILE) host.opened(this, r.item) else go(r.path)
    }
    override fun held(r: Deck.Row, x: Float, y: Float) = host.held(this, r.item, x, y)
    override fun choose(r: Deck.Row) = host.choose(this, r.item)

    // ---- Going to a folder ----------------------------------------------------------------------------------------------------------------

    /** Goes to a folder, a type, what could go, the bin or the copies; to the phone itself, back to the drawer. */
    fun go(to: String, slowly: Boolean = true) {
        if (seek != null) endFind(false)
        if (to == path && home) { deck.spread(true, 0f, slowly); shape(); tellHead(); host.changed(this); return }; if (to == path && loaded) return
        val was = path; if (!home) places[path] = grid.firstVisiblePosition
        if (to == Reader.HOME.path) { path = to; deck.spread(true, 0f, slowly); if (slowly && op > 0f) send(0f) else { goal = 0f; land() }; watchIt(); host.changed(this); return }
        val c = if (to.startsWith(Sets.TYPES)) Deck.Cut.TYPES else if (to.startsWith(Sets.CLEAR) || to == TWINS) Deck.Cut.CLEAR else if (to == BIN) deck.cut else Deck.Cut.FOLDERS; if (c != deck.cut) stand(c)
        top = topOf(to); enter(to); if (!deck.isSpread) deck.spread(true, 0f, slowly); fold.visibility = VISIBLE
        if (was == Reader.HOME.path || op < 1f || goal < 1f) { if (slowly) send(1f) else { op = 1f; goal = 1f; moving = 0; shape(); tint() } } else shape()
        host.changed(this)
    }

    /** One folder up, back to the drawer, or the drawer shut. */
    fun up(speed: Float = 0f) {
        if (home) { if (deck.isSpread) pull(false); return }
        val was = path; val to = if (!real) Reader.HOME.path else File(path).parent ?: Reader.HOME.path
        if (to == Reader.HOME.path) { places[path] = grid.firstVisiblePosition; path = to; watchIt(); send(0f, speed); host.changed(this) } else { go(to); if (op < 1f) send(1f); post { bring(was) } }
    }

    private fun enter(to: String) { path = to; loaded = false; items = emptyList(); twins = emptyList(); groups = null; empty.visibility = GONE; look = host.look(this, to); fit(); watchIt(); tellHead(); requestLayout(); load(places[to] ?: 0) }

    fun reload() { loadHome(); if (seek != null) looking.run() else if (!home) load(null) }
    /** Gone from here at once, before the phone has been read again: a type, or what was found, is only a list of files. */
    fun without(gone: Set<String>) { if (real && seek == null || items.none { it.path in gone }) return; items = arranged(items.filter { it.path !in gone }); fit(); tellHead() }

    /** Folders wear what they really hold, once the phone has been read. */
    private fun weighed(l: List<Item>) = l.map { i -> if (!i.dir) i else Phone.total(i.path)?.let { i.copy(size = it.size, newest = it.newest) } ?: i.copy(newest = if (Phone.read) 0 else -1) }

    private var wasHome: List<Item> = emptyList()
    private fun loadHome() { val mine = ++turnHome; Reader.folder(context, Reader.HOME.path, host.hidden) { l -> if (mine != turnHome) return@folder; wasHome = l.orEmpty(); stand(deck.cut) } }

    /** What stands in the drawer, cut by folder, by type or by what could go. */
    private fun stand(c: Deck.Cut) {
        val key = when (c) { Deck.Cut.FOLDERS -> Reader.HOME.path; Deck.Cut.TYPES -> Sets.TYPES; Deck.Cut.CLEAR -> Sets.CLEAR }; val k = host.look(this, key).copy(group = false)
        fun lot(id: String, size: Long, files: Int, newest: Long) = Item(id, Sets.names.getValue(id), true, size, newest, count = files, newest = newest)
        val l: List<Item> = when (c) {
            Deck.Cut.FOLDERS -> weighed(wasHome)
            Deck.Cut.TYPES -> Phone.lots.values.filter { it.id.startsWith(Sets.TYPES) && it.files > 0 }.map { lot(it.id, it.size, it.files, it.newest) }
            Deck.Cut.CLEAR -> Phone.lots.values.filter { it.id.startsWith(Sets.CLEAR) && it.files > 0 }.map { lot(it.id, it.size, it.files, it.newest) } + listOfNotNull(Phone.twins.takeIf { it.isNotEmpty() }?.let { t -> lot(TWINS, t.sumOf { g -> g[0].size * (g.size - 1) }, t.sumOf { it.size - 1 }, 0) }) +
                if (Apps.known) listOfNotNull(lot(Sets.CACHE, Apps.cache, Apps.all.size, 0).takeIf { it.size > 0 }, Apps.unused.takeIf { it.isNotEmpty() }?.let { u -> lot(Sets.APPS, u.sumOf { it.size }, u.size, 0) }) else emptyList()
        }
        val rows = Order.sort(l, k, c != Deck.Cut.FOLDERS).map { Deck.Row(it, if (c != Deck.Cut.FOLDERS) Deck.Sort.LOT else if (it.dir) Deck.Sort.FOLDER else Deck.Sort.FILE) } + if (c == Deck.Cut.CLEAR && !Apps.known) listOf(Sets.CACHE, Sets.APPS).map { Deck.Row(lot(it, 0, 0, 0), Deck.Sort.LOT, if (Apps.allowed(context)) "Weighing" else "Allow") } else emptyList()
        deck.show(rows, Deck.Row(Item(BIN, "Bin", true, Phone.binSize, 0, count = Phone.binned.size), Deck.Sort.BIN), c); deck.chosen = host.chosen(this); deck.invalidate()
        for (r in deck.rows) when {
            r.sort == Deck.Sort.FILE -> deck.fill(r, listOf(r.item))
            r.path == TWINS -> deck.fill(r, Phone.twins.flatMap { it.drop(1) }.take(Snap.SHOWN).map { it.item() })
            r.path == Sets.CACHE -> deck.fill(r, Apps.all.sortedByDescending { it.cache }.take(Snap.SHOWN).map { it.item(true) })
            r.path == Sets.APPS -> deck.fill(r, Apps.unused.take(Snap.SHOWN).map { it.item(false) })
            r.sort == Deck.Sort.LOT -> deck.fill(r, Phone.lots[r.path]?.top.orEmpty().map { it.item() })
            else -> { val s = Phone.snap; if (s != null) deck.fill(r, s.newest[r.path].orEmpty().map { it.item() }) else Reader.glimpse(r.item) { f -> deck.rows.firstOrNull { it.path == r.path && it.files.isEmpty() }?.let { deck.fill(it, f) } } }
        }
        deck.bin?.let { b -> deck.fill(b, Phone.binned.take(Snap.SHOWN).map { Item(it.file.path, it.file.name, false, Phone.binWeights[it.id] ?: 0L, it.at) }) }
        tray.tell(); if (start.tell()) requestLayout(); tellHead(); host.need()
    }
    /** The phone has been read again, or a job has changed it. */
    fun heard() { stand(deck.cut); if (seek != null) looking.run() else if (!home && !real) load(null) else if (!home && loaded) { items = arranged(weighed(items)); fit() }; tellHead() }

    private fun load(at: Int?) {
        val mine = ++turn; val of = path
        fun take(l: List<Item>?, sorted: Boolean = false) {
            if (mine != turn || of != path || seek != null) return
            shut = l == null; val first = !loaded; loaded = true
            if (!sorted) { look = host.look(this, of); items = arranged(weighed(l.orEmpty())) } else items = l.orEmpty()
            fit(); if (at != null && at < adapter.count) grid.setSelection(at); nothing(if (of == TWINS) twins.isEmpty() else items.isEmpty())
            if (first && android.animation.ValueAnimator.areAnimatorsEnabled()) { grid.alpha = 0f; grid.animate().alpha(1f).setDuration(160).start() }
            tellHead(); host.changed(this)
        }
        when {
            of == BIN -> take(Phone.binned.map { b -> Item(b.file.path, b.file.name, b.file.isDirectory, Phone.binWeights[b.id] ?: 0L, b.at, from = b.from.path) })
            of == TWINS -> { twins = Phone.twins.flatMap { g -> g.drop(1).map { g[0].item() to it.item() } }; take(emptyList()) }
            of == Sets.CACHE -> take(Apps.all.filter { it.cache > 0 }.map { it.item(true) }); of == Sets.APPS -> take(Apps.unused.map { it.item(false) })
            // Thousands of files, so they're put in order off the main thread
            Sets.has(of) -> { val lot = Phone.lots[of]; val k = host.look(this, of); look = k; if (lot == null || lot.files > 0 && lot.all.isEmpty()) { items = emptyList(); fit(); tellHead() } else Reader.later { val all = lot.all.map { it.item() }; val g = Guide.of(all, k); val l = g?.flatMap { it.items } ?: Order.sort(all, k); Reader.main.post { if (mine == turn && of == path && seek == null) { groups = g; take(l, true) } } } }
            else -> Reader.folder(context, of, host.hidden, ::take)
        }
    }

    private fun nothing(yes: Boolean) {
        empty.visibility = if (yes) VISIBLE else GONE; if (!yes) return
        val (a, b) = when { seek?.isBlank() == true -> "Ask for it plainly" to "A name, or something like \"videos over 1 gb\", \"pdf this week\" or \"pictures today\"."; seek != null -> (if (Phone.read) "Nothing found" else "Still reading the phone") to (if (Phone.read) "Try fewer words, or a part of the name." else "Results come in as soon as it's done.")
            path == BIN -> "The bin is empty" to "What you bin waits here until you empty it."; path == TWINS -> (if (Phone.looking) "Looking for copies" else "No copies") to (if (Phone.looking) "Each file is read and compared, so this can take a few minutes." else "Every file on the phone is the only one of its kind.")
            path == Sets.APPS -> "All in use" to "Every app of yours has been opened in the last month."; Sets.has(path) -> "None left" to "Nothing on the phone fits here now."
            shut -> "Kept closed" to "Android keeps this folder closed to every other app."; else -> "An empty pocket" to "Press + to put something in it." }
        emptyBig.text = a; emptySay.text = b
    }

    /** The order, the headings or the columns changed: the same files, set again. */
    fun again() {
        if (home) { stand(deck.cut); return }; look = host.look(this, path); if (path != TWINS) items = arranged(items); fit(); tellHead(); stand(deck.cut); host.changed(this)
    }
    fun refresh() { deck.chosen = host.chosen(this); cells().forEach { it.chosen = it.item?.path in host.chosen(this) } }
    /** What's chosen isn't left under the menu that has just come up. */
    fun reveal(path: String) = post { val c = cells().firstOrNull { it.item?.path == path } ?: return@post; val s = c.parent as Strip; val under = fold.top + s.top + c.bottom + ctx(8) - bar.top; if (bar.visibility == VISIBLE && under > 0 && !aside) grid.smoothScrollBy(under, 180) }

    // ---- Search ------------------------------------------------------------------------------------------------------------------------------------

    fun find() {
        if (seek != null) return; if (!home) places[path] = grid.firstVisiblePosition
        seek = ""; asks.setText(""); items = emptyList(); twins = emptyList(); groups = null; requestLayout(); looking.run(); find.show(Mark.CLOSE, "Close search"); back.isEnabled = true; tint(); shape(); keys(true); host.changed(this)
    }
    fun endFind(stay: Boolean = true) {
        if (seek == null) return; keys(false); seek = null; host.changed(this); find.show(Mark.FIND, "Search"); items = emptyList(); groups = null; loaded = false; empty.visibility = GONE; requestLayout(); fit()
        if (!home && stay) load(places[path] ?: 0); tint(); shape(); tellHead(); host.changed(this)
    }
    private fun keys(on: Boolean) { val m = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java); if (on) { asks.requestFocus(); asks.postDelayed({ m.showSoftInput(asks, 0) }, 60) } else { m.hideSoftInputFromWindow(windowToken, 0); asks.clearFocus() } }
    private val looking: Runnable = Runnable {
        val q = seek ?: return@Runnable; val s = Phone.snap; val mine = ++turn; val hid = host.hidden
        if (s == null || q.isBlank()) { items = emptyList(); asked.text = ""; asked.visibility = GONE; found = null; fit(); nothing(true); host.changed(this); return@Runnable }
        Reader.later { val w = Seek(q); val all = w.run(s, hid); val by = HashMap<String, Int>(); all.forEach { val t = s.top(it.path); by[t] = (by[t] ?: 0) + 1 }; val l = all.take(400).map { it.item() }; val say = Words.count(all.size, "thing") + (if (w.says.isEmpty()) "" else ", ${w.says}") + if (all.size > 400) ". The newest 400 are shown" else ""
            Reader.main.post { if (mine == turn && seek == q) { items = weighed(l); asked.text = say; asked.visibility = VISIBLE; found = by; loaded = true; fit(); nothing(items.isEmpty()); host.changed(this) } } }
    }
    /** Which folders hold what's being looked for: the other panel lights them. */
    var found: Map<String, Int>? = null; private set
    fun light(h: Map<String, Int>?) { deck.hits = if (deck.cut == Deck.Cut.FOLDERS) h else null }

    // ---- Words ------------------------------------------------------------------------------------------------------------------------------------------

    fun tellHead() {
        val c = deck.cut; val n = deck.rows.size; val many = when (c) { Deck.Cut.FOLDERS -> Words.count(wasHome.count { it.dir }, "folder"); Deck.Cut.TYPES -> Words.count(n, "type"); else -> "" }
        cap.findViewWithTag<TextView>("n").text = many; cap.contentDescription = "$many. Pull the drawer up"
        val hl = host.look(this, if (c == Deck.Cut.TYPES) Sets.TYPES else Reader.HOME.path); deckSort.findViewWithTag<TextView>("n").text = "$many,"; deckSort.findViewWithTag<TextView>("by").text = Words.order(hl); deckSort.contentDescription = "$many, ${Words.order(hl)}. Change the order"
        val clear = c == Deck.Cut.CLEAR; deckSort.visibility = if (clear) GONE else VISIBLE; deckSay.visibility = if (clear) VISIBLE else GONE; deckSay.text = if (Phone.read) "${Words.size(Phone.worth)} worth a look" else "Reading the phone"
        cuts.forEachIndexed { i, v -> val on = i == c.ordinal; v.setTextColor(if (on) Kit.INK else Kit.MUTED); v.isSelected = on; v.contentDescription = v.text.toString() + if (on) ", showing" else "" }
        if (!home || op > 0f && path != Reader.HOME.path) {
            title.text = Reader.title(path); val own = path == BIN || path == TWINS || Sets.isApps(path); foldSort.visibility = if (own) GONE else VISIBLE
            val why = Sets.why[path]; val total = items.sumOf { it.size }; val count = if (!loaded) "" else if (shut) "Kept closed" else if (why != null) Words.size(total) + "," else Words.count(items.size, Sets.said[path] ?: "item") + ","
            val by = why ?: Words.order(look); foldSort.findViewWithTag<TextView>("n").text = count; foldSort.findViewWithTag<TextView>("by").text = by; foldSort.contentDescription = "$count $by. Order, headings and columns"
            val say = when { path == BIN && items.isNotEmpty() -> "${Words.count(items.size, "thing")}, kept until you empty it"; path == TWINS && twins.isNotEmpty() -> "The same contents, whatever they're called. The oldest is kept; tap a pair to keep the other." + if (Phone.waiting > 0) " ${Phone.waiting} large ones are still being read." else ""
                path == Sets.CACHE && loaded -> "${Words.size(Apps.cache)} in all. Android lets Schedario clear the shared part at once. For the rest, tap an app and clear its cache under Storage."; path == Sets.APPS && loaded -> "${Words.size(total)}, not opened for a month. Tap one to see it or remove it."; else -> "" }
            foldSay.text = say; foldSay.visibility = if (say.isEmpty()) GONE else VISIBLE
            val act = when { path == BIN && items.isNotEmpty() -> "Empty the bin, ${Words.size(total)}"; path == TWINS && twins.isNotEmpty() -> "Bin ${if (twins.size == 1) "1 copy" else "${twins.size} copies"}, ${Words.size(twins.sumOf { it.second.size })}"; path == Sets.CACHE && Apps.shared > 0 -> "Clear the shared part, ${Words.size(Apps.shared)}"; else -> "" }
            foldAct.text = act; foldAct.visibility = if (act.isEmpty()) GONE else VISIBLE; val red = path == BIN; foldAct.background = if (red) rounded(0, 2 * d, Pack.red, ctx(1)) else rounded(Kit.CHAMPAGNE, 2 * d); foldAct.setTextColor(if (red) Pack.red else Kit.GROUND)
        }
        back.isEnabled = depth > 0 || seek != null; back.contentDescription = if (home) "Back to Home" else if (!real || File(path).parent == Reader.HOME.path) "Shut ${Reader.title(path)}" else "Back to ${Reader.title(File(path).parent ?: "")}"
    }
    /** This panel by name, for the foot. */
    val says get() = if (seek != null) "Search" else if (!home) Reader.title(path) else if (deck.isSpread) deck.cut.word else "Home"

    // ---- Touch that belongs to the whole panel ----------------------------------------------------------------------------------------------------------------

    private var pace: VelocityTracker? = null; private var grabbed = false; private var moved = false; private var gx = 0f; private var gy = 0f; private var o0 = 0f; private var pinching = false; private var n0 = 1; private var spread = 1f; private var inFoot = false; private var caught = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(g: ScaleGestureDetector): Boolean { spread = 1f; n0 = across; return true }
        override fun onScale(g: ScaleGestureDetector): Boolean { spread *= g.scaleFactor; val n = Math.round(n0 - log2(spread) * 2.4f).coerceIn(1, Look.MOST); if (n != across) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.setCols(this@Pane, n) }; return true }
    }).apply { isQuickScaleEnabled = false }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val can = seek == null && !home && path != TWINS && !Sets.isApps(path) && moving == 0 && !held
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2 && can && !pinching) {
            // Two fingers: whatever one had begun is let go of, and the columns are theirs
            pinching = true; parent?.requestDisallowInterceptTouchEvent(true); val x = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(x); x.recycle(); holding.stop(); deck.letGo()
        }
        if (can || pinching) pinch.onTouchEvent(e)
        if (pinching) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) pinching = false; return true }
        return super.dispatchTouchEvent(e)
    }

    private fun grab(e: MotionEvent) { grabbed = true; parent?.requestDisallowInterceptTouchEvent(true); gx = e.x; gy = e.y; o0 = if (moving == 1) op else 1f; moving = 0; held = true; moved = false }
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }; gx = e.x; gy = e.y; val open = op >= 1f && seek == null && bar.visibility != VISIBLE && !aside
                val keys = listOf(foot, bar, gear, tray).any { it.visibility == VISIBLE && e.x >= it.left && e.x < it.right && e.y >= it.top && e.y < it.bottom }; inFoot = open && e.y > footLine - 10 * d; caught = moving == 1 && op > .02f && !keys
                if (caught || inFoot && !keys) { grab(e); return true }
            }
            // From a button too, a push upwards is the pack's: it has nowhere else to be taken hold of
            MotionEvent.ACTION_MOVE -> { pace?.addMovement(e); if (inFoot && !grabbed && gy - e.y > slop && gy - e.y > abs(e.x - gx)) { grab(e); moved = true; return true } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> inFoot = false
        }
        return false
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!grabbed) return super.onTouchEvent(e); pace?.addMovement(e); val range = height * .62f
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> { if (abs(e.y - gy) > slop) moved = true; if (moved || caught) { op = (o0 + (e.y - gy) / range).coerceIn(0f, 1f); host.need(); shape() } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                grabbed = false; inFoot = false; pace?.computeCurrentVelocity(1000, 14000f); val v = if (e.actionMasked == MotionEvent.ACTION_UP) pace?.yVelocity ?: 0f else 0f; held = false
                if (!moved) { if (caught) send(goal) else up() } else if (home) { if (v > 300 * d || abs(v) <= 300 * d && op > .72f) { val t = top; if (t != null) { enter(t); send(1f, v / range); host.changed(this) } } else send(0f, v / range) }
                else if (v < -350 * d || op < .72f && v < 350 * d) up(v / range) else send(1f, v / range)
            }
        }
        return true
    }

    // ---- Keeping up with the disk -------------------------------------------------------------------------------------------------------------------------------------

    private fun observer(of: String, then: () -> Unit): FileObserver { val soon = Runnable(then); return object : FileObserver(File(of), CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE) { override fun onEvent(e: Int, name: String?) { if (name == null || name.startsWith(Hands.PART)) return; Reader.main.removeCallbacks(soon); Reader.main.postDelayed(soon, 350) } }.also { runCatching { it.startWatching() } } }
    private fun watchIt() { watch?.stopWatching(); watch = null; if (real && !home) watch = observer(path) { load(null); Phone.soon() } }
    fun rest() { watch?.stopWatching(); watchHome?.stopWatching(); keys(false) }
    fun wake() { watchIt(); watchHome?.stopWatching(); watchHome = observer(Reader.HOME.path) { loadHome(); Phone.soon() }; reload() }

    /** Home's words and the bin's tray must never meet. */
    val touching get() = depth == 1 && seek == null && gear.visibility == VISIBLE && deckHead.visibility == VISIBLE && deckHead.top + cutRow.bottom > gear.top + ctx(12) && deckHead.top < gear.bottom - ctx(12) && deckHead.left + cuts.last().right > gear.left + ctx(12)
    val crowded get() = depth == 0 && seek == null && start.visibility == VISIBLE && start.alpha > .9f && start.bottom > tray.top + 2
    fun strips() = (0 until grid.childCount).mapNotNull { grid.getChildAt(it) as? Strip }
    fun cells() = strips().flatMap { it.cells }
    /** In the list's own measure. */
    fun cellAt(x: Float, y: Float): Cell? { val s = strips().firstOrNull { y >= it.top && y < it.bottom } ?: return null; return s.cells.firstOrNull { x >= s.left + it.left && x < s.left + it.right && y < s.top + it.bottom } }
    fun bring(path: String) { val i = items.indexOfFirst { it.path == path }; if (i < 0) return; val n = lines.indexOfFirst { l -> !l.heads && l.slots.any { it.item == i } }; if (n >= 0 && (n <= grid.firstVisiblePosition || n >= grid.lastVisiblePosition)) grid.setSelectionFromTop(n, if (groups != null) headTall() else 0) }
    /** Where the open list is, for what is carried over it. */
    val listBox get() = Rect(fold.left, fold.top, fold.right, if (aside) height - edge.bottom else footLine)
    val openNow get() = op > .5f
    /** Over the open pack's own edge: the way back to the drawer with a full hand. */
    fun overFoot(x: Float, y: Float) = op >= 1f && seek == null && !aside && y > footLine
    fun overTray(x: Float, y: Float) = tray.isOn && x >= tray.left && x < tray.right && y > tray.top - 10 * d && y < tray.bottom + 6 * d

    companion object { const val BIN = "bin:"; const val TWINS = Sets.COPIES }
}
