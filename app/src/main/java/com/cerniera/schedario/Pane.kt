package com.cerniera.schedario

import android.content.Context
import android.os.FileObserver
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import java.io.File

/** One pane: one folder, shown its own way, with its own place in the list. */
class Pane(ctx: Context, val side: Int, private val host: Host) : FrameLayout(ctx) {
    interface Host {
        val front: Front
        val hidden: Boolean
        val chosen: Set<String>
        fun look(path: String): Look?
        fun opened(p: Pane, i: Item)
        fun held(p: Pane, i: Item, cell: Cell): Boolean
        fun choose(p: Pane, i: Item)
        fun changed(p: Pane)
    }

    var path = ""; private set
    var items: List<Item> = emptyList(); private set
    var look = Look(); private set
    /** Android keeps this folder closed, or it has gone. */
    var shut = false; private set
    var loaded = false; private set
    private val places = HashMap<String, Int>()
    private var watch: FileObserver? = null
    private var turn = 0
    private var cols = 2

    /**
     * The hold is timed here, not by the list: Android's own forgets a hold when the list is set again
     * under the finger, as it is while drawers fill, and then takes the lift for a tap.
     */
    private var touched: String? = null; private var tx = 0f; private var ty = 0f; private var finger = false
    private val holding = Runnable {
        val was = touched ?: return@Runnable; val c = cellAt(tx, ty) ?: return@Runnable
        c.item?.takeIf { it.path == was }?.let { touched = null; host.held(this, it, c) }
    }
    private inner class Grid(c: Context) : GridView(c) {
        private val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop
        override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { finger = true; tx = e.x; ty = e.y; touched = cellAt(tx, ty)?.item?.path; removeCallbacks(holding); if (touched != null) postDelayed(holding, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
                android.view.MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.x - tx, e.y - ty) > slop) removeCallbacks(holding)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { finger = false; removeCallbacks(holding) }
                else -> removeCallbacks(holding)
            }
            return super.dispatchTouchEvent(e)
        }
    }

    val grid: GridView = Grid(ctx).apply {
        id = if (side == 0) R.id.pane_left else R.id.pane_right
        clipToPadding = false; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
        selector = android.graphics.drawable.ColorDrawable(0); stretchMode = GridView.STRETCH_COLUMN_WIDTH; isVerticalFadingEdgeEnabled = false
        setOnItemClickListener { _, _, n, _ -> items.getOrNull(n)?.let { host.opened(this@Pane, it) } }
        // From TalkBack or a keyboard there is no finger to carry with, so a long press chooses
        setOnItemLongClickListener { _, _, n, _ -> if (!finger) items.getOrNull(n)?.let { host.choose(this@Pane, it) }; true }
    }
    private val empty = ctx.text("", 16f, Kit.MUTED).apply { gravity = Gravity.CENTER; setPadding(ctx.px(36), 0, ctx.px(36), 0); visibility = View.GONE }

    private val rows = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(n: Int) = items[n]
        override fun getItemId(n: Int) = items[n].path.hashCode().toLong()
        override fun hasStableIds() = true
        override fun getView(n: Int, old: View?, parent: ViewGroup): View {
            val c = old as? Cell ?: Cell(context)
            val h = tall()
            if (c.layoutParams?.height != h) c.layoutParams = AbsListView.LayoutParams(-1, h)
            c.show(items[n], way(), host.front, n); c.chosen = items[n].path in host.chosen
            return c
        }
    }

    init {
        addView(grid, LayoutParams(-1, -1)); addView(empty, LayoutParams(-1, -2, Gravity.CENTER)); grid.adapter = rows
    }

    private val drawers get() = look.show == Show.GRID && items.isNotEmpty() && items.all { it.dir }
    fun way() = when { look.show == Show.LIST -> Cell.Way.ROW; drawers -> Cell.Way.DRAWER; else -> Cell.Way.TILE }

    /** As tall as it takes for every drawer to be in view at once, when they'll fit; never too small to read. */
    private fun tall(): Int = when (way()) {
        Cell.Way.ROW -> context.px(if (look.step == 0) 56 else if (look.step == 1) 64 else 76).coerceAtLeast((context.sp(16f) + context.sp(13.5f)).toInt() + context.px(26))
        Cell.Way.TILE -> (inner() - grid.horizontalSpacing * (cols - 1)) / cols
        Cell.Way.DRAWER -> {
            val n = (items.size + cols - 1) / cols; val room = grid.height - grid.paddingTop - grid.paddingBottom - grid.verticalSpacing * (n - 1)
            (room / n).coerceIn(context.px(94), context.px(if (look.step == 2) 210 else 168))
        }
    }

    private fun inner() = (grid.width - grid.paddingLeft - grid.paddingRight).coerceAtLeast(1)

    /** The columns and gaps for the room there is: called on every size, look or shape change. */
    fun fit() {
        if (grid.width == 0) return
        val dp = inner() / resources.displayMetrics.density
        val w = way()
        cols = when (w) {
            Cell.Way.ROW -> if (dp > 680) 2 else 1
            Cell.Way.TILE -> Math.round(dp / floatArrayOf(92f, 128f, 190f)[look.step]).coerceIn(2, 14)
            Cell.Way.DRAWER -> Math.round(dp / floatArrayOf(130f, 184f, 260f)[look.step]).coerceIn(1, 8)
        }
        val gap = context.px(if (w == Cell.Way.DRAWER) 11 else if (w == Cell.Way.TILE) 5 else 0)
        grid.verticalSpacing = gap; grid.horizontalSpacing = if (w == Cell.Way.ROW) context.px(if (cols > 1) 18 else 0) else gap
        grid.numColumns = cols; rows.notifyDataSetChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); post { fit() } }
    fun inset(l: Int, t: Int, r: Int, b: Int) { if (grid.paddingLeft != l || grid.paddingTop != t || grid.paddingRight != r || grid.paddingBottom != b) { grid.setPadding(l, t, r, b); post { fit() } } }

    /** Goes to a folder. Coming back to one already seen returns to the same place in it. */
    fun go(to: String, rise: Boolean = true) {
        if (path.isNotEmpty()) places[path] = grid.firstVisiblePosition
        val moved = to != path
        path = to; watchIt()
        if (moved) { loaded = false; items = emptyList(); rows.notifyDataSetChanged(); empty.visibility = GONE; host.changed(this) }
        load(if (moved) places[to] ?: 0 else null, moved && rise)
    }

    fun reload() = load(null, false)

    private fun load(at: Int?, rise: Boolean) {
        val mine = ++turn; val of = path
        Reader.folder(context, of, host.hidden) { l ->
            if (mine != turn || of != path) return@folder
            shut = l == null; loaded = true
            val all = l.orEmpty()
            val was = way()
            look = host.look(of) ?: Look.guess(all)
            items = Order.sort(all, look)
            if (way() != was) grid.adapter = rows
            fit()
            if (at != null) grid.setSelection(at)
            empty.text = when { shut -> "Android keeps this folder closed to other apps"; else -> "Nothing in here yet. Hold a file in the other pane and bring it over." }
            empty.setTextColor(Kit.MUTED); empty.visibility = if (items.isEmpty()) VISIBLE else GONE
            if (rise && android.animation.ValueAnimator.areAnimatorsEnabled()) { grid.translationY = context.px(26).toFloat(); grid.alpha = 0f; grid.animate().translationY(0f).alpha(1f).setDuration(Kit.QUICK).setInterpolator(Kit.ease).start() }
            host.changed(this)
        }
    }

    /** The look or the finish changed: the same files, set again. */
    fun again() {
        val was = way(); look = host.look(path) ?: Look.guess(items); items = Order.sort(items, look)
        if (way() != was) grid.adapter = rows
        fit(); host.changed(this)
    }
    fun refresh() { rows.notifyDataSetChanged() }

    /** Another app saved or removed something here: the pane keeps up, once the burst has passed. */
    private fun watchIt() {
        watch?.stopWatching()
        val soon = Runnable { reload() }
        watch = object : FileObserver(File(path), CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE) {
            override fun onEvent(e: Int, name: String?) { if (name?.startsWith(Hands.PART) == true) return; Reader.main.removeCallbacks(soon); Reader.main.postDelayed(soon, 350) }
        }.also { runCatching { it.startWatching() } }
    }
    fun rest() { watch?.stopWatching() }
    fun wake() { if (path.isNotEmpty()) { watchIt(); reload() } }

    fun cells() = (0 until grid.childCount).mapNotNull { grid.getChildAt(it) as? Cell }
    fun cellAt(x: Float, y: Float) = cells().firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
    fun bring(path: String) { val n = items.indexOfFirst { it.path == path }; if (n >= 0 && (n < grid.firstVisiblePosition || n > grid.lastVisiblePosition)) grid.setSelection(n) }
}
