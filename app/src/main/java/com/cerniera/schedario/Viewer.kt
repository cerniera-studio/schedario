package com.cerniera.schedario

import android.app.Activity
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pictures, videos and sounds, one at a time, in the folder's own order.
 *
 * This is the thing Schedario exists to get right (Mechack, 26 Dec 2026): sorted by date, swiping goes
 * by date; by size, by size; by name, by name. [list] is [Order.played] of the very list the folder is
 * showing, so the two can't differ. Closing returns to the picture last seen, not the one first opened.
 */
class Viewer(private val act: Activity, list: List<Item>, at: Int, private val calls: Calls) : FrameLayout(act) {
    interface Calls { fun closed(last: Item?); fun shown(i: Item); fun share(i: Item); fun bin(i: Item); fun details(i: Item); fun wall(i: Item); fun more(i: Item) }

    var list = list; private set
    var at = at; private set
    val item get() = list.getOrNull(at)
    private val d = resources.displayMetrics.density
    private val pages = HashMap<Int, Page>()
    private val stage = FrameLayout(act)
    private val audio = act.getSystemService(AudioManager::class.java)
    private val name = act.text("", 17f, Kit.Fixed.IVORY, 500).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }
    private val place = act.text("", 13.5f, 0xFFB9BDB4.toInt()).apply { isSingleLine = true; setPadding(0, act.px(2), 0, 0) }
    private val shutter = Knob(act, Ico.LOCK, "Lock the screen", false, -1) { lock(true) }
    private val head = LinearLayout(act).apply {
        gravity = Gravity.CENTER_VERTICAL; background = shade(true)
        addView(MarkView(act, Mark.BACK, "Close", false, Kit.Fixed.IVORY) { close() }, LinearLayout.LayoutParams(act.px(52), act.px(52)))
        addView(LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(place) }, LinearLayout.LayoutParams(0, -2, 1f)); addView(shutter, LinearLayout.LayoutParams(act.px(52), act.px(52)))
    }
    private val transport = Transport()
    private val film = Film()
    /** What can be done with it, in reach of a thumb, and Bin across a line from the rest. */
    private val wall = key(Mark.WALL, "Wallpaper", "Use as wallpaper") { calls.wall(it) }
    private val acts = LinearLayout(act).apply {
        gravity = Gravity.CENTER; listOf(key(Mark.SHARE, "Share", "Share") { calls.share(it) }, key(Mark.INFO, "Details", "Details") { calls.details(it) }, wall, key(Mark.MORE, "More", "More: rename, move, copy, print and open with") { calls.more(it) }).forEach { addView(it, LinearLayout.LayoutParams(0, act.px(56), 1f)) }
        addView(View(act).apply { setBackgroundColor(0x40F6F1E6) }, LinearLayout.LayoutParams(maxOf(1, act.px(1)), act.px(34)).apply { marginStart = act.px(6); marginEnd = act.px(6) }); addView(key(Mark.BIN, "Bin", "Move to the bin", 0xFFF0656A.toInt()) { calls.bin(it) }, LinearLayout.LayoutParams(0, act.px(56), 1f))
    }
    private fun key(m: Mark, w: String, says: String, ink: Int = Kit.Fixed.IVORY, f: (Item) -> Unit) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true; contentDescription = says; foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40F6F1E6), null, android.graphics.drawable.ColorDrawable(-1)); setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); item?.let(f) }
        addView(object : View(act) { val z = Paint(); val h = Path(); override fun onDraw(c: Canvas) = MarkView.draw(c, m, width / 2f, height / 2f, 23 * d, ink, z, h) }, LinearLayout.LayoutParams(act.px(27), act.px(26)))
        addView(act.text(w, 13f, ink, 500).apply { isSingleLine = true; gravity = Gravity.CENTER; setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }, LinearLayout.LayoutParams(-1, (act.sp(13f) * 1.45f).toInt()))
    }
    private val base = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; background = shade(false); isClickable = true; addView(transport, LinearLayout.LayoutParams(-1, -2)); addView(film, LinearLayout.LayoutParams(-1, act.px(56))); addView(acts, LinearLayout.LayoutParams(minOf(act.px(620), act.resources.displayMetrics.widthPixels), -2).apply { gravity = Gravity.CENTER_HORIZONTAL }) }
    private var bars = true
    /** Light on the left, sound on the right (Mechack, 31 Dec 2026: "no volume or brightness"): there with the controls, and wider under the finger. */
    private val glow = Level(Ico.SUN, "Brightness") { v -> act.window.attributes = act.window.attributes.apply { screenBrightness = (v * v).coerceIn(.004f, 1f) } }
    private val loud = Level(Ico.SOUND, "Volume") { v -> runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * most), 0) } }
    private val most by lazy { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    private val badge = act.text("", 17f, Kit.Fixed.IVORY, 500).apply { alpha = 0f; gravity = Gravity.CENTER; setPadding(act.px(20), act.px(11), act.px(20), act.px(11)); background = com.cerniera.kit.rounded(0xB30B100E.toInt(), act.px(24).toFloat()); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    /** What was just done, over what's open. */
    val low = FrameLayout(act)
    private val free = Pill(act, "Unlock", Ico.LOCK, Pill.How.FOIL, 54) { lock(false) }.apply { visibility = GONE }

    init {
        setBackgroundColor(-0x1000000); isClickable = true; isMotionEventSplittingEnabled = false
        addView(stage, LayoutParams(-1, -1)); addView(glow); addView(loud); addView(head, LayoutParams(-1, -2, Gravity.TOP)); addView(base, LayoutParams(-1, -2, Gravity.BOTTOM)); addView(badge, LayoutParams(-2, -2, Gravity.CENTER)); addView(low, LayoutParams(-1, -2, Gravity.BOTTOM)); addView(free, LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = act.px(90) })
        setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            head.setPadding(b.left + act.px(4), b.top + act.px(4), b.right + act.px(4), act.px(20)); base.setPadding(b.left + act.px(8), act.px(26), b.right + act.px(8), b.bottom + act.px(6)); i
        }
        glow.level = Math.sqrt(runCatching { android.provider.Settings.System.getInt(act.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255.0 }.getOrDefault(.4).coerceIn(0.0, 1.0)).toFloat(); turnTo(at); post { calm() }
    }

    /** One glass column: how bright, or how loud. */
    private inner class Level(val icon: Ico, val word: String, val set: (Float) -> Unit) : View(act) {
        private val p = Paint(); private var wide = 0f; private var anim: android.animation.ValueAnimator? = null; private var y0 = 0f; private var v0 = 0f; private var ended = false
        var level = .5f; set(v) { field = v.coerceIn(0f, 1f); contentDescription = "$word, ${Math.round(field * 100)}%"; invalidate() }
        var held = false; private set
        fun hold(on: Boolean) { if (held == on) return; held = on; anim?.cancel(); if (on) v0 = level; anim = android.animation.ValueAnimator.ofFloat(wide, if (on) 1f else 0f).setDuration(if (still) 0 else 200).apply { startDelay = if (on || still) 0 else 350; interpolator = Kit.ease; addUpdateListener { wide = it.animatedValue as Float; invalidate(); if (!bars) alpha = wide }; start() }; if (on) { visibility = VISIBLE; alpha = 1f } }
        /** [up]: how far the finger has gone from where it took hold, in px. */
        fun slide(up: Float) { level = v0 + up / (this@Viewer.height * .48f); set(level); val end = level == 0f || level == 1f; if (end && !ended) tick(); ended = end }
        init { isFocusable = true }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.SeekBar"
        override fun onInitializeAccessibilityNodeInfo(n: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(n); n.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); n.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD) }
        override fun performAccessibilityAction(a: Int, b: android.os.Bundle?): Boolean { val by = if (a == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) .1f else if (a == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) -.1f else return super.performAccessibilityAction(a, b); level += by; set(level); return true }
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean { when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); y0 = e.rawY; hold(true); tick() }; MotionEvent.ACTION_MOVE -> slide(y0 - e.rawY); MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { hold(false); calm() } }; return true }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height - 34 * d; val x = w / 2; val k = (5 + 13 * wide) * d; val top = 26 * d * wide; val r = RectF(x - k, top, x + k, h); val shape = Path().apply { addRoundRect(r, k, k, Path.Direction.CW) }
            p.reset(); p.isAntiAlias = true; p.color = 0x66101613; p.setShadowLayer(6 * d, 0f, 2 * d, 0x66000000); c.drawPath(shape, p); p.clearShadowLayer(); p.color = 0x33FFFFFF; c.drawPath(shape, p); p.color = -1; c.save(); c.clipPath(shape); val y = h - (h - top) * level; p.shader = android.graphics.LinearGradient(0f, y, 0f, h, 0xFFFBE6B2.toInt(), 0xFFB98A3C.toInt(), android.graphics.Shader.TileMode.CLAMP); c.drawRect(r.left, y, r.right, h, p); c.restore()
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x66FFFFFF; c.drawPath(shape, p); Ico.draw(c, icon, x, height - 14 * d + d, 22 * d, 0x90000000.toInt(), p); Ico.draw(c, icon, x, height - 14 * d, 22 * d, Kit.Fixed.IVORY, p)
            if (wide > .3f) { p.reset(); p.isAntiAlias = true; p.typeface = Kit.sans(act, 500); p.textSize = act.sp(17f); p.color = Kit.Fixed.IVORY; p.alpha = (wide * 255).toInt(); p.textAlign = Paint.Align.CENTER; p.setShadowLayer(4 * d, 0f, d, 0xC0000000.toInt()); c.drawText("${Math.round(level * 100)}", x, 17 * d, p) }
        }
    }
    private fun levels() {
        val top = head.bottom + act.px(4); val room = base.top - top; val high = minOf(room, act.px(230)).coerceAtLeast(act.px(110)); val w = act.px(58); val y = top + (room - high) / 2
        fun put(v: View, x: Int) { (v.layoutParams as LayoutParams).let { if (it.width != w || it.height != high || it.leftMargin != x || it.topMargin != y) { it.width = w; it.height = high; it.leftMargin = x; it.topMargin = y; it.gravity = Gravity.TOP or Gravity.START; v.requestLayout() } } }
        (low.layoutParams as LayoutParams).let { val m = maxOf(act.px(12), (width - act.px(480)) / 2); val b = height - base.top - act.px(14); if (it.bottomMargin != b || it.leftMargin != m) { it.bottomMargin = b; it.leftMargin = m; it.rightMargin = m; low.requestLayout() } }; put(glow, head.paddingLeft); put(loud, width - head.paddingRight - w)
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(ch, l, t, r, b); post { levels() } }

    /** Said in the middle of it, and gone again. */
    private fun badge(s: String, side: Int = 0, stay: Boolean = false) { badge.text = s; badge.translationX = side * width * .25f; badge.animate().cancel(); badge.alpha = 1f; if (!stay) badge.animate().alpha(0f).setStartDelay(550).setDuration(200).start() }

    /** While something plays, the controls leave by themselves. */
    private val quiet = Runnable { if (bars && pages[at]?.playing == true && !transport.busy && !glow.held && !loud.held) toggleBars() }
    private fun calm() { removeCallbacks(quiet); postDelayed(quiet, act.getSystemService(android.view.accessibility.AccessibilityManager::class.java).getRecommendedTimeoutMillis(3800, android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()) }

    /** Locked, a hand or a cushion can't stop it: one button, and only that, lets it go. */
    var locked = false; private set
    private val hide = Runnable { if (locked) free.animate().alpha(0f).setDuration(200).withEndAction { if (locked) free.visibility = INVISIBLE }.start() }
    private fun lock(on: Boolean) { locked = on; removeCallbacks(hide); free.animate().cancel(); if (on) { if (bars) toggleBars(); free.visibility = VISIBLE; free.alpha = 1f; postDelayed(hide, 2600) } else { free.visibility = GONE; if (!bars) toggleBars(); calm() } }
    /** Back: unlocks first, then closes. */
    fun back() { if (locked) lock(false) else close() }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (!locked) return super.dispatchTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { removeCallbacks(hide); free.animate().cancel(); free.visibility = VISIBLE; free.alpha = 1f; postDelayed(hide, 2600) }
        if (free.visibility == VISIBLE && e.x >= free.left && e.x < free.right && e.y >= free.top && e.y < free.bottom) { val x = MotionEvent.obtain(e).apply { offsetLocation(-free.left.toFloat(), -free.top.toFloat()) }; free.dispatchTouchEvent(x); x.recycle() }
        return true
    }

    private fun shade(top: Boolean) = android.graphics.drawable.GradientDrawable(if (top) android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM else android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xB3000000.toInt(), 0x73000000, 0))

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); stopGlide(); x = 0f; place(); post { sized() } }
    /** On the turned cover there's no height to spare for the strip, only for the picture. */
    private fun sized() { film.visibility = if (list.size > 1 && height > 480 * d) VISIBLE else GONE; (acts.layoutParams as LinearLayout.LayoutParams).width = minOf(act.px(620), width - base.paddingLeft - base.paddingRight); acts.requestLayout() }

    // ---- Turning from one to the next --------------------------------------------------------------

    private var x = 0f
    private var glide: Glide? = null; private var began = 0L; private var next = 0
    private val gap get() = 18 * d

    private fun turnTo(n: Int) {
        if (list.isEmpty()) { close(); return }
        at = n.coerceIn(0, list.size - 1); x = 0f
        pages.keys.filter { abs(it - at) > 1 }.forEach { k -> pages.remove(k)?.let { it.leave(); stage.removeView(it) } }
        for (k in listOf(at, at + 1, at - 1)) if (k in list.indices && k !in pages) pages[k] = Page(list[k]).also { stage.addView(it, LayoutParams(-1, -1)) }
        pages.forEach { (k, p) -> if (k != at) p.rest() }
        val i = list[at]; name.text = i.name; place.text = "${at + 1} of ${list.size} · ${Words.under(i)}"
        transport.follow(pages[at]); val plays = i.kind != Kind.IMAGE; loud.visibility = if (plays && bars) VISIBLE else GONE; shutter.visibility = if (plays) VISIBLE else GONE; if (plays) loud.level = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / most; wall.visibility = if (i.kind == Kind.IMAGE) VISIBLE else GONE; sized(); place(); calls.shown(i)
        announceForAccessibility("${i.name}, ${at + 1} of ${list.size}")
    }

    private fun place() = pages.forEach { (k, p) -> val w = width.toFloat() + gap; p.translationX = (k - at) * w + x; p.visibility = if (abs(p.translationX) < width) VISIBLE else INVISIBLE }.also { film.invalidate() }

    private val frame = object : Runnable {
        override fun run() {
            val g = glide ?: return; val s = (SystemClock.uptimeMillis() - began + 8) / 1000f
            if (g.done(s)) { glide = null; val n = next; if (n != at) turnTo(n) else { x = 0f; place() }; return }
            x = g.at(s); place(); postOnAnimation(this)
        }
    }
    private fun stopGlide() { removeCallbacks(frame); glide = null }
    private fun settle(to: Int, v: Float) {
        stopGlide(); next = to
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || width == 0) { if (to != at) turnTo(to) else { x = 0f; place() }; return }
        glide = Glide(x, (at - to) * (width + gap), v); began = SystemClock.uptimeMillis(); postOnAnimation(frame)
    }

    private var side: Level? = null; private var x0 = 0f; private var y0 = 0f; private var from = 0f; private var on = 0; private var pace: VelocityTracker? = null
    private val slop = ViewConfiguration.get(act).scaledTouchSlop

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pace?.recycle(); pace = VelocityTracker.obtain().apply { addMovement(e) }; x0 = e.x; y0 = e.y; on = 0
                if (glide != null) {
                    // Caught as it lands: the next picture is taken as the one in hand
                    val g = x; val n = next; stopGlide(); if (n != at) { val w = width + gap; val to = (at - n) * w; turnTo(n); x = g - to; place() }
                    from = x; on = 1; return true
                }
                from = x
            }
            MotionEvent.ACTION_POINTER_DOWN -> on = -1
            MotionEvent.ACTION_MOVE -> { pace?.addMovement(e); return begins(e) }
            // The lift can be the first sign of a very quick swipe
            MotionEvent.ACTION_UP -> if (begins(e)) { onTouchEvent(e); return true }
        }
        return false
    }

    private fun begins(e: MotionEvent): Boolean {
        if (on > 0) return true
        if (on < 0 || e.pointerCount > 1) return false
        val dx = e.x - x0; val dy = e.y - y0
        if (hypot(dx, dy) < slop) return false
        val p = pages[at]
        if (transport.busy || bars && y0 > base.top + act.px(20)) { on = -1; return false }
        if (p != null && p.zoomed) { on = -1; return false }
        val third = if (x0 < width * .33f) glow else if (x0 > width * .67f && item?.kind != Kind.IMAGE) loud else null
        on = if (abs(dx) > abs(dy)) 1 else if (third != null) 3 else if (dy > 0) 2 else -1; if (on == 3) { side = third; y0 = e.y; third!!.hold(true) }
        if (on == 1) x0 += if (dx > 0) slop else -slop
        return on > 0
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        pace?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (begins(e)) follow(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pace?.computeCurrentVelocity(1000, 12000f); val up = e.actionMasked == MotionEvent.ACTION_UP; if (up && begins(e)) follow(e)
                if (on == 1) {
                    val v = if (up) pace?.xVelocity ?: 0f else 0f; val w = width.toFloat()
                    val to = if (Glide.onward(abs(x), w, if (x < 0) -v else v, 360 * d)) at - (if (x > 0) 1 else -1) else at
                    settle(to.coerceIn(0, list.size - 1), v)
                } else if (on == 2) { if (up && (stage.translationY > 110 * d || (pace?.yVelocity ?: 0f) > 900 * d)) close() else { stage.animate().translationY(0f).setDuration(Kit.QUICK).setInterpolator(Kit.ease).start(); background?.alpha = 255 } }
                if (on == 3) side?.hold(false); on = 0; calm()
            }
        }
        return true
    }

    private fun follow(e: MotionEvent) {
        if (on == 1) {
            val raw = from + e.x - x0; val end = raw > 0 && at == 0 || raw < 0 && at == list.size - 1
            x = if (end) Glide.give(raw, width.toFloat()) else raw; place()
        } else if (on == 3) side?.slide(y0 - e.y) else { val dy = (e.y - y0).coerceAtLeast(0f); stage.translationY = dy; background?.alpha = (255 * (1 - dy / height)).toInt().coerceIn(60, 255) }
    }

    override fun onKeyDown(k: Int, e: android.view.KeyEvent) = when (k) {
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { step(1); true }
        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { step(-1); true }
        android.view.KeyEvent.KEYCODE_SPACE -> { pages[at]?.toggle(); true }
        else -> super.onKeyDown(k, e)
    }
    fun step(by: Int) { if (at + by in list.indices) settle(at + by, 0f) }

    private fun toggleBars() { bars = !bars; if (bars) calm(); val plays = item?.kind != Kind.IMAGE; listOfNotNull(head, base, glow, loud.takeIf { plays }).forEach { v -> v.animate().alpha(if (bars) 1f else 0f).setDuration(Kit.QUICK).withStartAction { if (bars) v.visibility = VISIBLE }.withEndAction { if (!bars) v.visibility = INVISIBLE }.start() } }

    /** The one showing has gone (binned): on to the next, or the last. */
    fun gone(i: Item) {
        val n = list.indexOfFirst { it.path == i.path }; if (n < 0) return
        list = list.filterIndexed { k, _ -> k != n }
        pages.values.forEach { it.leave(); stage.removeView(it) }; pages.clear(); turnTo(if (n < at) at - 1 else at)
    }

    /** It has a new name, and is otherwise the same: it stays where it is. */
    fun swap(was: Item, now: Item) { val n = list.indexOfFirst { it.path == was.path }; if (n < 0) return; list = list.toMutableList().also { it[n] = now }; pages.remove(n)?.let { it.leave(); stage.removeView(it) }; turnTo(at) }

    /** The rest of the folder, small, under the one that's open. A finger along it runs through them. */
    private inner class Film : View(act) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF(); private val src = android.graphics.Rect(); private var gx = 0f; private var from = 0f; private var slid = false; private var pos = -1f
        private val step = 42 * d
        init { contentDescription = "The other pictures here"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val mid = if (pos >= 0) pos else at - (if (width > 0) x / (this@Viewer.width + gap) else 0f); val n = (width / step / 2).toInt() + 1; val h = 44 * d; val y = (height - h) / 2
            for (k in maxOf(0, mid.toInt() - n)..minOf(list.size - 1, mid.toInt() + n + 1)) {
                val i = list[k]; val near = (1 - abs(k - mid)).coerceIn(0f, 1f); val cx = width / 2f + (k - mid) * step; val w = (step - 3 * d) / 2 + near * 3 * d; r.set(cx - w, y - near * 2 * d, cx + w, y + h + near * 2 * d); val b = Reader.ready(i, 192); if (b == null) Reader.picture(act, i, 192) { if (it != null) invalidate() }
                val s = if (near < .5f) c.saveLayerAlpha(r, 150) else c.save(); Thing.draw(c, i, b, r, src, p); c.restoreToCount(s); if (near > .5f) { p.reset(); p.color = Kit.Fixed.CHAMPAGNE; c.drawRect(r.left, r.bottom + 2 * d, r.right, r.bottom + 4 * d, p) }
            }
        }
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { stopGlide(); x = 0f; place(); gx = e.x; from = at.toFloat(); slid = false; parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> if (slid || abs(e.x - gx) > slop) { slid = true; pos = (from - (e.x - gx) / step).coerceIn(0f, list.size - 1f); val n = Math.round(pos); if (n != at) { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); turnTo(n) }; invalidate() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!slid && e.actionMasked == MotionEvent.ACTION_UP) { val n = Math.round(at + (e.x - width / 2f) / step).coerceIn(0, list.size - 1); if (n != at) turnTo(n) }; pos = -1f; invalidate() }
            }
            return true
        }
    }

    private var shut = false
    fun close() { if (shut) return; shut = true; removeCallbacks(quiet); act.window.attributes = act.window.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }; stopGlide(); pages.values.forEach { it.leave() }; calls.closed(item) }
    fun pause() = pages.values.forEach { it.rest() }
    /** The phone's own volume keys move the column too. */
    private fun heard() { if (!loud.held) loud.level = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / most }

    // ---- One of them ---------------------------------------------------------------------------------

    private inner class Page(val item: Item) : FrameLayout(act), TextureView.SurfaceTextureListener {
        private var pic: Drawable? = null; private var failed = false
        private var player: MediaPlayer? = null; private var surface: Surface? = null; private var texture: TextureView? = null
        private var ready = false; private var wants = false; private var vw = 0; private var vh = 0
        private var zoom = 1f; private var ox = 0f; private var oy = 0f; private val m = Matrix(); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val zoomed get() = zoom > 1.01f
        val length get() = if (ready) player?.duration ?: 0 else 0
        val spot get() = if (ready) runCatching { player?.currentPosition ?: 0 }.getOrDefault(0) else 0
        val playing get() = runCatching { player?.isPlaying == true }.getOrDefault(false)

        init {
            setWillNotDraw(false); isClickable = true; contentDescription = item.name
            if (item.kind == Kind.IMAGE) decode() else Reader.picture(act, item, 720) { b -> if (b != null && pic == null) { pic = android.graphics.drawable.BitmapDrawable(resources, b); invalidate() } }
            if (item.kind == Kind.VIDEO) texture = TextureView(act).also { it.surfaceTextureListener = this; it.alpha = 0f; addView(it, LayoutParams(-1, -1)) }
        }

        /** Sharp enough to zoom into, without holding more than the phone can show. */
        private fun decode() = decoding.execute {
            val r = runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(File(item.path))) { dec, info, _ -> val big = maxOf(info.size.width, info.size.height); if (big > 4096) { val k = 4096f / big; dec.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) } } }
            Reader.main.post { if (!isAttachedToWindow && parent == null) return@post; pic = r.getOrNull(); failed = pic == null; pic?.callback = this; (pic as? Animatable)?.start(); invalidate() }
        }
        override fun verifyDrawable(who: Drawable) = who === pic || super.verifyDrawable(who)

        override fun onDraw(c: Canvas) {
            val g = pic; val w = width.toFloat(); val h = height.toFloat()
            if (item.kind == Kind.AUDIO) { sleeve(c, w, h); return }
            if (g == null) { if (failed) { p.reset(); p.isAntiAlias = true; p.color = 0xFFB9BDB4.toInt(); p.textSize = act.sp(16f); p.typeface = Kit.sans(act); p.textAlign = Paint.Align.CENTER; c.drawText("This picture couldn't be opened", w / 2, h / 2, p) }; return }
            if (texture?.alpha == 1f) return
            val iw = g.intrinsicWidth.toFloat(); val ih = g.intrinsicHeight.toFloat(); val k = minOf(w / iw, h / ih) * zoom
            m.setScale(k, k); m.postTranslate((w - iw * k) / 2 + ox, (h - ih * k) / 2 + oy)
            c.save(); c.concat(m); g.setBounds(0, 0, iw.toInt(), ih.toInt()); if (g is android.graphics.drawable.BitmapDrawable) g.isFilterBitmap = true; g.draw(c); c.restore()
        }

        /** A sound has a cover, or a record of its own. */
        private fun sleeve(c: Canvas, w: Float, h: Float) {
            val s = minOf(w * .74f, h * .52f, 420 * d); val r = RectF((w - s) / 2, (h - s) / 2 - h * .04f, (w + s) / 2, (h + s) / 2 - h * .04f)
            c.save(); c.clipPath(Path().apply { addRoundRect(r, 12 * d, 12 * d, Path.Direction.CW) })
            val g = pic; if (g != null) { val k = maxOf(s / g.intrinsicWidth, s / g.intrinsicHeight); val gw = g.intrinsicWidth * k; val gh = g.intrinsicHeight * k; g.setBounds((r.centerX() - gw / 2).toInt(), (r.centerY() - gh / 2).toInt(), (r.centerX() + gw / 2).toInt(), (r.centerY() + gh / 2).toInt()); g.draw(c) } else Art.draw(c, r, Kind.AUDIO, item.name.hashCode(), p)
            c.restore()
        }

        // Pinch and double tap to look closer; a tap clears the screen of everything but the picture
        private val pinch = ScaleGestureDetector(act, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(g: ScaleGestureDetector): Boolean { if (item.kind == Kind.AUDIO) return true; near(zoom * g.scaleFactor, g.focusX, g.focusY); return true }
            override fun onScaleEnd(g: ScaleGestureDetector) { if (zoom < 1f) near(1f, 0f, 0f) }
        })
        private val taps = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { toggleBars(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                // Either side of a film or a song is ten seconds that way; the middle plays and pauses
                if (item.kind != Kind.IMAGE) { val s = if (e.x < width * .36f) -1 else if (e.x > width * .64f) 1 else 0; if (s == 0 || length == 0) toggle() else { seek((spot + s * 10_000).coerceIn(0, maxOf(0, length - 500))); badge(if (s > 0) "10 s on" else "10 s back", s); tick(); transport.tell() }; return true }
                val a = zoom; val b = if (zoomed) 1f else 2.6f
                android.animation.ValueAnimator.ofFloat(a, b).setDuration(Kit.QUICK).apply { interpolator = Kit.ease; addUpdateListener { near(it.animatedValue as Float, e.x, e.y) } }.start(); return true
            }
            override fun onLongPress(e: MotionEvent) { if (item.kind != Kind.IMAGE && playing) { fast = true; tick(); this@Viewer.requestDisallowInterceptTouchEvent(true); if (bars) toggleBars(); runCatching { player?.let { it.playbackParams = it.playbackParams.setSpeed(2f) } }; badge("2× while you hold", 0, true) } }
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean { if (zoomed) { ox -= dx; oy -= dy; hold(); film(); invalidate() }; return true }
        })
        private var fast = false
        private fun slow() { if (!fast) return; fast = false; runCatching { player?.let { it.playbackParams = it.playbackParams.setSpeed(1f) } }; badge("2×", 0) }
        private fun near(to: Float, fx: Float, fy: Float) { val z = to.coerceIn(.8f, 9f); val k = z / zoom; val cx = fx - width / 2f; val cy = fy - height / 2f; ox = cx - (cx - ox) * k; oy = cy - (cy - oy) * k; zoom = z; if (z <= 1f) { ox = 0f; oy = 0f } else hold(); film(); invalidate() }
        /** A film is looked closer at as a picture is. */
        private fun film() { texture?.let { it.scaleX = zoom; it.scaleY = zoom; it.translationX = ox; it.translationY = oy } }
        private fun hold() { val gw = if (vw > 0) vw else pic?.intrinsicWidth ?: return; val gh = if (vh > 0) vh else pic?.intrinsicHeight ?: return; val k = minOf(width.toFloat() / gw, height.toFloat() / gh) * zoom; val mx = maxOf(0f, (gw * k - width) / 2); val my = maxOf(0f, (gh * k - height) / 2); ox = ox.coerceIn(-mx, mx); oy = oy.coerceIn(-my, my) }
        override fun onTouchEvent(e: MotionEvent): Boolean { pinch.onTouchEvent(e); if (!pinch.isInProgress) taps.onTouchEvent(e); if (zoomed) parent?.requestDisallowInterceptTouchEvent(true); if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) slow(); return true }

        // ---- Playing ----
        fun toggle() { if (item.kind == Kind.IMAGE) return; if (playing) { player?.pause(); wants = false; quietFocus() } else { wants = true; if (ready) begin() else prepare() }; transport.tell() }
        private fun prepare() {
            if (player != null) return
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(if (item.kind == Kind.VIDEO) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setOnPreparedListener { ready = true; vw = videoWidth; vh = videoHeight; shape(); if (wants) begin(); transport.tell() }
                setOnVideoSizeChangedListener { _, a, b -> vw = a; vh = b; shape() }
                setOnCompletionListener { wants = false; quietFocus(); transport.tell() }
                setOnErrorListener { _, _, _ -> ready = false; wants = false; transport.say("This couldn't be played here"); player?.release(); player = null; transport.tell(); true }
                surface?.let { setSurface(it) }
                runCatching { setDataSource(item.path); prepareAsync() }.onFailure { transport.say("This couldn't be played here"); release(); player = null }
            }
        }
        private fun begin() { if (!askFocus(this)) return; player?.start(); texture?.animate()?.alpha(1f)?.setDuration(90)?.withEndAction { invalidate() }?.start(); transport.tell(); calm() }
        fun seek(ms: Int) { if (!ready) { prepare(); return }; player?.seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST) }
        private fun shape() { val t = texture ?: return; if (vw == 0 || width == 0) return; val k = minOf(width.toFloat() / vw, height.toFloat() / vh); t.setTransform(Matrix().apply { setScale(vw * k / width, vh * k / height, width / 2f, height / 2f) }) }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); zoom = 1f; ox = 0f; oy = 0f; film(); post { shape() } }
        fun rest() { if (playing) { player?.pause(); wants = false; quietFocus() }; zoom = 1f; ox = 0f; oy = 0f; film(); invalidate(); transport.tell() }
        fun leave() { wants = false; if (playing) quietFocus(); player?.release(); player = null; ready = false; surface?.release(); surface = null; (pic as? Animatable)?.stop() }
        override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { surface = Surface(s); player?.setSurface(surface); shape() }
        override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { shape() }
        override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { player?.setSurface(null); surface?.release(); surface = null; return true }
        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
    }

    // ---- Sharing the speaker -----------------------------------------------------------------------------

    private var focus: AudioFocusRequest? = null
    /** Music playing elsewhere pauses for this, and this pauses for a call. */
    private fun askFocus(p: Page): Boolean {
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).setOnAudioFocusChangeListener { if (it < 0 && p.playing) p.toggle() }.build()
        quietFocus(); focus = f; return audio.requestAudioFocus(f) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }
    private fun quietFocus() { focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null }

    /** Play, how far, how long, and a line to drag along. Only for what plays. */
    private inner class Transport : LinearLayout(act) {
        private var page: Page? = null
        val used get() = page != null && page?.item?.kind != Kind.IMAGE
        var busy = false; private set
        private val play = MarkView(act, Mark.PLAY, "Play", true) { page?.toggle() }
        private val spent = act.text("0:00", 13.5f, Kit.Fixed.IVORY, 500); private val whole = act.text("", 13.5f, 0xFFB9BDB4.toInt(), 500)
        private val line = object : View(act) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG); var k = 0f
            init { contentDescription = "How far through" }
            override fun onDraw(c: Canvas) { val y = height / 2f; val a = 9 * d; val b = width - 9 * d; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 4 * d; p.color = 0x40F6F1E6; c.drawLine(a, y, b, y, p); p.color = Kit.Fixed.CHAMPAGNE; val x = a + (b - a) * k; c.drawLine(a, y, x, y, p); c.drawCircle(x, y, (if (busy) 9 else 7) * d, p) }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                val f = page ?: return false
                when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { busy = true; parent.requestDisallowInterceptTouchEvent(true); k = ((e.x - 9 * d) / (width - 18 * d)).coerceIn(0f, 1f); f.seek((f.length * k).toInt()); spent.text = Words.time((f.length * k).toInt()); invalidate() }; else -> { busy = false; invalidate() } }
                return true
            }
        }
        init {
            gravity = Gravity.CENTER_VERTICAL; setPadding(act.px(8), 0, act.px(8), act.px(4))
            addView(play, LayoutParams(act.px(56), act.px(56))); addView(spent, LayoutParams(-2, -2).apply { marginStart = act.px(8) }); addView(line, LayoutParams(0, act.px(48), 1f).apply { marginStart = act.px(4); marginEnd = act.px(4) }); addView(whole)
        }
        private val beat = object : Runnable { override fun run() { heard(); tell(); if (page?.playing == true) postDelayed(this, 250) } }
        fun follow(p: Page?) { page = p; visibility = if (used) VISIBLE else GONE; line.k = 0f; tell() }
        fun say(s: String) { whole.text = s }
        fun tell() {
            val f = page ?: return; if (!used) return
            play.show(if (f.playing) Mark.PAUSE else Mark.PLAY, if (f.playing) "Pause" else "Play")
            if (!busy && f.length > 0) { line.k = f.spot.toFloat() / f.length; spent.text = Words.time(f.spot); whole.text = Words.time(f.length); line.invalidate() }
            removeCallbacks(beat); if (f.playing) postDelayed(beat, 250)
        }
    }

    companion object { private val decoding = Executors.newFixedThreadPool(2) }
}
