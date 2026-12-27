package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.FileObserver
import android.os.SystemClock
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
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.rounded
import com.cerniera.kit.text
import java.io.File
import kotlin.math.abs
import kotlin.math.log2

/**
 * One panel. Its first page is the lines ([Catena]); opening one draws it down to the foot, and what it holds
 * comes out above it. Pushing that line back up shuts it. Each panel has its own folder, its own order for
 * each folder, its own search and its own choice of files.
 */
class Pane(ctx: Context, val side: Int, private val host: Host) : FrameLayout(ctx), Catena.Calls {
    interface Host {
        val front: Front
        val hidden: Boolean
        fun chosen(p: Pane): Set<String>
        fun look(p: Pane, path: String): Look?
        fun setCols(p: Pane, n: Int)
        fun opened(p: Pane, i: Item)
        fun swapped(copy: Item)
        fun held(p: Pane, i: Item, x: Float, y: Float)
        fun choose(p: Pane, i: Item)
        fun changed(p: Pane)
        fun need()
        fun sort(p: Pane)
        fun make(p: Pane)
        fun settings(p: Pane)
        fun up(p: Pane)
        fun headAct(p: Pane)
        fun to(side: Int)
    }

    private val d = resources.displayMetrics.density
    var path = Reader.HOME.path; private set
    val home get() = path == Reader.HOME.path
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

    val lines = Catena(ctx, side, this)
    /** What an open folder shows, cut to the shape of the line it hangs from while it moves. */
    private val fold = object : FrameLayout(ctx) {
        val cut = Path(); var cutting = false
        override fun dispatchDraw(c: Canvas) { if (cutting) { c.save(); c.clipPath(cut); super.dispatchDraw(c); c.restore() } else super.dispatchDraw(c) }
    }
    private val over = object : View(ctx) { init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }; override fun onDraw(c: Canvas) = drawOver(c) }

    // ---- The list ------------------------------------------------------------------------------------------

    /** The hold is timed here, not by the list, which forgets it when it is refreshed under the finger. */
    private var touched: String? = null; private var tx = 0f; private var ty = 0f; private var finger = false
    private val holding = Hold(this) { val was = touched ?: return@Hold; cellAt(tx, ty)?.item?.takeIf { it.path == was }?.let { touched = null; host.held(this, it, tx + fold.left, ty + fold.top) } }
    private inner class Grid(c: Context) : GridView(c) {
        private val slop = ViewConfiguration.get(c).scaledTouchSlop
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { finger = true; tx = e.x; ty = e.y; touched = cellAt(tx, ty)?.item?.path; holding.stop(); if (touched != null && way() != Cell.Way.TWIN) holding.start() }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.x - tx, e.y - ty) > slop) holding.stop()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { finger = false; holding.stop() }
                else -> holding.stop()
            }
            return super.dispatchTouchEvent(e)
        }
    }
    val grid: GridView = Grid(ctx).apply {
        id = if (side == 0) R.id.pane_left else R.id.pane_right
        clipToPadding = false; clipChildren = false; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; selector = android.graphics.drawable.ColorDrawable(0); stretchMode = GridView.STRETCH_COLUMN_WIDTH; isVerticalFadingEdgeEnabled = false
        setOnItemClickListener { _, _, n, _ -> if (path == TWINS) twins.getOrNull(n)?.let { host.swapped(it.second) } else items.getOrNull(n)?.let { host.opened(this@Pane, it) } }
        // From TalkBack or a keyboard there is no finger to carry with, so a long press chooses
        setOnItemLongClickListener { _, _, n, _ -> if (!finger && path != TWINS) items.getOrNull(n)?.let { host.choose(this@Pane, it) }; true }
    }
    private val empty = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = GONE; setPadding(ctx.px(24), ctx.px(26), ctx.px(24), 0) }
    private val emptyBig = ctx.text("", 30f, Kit.INK, displayFace = true); private val emptySay = ctx.text("", 16.5f, Kit.MUTED).apply { setPadding(0, ctx.px(8), 0, 0) }
    private var named = false; private var heavy = 1L

    private val adapter = object : BaseAdapter() {
        override fun getCount() = if (path == TWINS) twins.size else items.size
        override fun getItem(n: Int): Any = if (path == TWINS) twins[n] else items[n]
        override fun getItemId(n: Int) = (if (path == TWINS) twins.getOrNull(n)?.second?.path else items.getOrNull(n)?.path).hashCode().toLong()
        override fun hasStableIds() = true
        override fun getView(n: Int, old: View?, parent: ViewGroup): View {
            val c = old as? Cell ?: Cell(context); val h = tall(); if (c.layoutParams?.height != h) c.layoutParams = AbsListView.LayoutParams(-1, h)
            if (path == TWINS) { val (k, t) = twins[n]; c.show(t, Cell.Way.TWIN, host.front, false, 0f, false, k); c.chosen = false }
            else { val i = items[n]; c.show(i, way(), host.front, named, if (i.dir) Hang.weight(i.size, heavy) else 0f, seek != null); c.chosen = i.path in host.chosen(this@Pane) }
            return c
        }
    }

    fun way() = if (path == TWINS) Cell.Way.TWIN else if (seek != null || cols <= 1) Cell.Way.ROW else Cell.Way.TILE
    /** How many across it is now, for the pinch and the sort sheet. */
    val across get() = if (home && seek == null) lines.shown else cols
    private fun inner() = (grid.width - grid.paddingLeft - grid.paddingRight).coerceAtLeast(1)
    private fun tall(): Int = when (way()) {
        Cell.Way.ROW -> context.px(68).coerceAtLeast((context.sp(17f) + context.sp(14f)).toInt() + context.px(26))
        Cell.Way.TWIN -> context.px(76).coerceAtLeast((context.sp(15f) + context.sp(13.5f)).toInt() + context.px(30))
        Cell.Way.TILE -> { val w = (inner() - grid.horizontalSpacing * (cols - 1)) / cols; w + if (named) context.px(9) + (context.sp(Cell.letters(w / d)) * 1.36f * Cell.LINES).toInt() else 0 }
    }
    private fun fit() {
        if (grid.width == 0) return
        named = !Look.pictured(items); heavy = maxOf(1L, items.filter { it.dir }.maxOfOrNull { it.size } ?: 1L)
        cols = if (seek != null || path == TWINS) 1 else Look.cols(look, items)
        // A list across a very wide panel is two, side by side, rather than one with a gulf in it
        val n = if (way() != Cell.Way.TILE) (if (inner() / d > 680) 2 else 1) else cols; val gap = context.px(if (way() == Cell.Way.TILE) (if (named) 10 else 4) else 0)
        grid.verticalSpacing = if (named) context.px(4) else gap; grid.horizontalSpacing = if (way() == Cell.Way.TILE) gap else context.px(if (n > 1) 26 else 0); grid.numColumns = n; adapter.notifyDataSetChanged()
    }

    // ---- What's written round it ----------------------------------------------------------------------------------

    private fun sortKey() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = context.px(48); isClickable = true; isFocusable = true
        addView(context.text("", 15f, Kit.MUTED).apply { tag = "n" }); addView(context.text("", 15f, Kit.CHAMPAGNE, 500).apply { tag = "by"; setPadding(context.px(5), 0, context.px(3), 0); isSingleLine = true }); addView(MarkView(context, Mark.DOWN, "", false, Kit.CHAMPAGNE) {}.apply { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; scaleX = .62f; scaleY = .62f }, LinearLayout.LayoutParams(context.px(20), context.px(24)))
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.sort(this@Pane) }
    }
    private class Head(c: Context) : LinearLayout(c) { init { orientation = VERTICAL; gravity = Gravity.START } }
    private val big = ctx.text("", 56f, Kit.INK, displayFace = true).apply { isSingleLine = true; setLineSpacing(0f, 1f) }
    private val unit = ctx.text("", 17f, Kit.INK).apply { isSingleLine = true; setPadding(ctx.px(9), 0, 0, ctx.px(5)) }
    private val sense = ctx.text("", 15f, Kit.MUTED).apply { maxLines = 3; setPadding(0, ctx.px(6), 0, 0) }
    private val homeSort = sortKey()
    private val copies = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = ctx.px(48); isClickable = true; isFocusable = true; visibility = GONE
        addView(object : View(ctx) { val p = Paint(Paint.ANTI_ALIAS_FLAG); override fun onDraw(c: Canvas) { p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .24f); c.drawCircle(width / 2f, height / 2f, 8 * d, p); p.color = Kit.CHAMPAGNE; c.drawCircle(width / 2f, height / 2f, 3.6f * d, p) } }, LinearLayout.LayoutParams(ctx.px(18), ctx.px(18)))
        addView(ctx.text("", 15.5f, Kit.CHAMPAGNE, 500).apply { tag = "by"; isSingleLine = true; setPadding(ctx.px(8), 0, 0, 0) }); setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); go(TWINS) }
    }
    private val homeHead = Head(ctx).apply { addView(LinearLayout(ctx).apply { gravity = Gravity.BOTTOM; addView(big); addView(unit) }); addView(sense); addView(homeSort); addView(copies) }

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

    /** The material in use, as a small stone: how it works, the finish and the light. */
    private val gear = object : View(ctx) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init { isClickable = true; isFocusable = true; contentDescription = "How it works, finish and light"; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.settings(this@Pane) } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun onDraw(c: Canvas) {
            val x = width / 2f; val y = height / 2f; val f = host.front; p.color = -1; p.shader = android.graphics.LinearGradient(x - 10 * d, y - 12 * d, x + 8 * d, y + 12 * d, if (f == Front.SMOKED) 0xFF6B726E.toInt() else if (f == Front.VETRO) -1 else f.body[0], if (f == Front.VETRO) 0xFFA9BBB0.toInt() else f.body[1], android.graphics.Shader.TileMode.CLAMP); p.style = Paint.Style.FILL; c.drawCircle(x, y, 11.5f * d, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = Kit.CHAMPAGNE; c.drawCircle(x, y, 12 * d, p); p.color = Kit.HAIRLINE; c.drawCircle(x, y, 17 * d, p)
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

    /** On the cover, the two panels by name, and which one this is. */
    inner class Duo(c: Context) : FrameLayout(c) {
        val names = List(2) { i -> c.text("", 15.5f, Kit.INK, 500).apply { gravity = Gravity.CENTER; isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(c.px(2), 0, c.px(2), 0); isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.to(i) } } }
        private val row = LinearLayout(c).apply { names.forEach { addView(it, LinearLayout.LayoutParams(0, -1, 1f)) } }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var q = 0f; var ink = Kit.INK; var mark = Kit.CHAMPAGNE
        init { setWillNotDraw(false); addView(row, LayoutParams(-1, -1)) }
        /** [k]: 0 the right panel, 1 the left, and everywhere between as the finger goes. */
        fun at(k: Float) { q = k; names[0].alpha = .5f + .5f * k; names[1].alpha = 1f - .5f * k; invalidate() }
        fun show(on: Boolean) { row.visibility = if (on) VISIBLE else INVISIBLE; invalidate() }
        fun tell(l: String, r: String, now: Int) = listOf(l, r).forEachIndexed { i, t -> names[i].text = t; names[i].isSelected = i == now; names[i].contentDescription = "$t, ${if (i == 0) "left" else "right"} panel${if (i == now) ", showing" else ""}" }
        fun colour(a: Int, b: Int) { ink = a; mark = b; names.forEach { it.setTextColor(a) }; invalidate() }
        override fun onDraw(c: Canvas) { if (row.visibility != VISIBLE) return; val h = width / 2f; val x = (1 - q) * h + h / 2; val r = minOf(h * .19f, 22 * d); p.color = mark; c.drawRoundRect(x - r, height - 9 * d, x + r, height - 7 * d, d, d, p) }
    }

    init {
        clipChildren = true; setBackgroundColor(Kit.GROUND)
        empty.addView(emptyBig); empty.addView(emptySay); grid.adapter = adapter
        fold.visibility = INVISIBLE; fold.addView(grid, LayoutParams(-1, -1)); fold.addView(empty, LayoutParams(-1, -2))
        listOf(lines, fold, over, homeHead, foldHead, findHead, gear, foot, bar).forEach { addView(it) }
        dress()
    }

    /** Day or night, or another finish: everything takes its colour again. */
    fun dress() {
        setBackgroundColor(Kit.GROUND); lines.front = host.front; lines.recolour()
        listOf(big, unit, title, emptyBig).forEach { it.setTextColor(Kit.INK) }; listOf(sense, asked, emptySay, foldSay).forEach { it.setTextColor(Kit.MUTED) }
        listOf(homeSort, foldSort).forEach { s -> s.findViewWithTag<TextView>("n").setTextColor(Kit.MUTED); s.findViewWithTag<TextView>("by").setTextColor(Kit.CHAMPAGNE); (s.getChildAt(2) as MarkView).tint = Kit.CHAMPAGNE }
        copies.findViewWithTag<TextView>("by").setTextColor(Kit.CHAMPAGNE); foldAct.background = rounded(Kit.CHAMPAGNE, 24 * d); foldAct.setTextColor(Kit.GROUND)
        asks.setTextColor(Kit.INK); asks.setHintTextColor(Kit.MUTED); rule.setBackgroundColor(Kit.CHAMPAGNE); tint(); gear.invalidate(); adapter.notifyDataSetChanged(); over.invalidate()
    }
    private var tinted = -1
    private fun tint() {
        val o = if (path != Reader.HOME.path && op > .5f || seek != null || op > .75f) 1 else 0; val f = host.front; val onSkin = o == 1 && !aside
        val ink = if (onSkin) f.ink else Kit.INK; val mark = if (onSkin) f.mark else Kit.CHAMPAGNE; back.tint = ink; find.tint = ink; plus.tint = mark; pair.colour(ink, mark); tinted = o
    }

    // ---- Laying it out --------------------------------------------------------------------------------------------------

    /** Room kept clear at each edge: the phone's own bars, or nothing where the panel meets the crease. */
    private var edge = Rect(); private var one = true; private var ime = 0
    /** A short, wide panel keeps its words and buttons in a column of their own beside the lines. */
    var aside = false; private set
    private var tight = false; private var homeTop = 0; private var foldTop = 0; private var findTop = 0; private var column = 0
    var footH = 0; private set

    fun arrange(e: Rect, cover: Boolean, keyboard: Int) { if (edge != e || one != cover || ime != keyboard) { edge = Rect(e); one = cover; ime = keyboard; requestLayout() } }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h); if (w == 0 || h == 0) return
        val inH = h - edge.top - edge.bottom; val inW = w - edge.left - edge.right
        aside = inH < 480 * d && inW >= 560 * d; tight = inH < 480 * d && !aside; column = if (aside) minOf(ctx(336), (inW * .38f).toInt()) else 0
        fun View.at(a: Int, b: Int, exact: Boolean = true) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.EXACTLY), if (exact) MeasureSpec.makeMeasureSpec(maxOf(0, b), MeasureSpec.EXACTLY) else MeasureSpec.UNSPECIFIED)
        big.textSize = if (tight) 38f else 56f; title.textSize = if (tight) 28f else 38f; sense.visibility = if (tight) GONE else VISIBLE
        val hw = (if (aside) column - ctx(18) else inW - ctx(22 + 18)); val gearRoom = if (gear.visibility == VISIBLE) ctx(50) else 0
        (title.layoutParams as LinearLayout.LayoutParams).rightMargin = gearRoom
        homeHead.at(hw, 0, false); foldHead.at(hw, 0, false); findHead.at(if (aside) column - ctx(18) else hw, 0, false); gear.at(ctx(48), ctx(48))
        val top = edge.top + ctx(if (tight) 6 else 14)
        homeTop = if (aside) edge.top + ctx(8) else top + homeHead.measuredHeight + ctx(if (tight) 0 else 2); foldTop = if (aside) edge.top + ctx(8) else top + foldHead.measuredHeight + ctx(4); findTop = if (aside) edge.top + ctx(8) else top + findHead.measuredHeight + ctx(2)
        foot.at(if (aside) column - ctx(20) else inW - ctx(24), ctx(56)); pair.show(one)
        val bw = if (aside) column - ctx(2) else minOf(inW - ctx(18), ctx(560)); bar.measure(MeasureSpec.makeMeasureSpec(bw, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED); footH = if (bar.visibility == VISIBLE) bar.measuredHeight else ctx(56)
        lines.at(w, h); over.at(w, h)
        lines.room(RectF((edge.left + column).toFloat(), homeTop.toFloat(), (w - edge.right).toFloat(), (h - edge.bottom - if (aside) ctx(8) else if (bar.visibility == VISIBLE) maxOf(ctx(76), footH + ctx(22)) else ctx(76)).toFloat()), !aside)
        val ft = if (seek != null) findTop else foldTop; fold.at(inW - column, h - ft)
        // Settled here, before the list is measured: done while laying out, Android drops the next request
        val low = maxOf(ime + ctx(12), edge.bottom + if (aside) ctx(52) else if (bar.visibility == VISIBLE) bar.measuredHeight + ctx(24) else ctx(134)); val side = ctx(22)
        if (grid.paddingBottom != low || grid.paddingLeft != side) { grid.setPadding(side, ctx(6), side, low) }
        fold.at(inW - column, h - ft)
    }
    private fun ctx(v: Number) = context.px(v)

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t; fun View.put(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)
        lines.put(0, 0); over.put(0, 0); val top = edge.top + ctx(if (tight) 6 else 14); val x = edge.left + ctx(22)
        homeHead.put(x, top); foldHead.put(x, top); findHead.put(x, top); gear.put(if (aside) edge.left + column - ctx(50) else w - edge.right - ctx(12) - gear.measuredWidth, top - ctx(4))
        fold.put(edge.left + column, if (seek != null) findTop else foldTop)
        foot.put(edge.left + ctx(if (aside) 10 else 12), h - edge.bottom - ctx(if (aside) 6 else 10) - foot.measuredHeight)
        bar.put(if (aside) edge.left + ctx(6) else edge.left + (w - edge.left - edge.right - bar.measuredWidth) / 2, h - edge.bottom - ctx(if (aside) 6 else 10) - bar.measuredHeight)
        if (moving == 0 && !held) shape()
        // Only when the room itself has changed: setting the list again asks for another layout
        val k = "${grid.width}|${grid.paddingBottom}|${resources.configuration.fontScale}"; if (k != fitted) { fitted = k; post { fit() } }
    }
    private var fitted = ""
    fun withFoot(on: Boolean) { foot.visibility = if (on) VISIBLE else INVISIBLE }
    fun withGear(on: Boolean) { val v = if (on) VISIBLE else GONE; if (gear.visibility != v) { gear.visibility = v; requestLayout() } }

    // ---- Opening and shutting --------------------------------------------------------------------------------------------------
    //
    // op runs 0, hung in its place, to 1, right out: the line at the foot and what it holds above it. A finger
    // moves it directly; a spring finishes it. A heavy one moves a touch more slowly.

    private var op = 0f; private var opV = 0f; private var goal = 0f; private var moving = 0; private var held = false
    private var from = Strand(); private var fromW = 0f; private var lip = Strand(); private var pa = 0f; private var pv = 0f
    private var top: String? = null
    private val lights = ArrayList<Light>()
    /** A light set running along a line: which, from where, to where. */
    private class Light(val row: String?, val u: Float, val to: Float?, val start: Long, val long: Long)

    private fun lipY() = height - edge.bottom - (if (aside) ctx(26) else ctx(74)) - ctx(28).toFloat()
    private fun topOf(p: String) = if (p == BIN || p == TWINS) p else p.removePrefix(Reader.HOME.path + "/").substringBefore('/').let { Reader.HOME.path + "/" + it }

    private fun grip(id: String?) {
        top = id; val r = lines.rows.firstOrNull { it.path == id }
        if (r != null) { from = Strand().also { it.set(lines.hang(r)) }; from.sag += maxOf(0f, r.a) * .6f; from.aside = 0f; fromW = r.weight }
        else { from = Strand().apply { x0 = edge.left + column + 22 * d; x1 = width - edge.right - 22 * d; y0 = homeTop + 20 * d; y1 = y0; sag = 8 * d }; fromW = 0f }
        lines.away = id
    }
    private fun send(to: Float, v: Float = 0f) { goal = to; opV = v; moving = 1; held = false; if (!android.animation.ValueAnimator.areAnimatorsEnabled() || width == 0) { op = to; land() } else host.need(); post { host.need() } }

    private fun land() {
        moving = 0; opV = 0f; op = goal
        if (op <= 0f) {
            lines.rows.firstOrNull { it.path == top }?.ring(260 * d * (1 - .5f * fromW)); lines.away = null; top = null; fold.visibility = INVISIBLE; items = emptyList(); twins = emptyList(); loaded = false; adapter.notifyDataSetChanged()
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else { pa = -9 * d; run(null, .5f, null, 520) }
        shape(); tint(); tellHead(); host.changed(this); host.need()
    }

    /** Everything set for where [op] is now. */
    /** Something is out, or a finger has just taken a line and is about to draw it. */
    private val out get() = op > 0f || held
    private fun shape() {
        if (width == 0) return
        val t = op.coerceIn(0f, 1.05f); val still = moving == 0 && !held; lines.dim = if (op >= 1f) 0f else 1 - t.coerceAtMost(1f) * .85f; val at = seek != null
        homeHead.alpha = (1 - t * 2).coerceIn(0f, 1f); homeHead.visibility = if (homeHead.alpha > 0f && !at) VISIBLE else INVISIBLE; foldHead.alpha = (t * 2 - 1).coerceIn(0f, 1f); foldHead.visibility = if (foldHead.alpha > 0f && !at) VISIBLE else INVISIBLE; findHead.visibility = if (at) VISIBLE else INVISIBLE
        lines.importantForAccessibility = if (op > .5f) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        fold.visibility = if (out) VISIBLE else INVISIBLE; if (((if (op > .5f || at) 1 else 0)) != tinted) tint()
        if (out) {
            val y = lipY(); val l = edge.left + column.toFloat(); val r = (width - edge.right).toFloat(); val k = t.coerceAtMost(1.03f); fun mix(a: Float, b: Float) = a + (b - a) * k
            lip.x0 = mix(from.x0, l); lip.x1 = mix(from.x1, r); lip.y0 = mix(from.y0, y); lip.y1 = mix(from.y1, y); lip.sag = mix(from.sag, (16 + 10 * fromW) * d); lip.aside = pa; lip.at = .5f
            fold.cutting = !(still && op >= 1f); val ft = fold.top; grid.translationY = if (still) 0f else (1 - t.coerceAtMost(1f)) * (from.y0 - ft); fold.alpha = (t * 7).coerceIn(0f, 1f)
            if (fold.cutting) { val top = mix(from.y0, ft.toFloat()); fold.cut.rewind(); fold.cut.moveTo(lip.x0 - fold.left, minOf(top, lip.y0) - ft); fold.cut.lineTo(lip.x1 - fold.left, minOf(top, lip.y1) - ft); for (j in Strand.N downTo 0) { val u = j / Strand.N.toFloat(); fold.cut.lineTo(lip.x(u) - fold.left, lip.y(u) - ft) }; fold.cut.close() }
            fold.invalidate()
        }
        lines.invalidate(); over.invalidate()
    }

    private fun drawOver(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (out) { val t = op.coerceIn(0f, 1f); val deep = lip.y0 + lip.sag + 8 * d; Skin.foot(c, lip, host.front, d, deep + (height + 4 * d - deep) * (t * 1.1f).coerceAtMost(1f), (t * 3).coerceAtMost(1f)); Skin.thread(c, lip, d, Kit.CHAMPAGNE, 1.6f); Skin.lamp(c, lip, d, .6f, t) }
        for (l in lights) {
            val k = ((now - l.start) / l.long.toFloat()).coerceIn(0f, 1f); if (now < l.start || k >= 1f) continue
            val s = if (l.row == null) (if (out) lip else continue) else lines.hang(lines.rows.firstOrNull { it.path == l.row } ?: continue, Strand()); val e = 1 - Math.pow(1.0 - k, 2.2).toFloat(); val f = Math.pow(1.0 - k, .6).toFloat()
            for (end in if (l.to != null) floatArrayOf(l.to) else floatArrayOf(0f, 1f)) { val u = l.u + (end - l.u) * e; for (j in 0..6) { val v = u + (l.u - u) * j / 14f; Skin.spark(c, s.x(v), s.y(v), (if (j == 0) 26 else 15 - j) * d, f * (1 - j / 8f)) } }
        }
    }

    /** Light along a line: the one in the open, or a hung one by its path. */
    fun run(row: String?, u: Float, to: Float?, long: Long = 440, wait: Long = 0) { if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return; lights += Light(row, u, to, SystemClock.uptimeMillis() + wait, long); host.need() }
    fun ring(row: String) { lines.rows.firstOrNull { it.path == row }?.ring(420 * d); host.need() }
    /** Where a line meets the crease, for light to travel to; the foot's own line when a folder is open. */
    fun crease(row: String?): Float? = if (op > .5f) lip.y0 else lines.rows.firstOrNull { it.path == row }?.let { lines.hang(it, Strand()).let { s -> if (side == 1) s.y0 else s.y1 } }

    /** One small step of time. True while anything here is still moving. */
    fun step(dt: Float): Boolean {
        var live = lines.step(dt)
        if (moving == 1 && !held) {
            val w = 24f - 5f * fromW; opV += ((goal - op) * w * w - opV * 2 * w) * dt; op += opV * dt; live = true
            if (abs(goal - op) < .002f && abs(opV) < .06f || goal == 0f && op <= 0f) land()
        }
        if (pa != 0f || pv != 0f) { pv += (-900f * pa - 9f * pv) * dt; pa += pv * dt; if (abs(pa) < .2f * d && abs(pv) < 4 * d) { pa = 0f; pv = 0f } else live = true }
        val now = SystemClock.uptimeMillis(); lights.removeAll { now - it.start > it.long }; if (lights.isNotEmpty()) live = true
        return live
    }
    fun paint() { if (moving == 1 || held || pa != 0f) shape() else { lines.invalidate(); over.invalidate() } }

    // ---- What the lines ask -----------------------------------------------------------------------------------------------------------

    override fun need() = host.need()
    override fun tapped(r: Catena.Row, u: Float) {
        if (host.chosen(this).isNotEmpty() && !r.bin) { host.choose(this, r.item); return }
        if (!r.bin && !r.item.dir) { host.opened(this, r.item); return }
        run(r.path, u, null); go(r.path)
    }
    override fun held(r: Catena.Row, x: Float, y: Float) = host.held(this, r.item, x, y)
    override fun choose(r: Catena.Row) { if (!r.bin) host.choose(this, r.item) }
    private var y0 = 0f; private var o0 = 0f
    override fun drawn(r: Catena.Row, u: Float, y: Float) {
        if (!r.bin && !r.item.dir) { host.opened(this, r.item); return }
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); run(r.path, u, null); r.held = false; begin(r.path); r.a = 0f; r.v = 0f; held = true; y0 = y; o0 = 0f; shape()
    }
    private fun range() = maxOf(200 * d, (lipY() - from.y0) * .8f)
    override fun drawing(y: Float) { if (!held) return; val v = o0 + (y - y0) / range(); op = if (v > 1) 1 + (v - 1) * .1f else maxOf(0f, v); host.need() }
    override fun released(speed: Float) { if (!held) return; val on = if (abs(speed) > 300 * d) speed > 0 else if (o0 >= 1f) op > .72f else op > .12f; if (on) send(1f, speed / range()) else { if (o0 >= 1f) up(speed / range()) else { path = Reader.HOME.path; send(0f, speed / range()); host.changed(this) } } }

    // ---- Going to a folder ----------------------------------------------------------------------------------------------------------------

    private fun begin(to: String) { if (op > 0f && top != null) { goal = 0f; land() }; grip(topOf(to)); enter(to); fold.visibility = VISIBLE }

    /** Goes to a folder, the bin or the copies. From the first page its line is drawn out; back to it, pushed home. */
    fun go(to: String, slowly: Boolean = true) {
        if (seek != null) endFind(false)
        if (to == path && loaded) return
        val was = path; val atHome = home && op <= 0f
        if (!home) places[path] = grid.firstVisiblePosition
        if (to == Reader.HOME.path) {
            if (op <= 0f) { path = to; tellHead(); host.changed(this); return }
            grip(topOf(was)); path = to; if (slowly) send(0f) else { goal = 0f; land() }; watchIt(); host.changed(this); return
        }
        if (atHome || home) { begin(to); if (slowly) send(1f) else { op = 1f; goal = 1f; moving = 0; shape() } } else { if (topOf(to) != top) grip(topOf(to)); enter(to); if (goal != 1f || op < 1f) send(1f) else run(null, .5f, null) }
        host.changed(this)
    }

    /** One folder up, or shut. */
    fun up(speed: Float = 0f) {
        if (home) return; val was = path; val to = if (path == BIN || path == TWINS) Reader.HOME.path else File(path).parent ?: Reader.HOME.path
        if (to == Reader.HOME.path) { places[path] = grid.firstVisiblePosition; grip(topOf(was)); path = to; watchIt(); send(0f, speed); host.changed(this) } else { go(to); if (op < 1f) send(1f); post { bring(was) } }
    }

    private fun enter(to: String) { path = to; loaded = false; items = emptyList(); twins = emptyList(); empty.visibility = GONE; look = host.look(this, to) ?: Look(); adapter.notifyDataSetChanged(); watchIt(); tellHead(); requestLayout(); load(places[to] ?: 0) }

    fun reload() { loadHome(); if (seek != null) looking.run() else if (!home) load(null) }

    /** Folders wear what they really hold, once the phone has been read. */
    private fun weighed(l: List<Item>) = l.map { i -> if (!i.dir) i else Phone.total(i.path)?.let { i.copy(size = it.size, newest = it.newest) } ?: i.copy(newest = if (Phone.read) 0 else -1) }

    private var wasHome: List<Item> = emptyList()
    private fun loadHome() {
        val mine = ++turnHome
        Reader.folder(context, Reader.HOME.path, host.hidden) { l -> if (mine != turnHome) return@folder; wasHome = l.orEmpty(); hang() }
    }
    private fun hang() {
        val l = weighed(wasHome); val k = host.look(this, Reader.HOME.path) ?: Look(); lines.cols = k.cols
        lines.show(Order.sort(l, k), Item(BIN, "Bin", true, Phone.binSize, 0, count = Phone.binned.size)); lines.chosen = host.chosen(this)
        for (r in lines.rows) if (!r.bin) { if (!r.item.dir) lines.fill(r, listOf(r.item)) else { val s = Phone.snap; if (s != null) lines.fill(r, s.newest[r.path].orEmpty().map { it.item() }) else Reader.glimpse(r.item) { f -> lines.rows.firstOrNull { it.path == r.path }?.let { lines.fill(it, f) } } } }
        tellHead(); host.need()
    }
    /** The phone has been read again, or a job has changed it. */
    fun heard() { hang(); if (seek != null) looking.run() else if (path == TWINS || path == BIN) load(null) else if (!home && loaded) { items = Order.sort(weighed(items), look); fit() }; tellHead() }

    private fun load(at: Int?) {
        val mine = ++turn; val of = path
        fun take(l: List<Item>?) {
            if (mine != turn || of != path || seek != null) return
            shut = l == null; val first = !loaded; loaded = true; val all = weighed(l.orEmpty()); val was = way()
            look = host.look(this, of) ?: Look(); items = if (of == BIN) all else Order.sort(all, look); fit(); if (way() != was || grid.adapter == null) grid.adapter = adapter
            if (at != null && at < adapter.count) grid.setSelection(at); nothing(if (of == TWINS) twins.isEmpty() else items.isEmpty())
            if (first && android.animation.ValueAnimator.areAnimatorsEnabled()) { grid.alpha = 0f; grid.animate().alpha(1f).setDuration(160).start() }
            tellHead(); host.changed(this)
        }
        when (of) {
            BIN -> take(Phone.binned.map { b -> Item(b.file.path, b.file.name, b.file.isDirectory, Phone.binWeights[b.id] ?: 0L, b.at, from = b.from.path) })
            TWINS -> { twins = Phone.twins.flatMap { g -> g.drop(1).map { g[0].item() to it.item() } }; take(emptyList()) }
            else -> Reader.folder(context, of, host.hidden, ::take)
        }
    }

    private fun nothing(yes: Boolean) {
        empty.visibility = if (yes) VISIBLE else GONE; if (!yes) return
        val (a, b) = when { seek?.isBlank() == true -> "Ask for it plainly" to "A name, or something like \"videos over 1 gb\", \"pdf this week\" or \"pictures today\"."; seek != null -> (if (Phone.read) "Nothing found" else "Still reading the phone") to (if (Phone.read) "Try fewer words, or a part of the name." else "Results come in as soon as it's done.")
            path == BIN -> "The bin is empty" to "What you bin waits here until you empty it."; path == TWINS -> (if (Phone.looking) "Looking for copies" else "No copies") to (if (Phone.looking) "Each file is read and compared, so this can take a few minutes." else "Every file on the phone is the only one of its kind.")
            shut -> "Kept closed" to "Android keeps this folder closed to every other app."; else -> "Nothing hangs here yet" to "Its line is straight, because it holds no weight. Press + to add something." }
        emptyBig.text = a; emptySay.text = b
    }

    /** The order or the columns changed: the same files, set again. */
    fun again() {
        if (home) { hang(); return }; val was = way(); look = host.look(this, path) ?: Look(); if (path != BIN && path != TWINS) items = Order.sort(items, look); fit(); if (way() != was) grid.adapter = adapter; tellHead(); hang(); host.changed(this)
    }
    fun refresh() { lines.chosen = host.chosen(this); cells().forEach { it.chosen = it.item?.path in host.chosen(this) } }

    // ---- Search ------------------------------------------------------------------------------------------------------------------------------------

    fun find() {
        if (seek != null) return; if (!home) places[path] = grid.firstVisiblePosition
        seek = ""; asks.setText(""); if (home) { grip(null); top = null; lines.away = null }; op = 1f; goal = 1f; moving = 0; items = emptyList(); twins = emptyList(); requestLayout(); looking.run(); find.show(Mark.CLOSE, "Close search"); back.isEnabled = true; tint(); shape(); run(null, .5f, null); keys(true); host.changed(this)
    }
    fun endFind(stay: Boolean = true) {
        if (seek == null) return; keys(false); seek = null; host.changed(this); find.show(Mark.FIND, "Search"); items = emptyList(); loaded = false; requestLayout()
        if (home) { op = 0f; goal = 0f; moving = 0; fold.visibility = INVISIBLE; adapter.notifyDataSetChanged(); fit() } else if (stay) load(places[path] ?: 0); tint(); shape(); tellHead(); host.changed(this)
    }
    private fun keys(on: Boolean) { val m = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java); if (on) { asks.requestFocus(); asks.postDelayed({ m.showSoftInput(asks, 0) }, 60) } else { m.hideSoftInputFromWindow(windowToken, 0); asks.clearFocus() } }
    private val looking: Runnable = Runnable {
        val q = seek ?: return@Runnable; val s = Phone.snap; val mine = ++turn; val hid = host.hidden
        if (s == null || q.isBlank()) { items = emptyList(); asked.text = ""; asked.visibility = GONE; found = null; fit(); grid.adapter = adapter; nothing(true); host.changed(this); return@Runnable }
        Reader.later { val w = Seek(q); val all = w.run(s, hid); val by = HashMap<String, Int>(); all.forEach { val t = s.top(it.path); by[t] = (by[t] ?: 0) + 1 }; val l = all.take(400).map { it.item() }; val say = Words.count(all.size, "thing") + (if (w.says.isEmpty()) "" else ", ${w.says}") + if (all.size > 400) ". The newest 400 are shown" else ""
            Reader.main.post { if (mine == turn && seek == q) { items = weighed(l); asked.text = say; asked.visibility = VISIBLE; found = by; loaded = true; fit(); grid.adapter = adapter; nothing(items.isEmpty()); host.changed(this) } } }
    }
    /** Which folders hold what's being looked for: the other panel lights them. */
    var found: Map<String, Int>? = null; private set
    fun light(h: Map<String, Int>?) { lines.hits = h }

    // ---- Words ------------------------------------------------------------------------------------------------------------------------------------------

    /** The panel's own words: on the first page a figure and what it means; in a folder its name, how much and in what order. */
    fun tellHead() {
        val hl = host.look(this, Reader.HOME.path) ?: Look(); val n = wasHome.count { it.dir }
        homeSort.findViewWithTag<TextView>("n").text = "Phone, ${Words.count(n, "folder")},"; homeSort.findViewWithTag<TextView>("by").text = Words.order(hl); homeSort.contentDescription = "Phone, ${Words.count(n, "folder")}, ${Words.order(hl)}. Sort and columns"
        val (a, b, c) = Phone.headline(leads); big.text = a; unit.text = b; sense.text = c
        val t = Phone.twins; val more = t.sumOf { it.size - 1 }; val v = if (leads && more > 0) VISIBLE else GONE; if (copies.visibility != v) copies.visibility = v
        if (more > 0) copies.findViewWithTag<TextView>("by").let { it.text = "${if (more == 1) "1 copy" else "$more copies"} found, ${Words.size(t.sumOf { g -> g[0].size * (g.size - 1) })}"; copies.contentDescription = it.text }
        if (!home || op > 0f && path != Reader.HOME.path) {
            title.text = Reader.title(path); val own = path == BIN || path == TWINS; foldSort.visibility = if (own) GONE else VISIBLE
            val count = if (!loaded) "" else if (shut) "Kept closed" else Words.count(items.size, "item") + ","; foldSort.findViewWithTag<TextView>("n").text = count; foldSort.findViewWithTag<TextView>("by").text = Words.order(look); foldSort.contentDescription = "$count ${Words.order(look)}. Sort and columns"
            val say = when { path == BIN && items.isNotEmpty() -> "${Words.count(items.size, "thing")}, kept until you empty it"; path == TWINS && twins.isNotEmpty() -> "The same contents, whatever they're called. The oldest is kept; tap a pair to keep the other." + if (Phone.waiting > 0) " ${Phone.waiting} large ones are still being read." else ""; else -> "" }
            foldSay.text = say; foldSay.visibility = if (say.isEmpty()) GONE else VISIBLE
            val act = when { path == BIN && items.isNotEmpty() -> "Empty the bin, ${Words.size(items.sumOf { it.size })}"; path == TWINS && twins.isNotEmpty() -> "Bin ${if (twins.size == 1) "1 copy" else "${twins.size} copies"}, ${Words.size(twins.sumOf { it.second.size })}"; else -> "" }
            foldAct.text = act; foldAct.visibility = if (act.isEmpty()) GONE else VISIBLE
        }
        back.isEnabled = !home || seek != null; back.contentDescription = if (home) "Back" else if (File(path).parent == Reader.HOME.path || path == BIN || path == TWINS) "Shut ${Reader.title(path)}" else "Back to ${Reader.title(File(path).parent ?: "")}"
    }
    /** The left panel, or the only one in view, says how much room is left; the other, what takes the most. */
    var leads = true; set(v) { if (field != v) { field = v; tellHead() } }

    // ---- Touch that belongs to the whole panel ----------------------------------------------------------------------------------------------------------------

    private var pace: VelocityTracker? = null; private var grabbed = false; private var moved = false; private var gx = 0f; private var gy = 0f; private var pinching = false; private var n0 = 1; private var spread = 1f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(g: ScaleGestureDetector): Boolean { spread = 1f; n0 = across; return true }
        override fun onScale(g: ScaleGestureDetector): Boolean { spread *= g.scaleFactor; val n = Math.round(n0 - log2(spread) * 2.4f).coerceIn(1, if (home) lines.most() else Look.MOST); if (n != across) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); host.setCols(this@Pane, n) }; return true }
    }).apply { isQuickScaleEnabled = false }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val can = seek == null && path != TWINS && moving == 0 && !held
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2 && can && !pinching) {
            // Two fingers: whatever one had begun is let go of, and the columns are theirs
            pinching = true; parent?.requestDisallowInterceptTouchEvent(true); val x = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(x); x.recycle(); holding.stop(); lines.letGo()
        }
        if (can || pinching) pinch.onTouchEvent(e)
        if (pinching) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) pinching = false; return true }
        return super.dispatchTouchEvent(e)
    }

    private fun onLip(x: Float, y: Float) = op >= 1f && seek == null && x >= edge.left + column && y > lip.y0 - 18 * d && y < (if (aside) height.toFloat() else foot.top + 2 * d) && bar.visibility != VISIBLE
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val controls = listOf(foot, bar, gear).any { it.visibility == VISIBLE && e.x >= it.left && e.x < it.right && e.y >= it.top && e.y < it.bottom }
            grabbed = !controls && (moving == 1 && op > .02f || onLip(e.x, e.y))
            if (grabbed) { parent?.requestDisallowInterceptTouchEvent(true); pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }; gx = e.x; gy = e.y; y0 = e.y; o0 = if (moving == 1) op else 1f; caught = moving == 1; if (!caught && top != null) grip(top); if (caught && o0 > .9f && goal == 1f) o0 = 1f; moving = 0; held = true; moved = false; return true }
        }
        return false
    }
    private var caught = false
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!grabbed) return super.onTouchEvent(e); pace?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> { if (abs(e.y - gy) > slop) moved = true; if (moved || caught) drawing(e.y) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                grabbed = false; pace?.computeCurrentVelocity(1000, 14000f); val v = if (e.actionMasked == MotionEvent.ACTION_UP) pace?.yVelocity ?: 0f else 0f
                if (!moved) { held = false; if (caught) send(goal) else up() } else if (home) { held = false; if (if (abs(v) > 300 * d) v > 0 else op > .5f) { val t = top; if (t != null) { enter(t); send(1f, v / range()); host.changed(this) } } else send(0f, v / range()) } else released(v)
            }
        }
        return true
    }

    // ---- Keeping up with the disk -------------------------------------------------------------------------------------------------------------------------------------

    private fun observer(of: String, then: () -> Unit): FileObserver { val soon = Runnable(then); return object : FileObserver(File(of), CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE) { override fun onEvent(e: Int, name: String?) { if (name == null || name.startsWith(Hands.PART)) return; Reader.main.removeCallbacks(soon); Reader.main.postDelayed(soon, 350) } }.also { runCatching { it.startWatching() } } }
    private fun watchIt() { watch?.stopWatching(); watch = null; if (path.startsWith("/") && !home) watch = observer(path) { load(null); Phone.soon() } }
    fun rest() { watch?.stopWatching(); watchHome?.stopWatching(); keys(false) }
    fun wake() { watchIt(); watchHome?.stopWatching(); watchHome = observer(Reader.HOME.path) { loadHome(); Phone.soon() }; reload() }

    fun cells() = (0 until grid.childCount).mapNotNull { grid.getChildAt(it) as? Cell }
    /** In the list's own measure. */
    fun cellAt(x: Float, y: Float) = cells().firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
    fun bring(path: String) { val n = items.indexOfFirst { it.path == path }; if (n >= 0 && (n < grid.firstVisiblePosition || n > grid.lastVisiblePosition)) grid.setSelection(n) }
    /** Where the open list is, for what is carried over it. */
    val listBox get() = Rect(fold.left, fold.top, fold.right, (if (op >= 1f) lip.y0.toInt() else fold.bottom))
    val openNow get() = op > .5f
    /** Held over the foot's own line: the way to shut it with a full hand. */
    fun overLip(x: Float, y: Float) = op >= 1f && seek == null && x >= edge.left + column && y > lip.y0 - 6 * d

    companion object { const val BIN = "bin:"; const val TWINS = "copies:" }
}
