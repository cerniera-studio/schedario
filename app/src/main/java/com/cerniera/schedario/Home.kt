package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha
import java.time.LocalTime
import kotlin.math.abs

private const val REST = "Month by month"
private const val HINT = "Each swell is a month’s files"

private fun Paint.fresh() { reset(); isAntiAlias = true }

/**
 * The first page (Mechack, 31 Dec 2026, from the design he approved: "Yes!!! This is what I'm talking about"): a
 * greeting and what's new, free space as a leaf, six folders in their own materials, when the phone filled up
 * as one ribbon of light, and the bin as a hollow that sinks with what's in it. Everything on it is live: it is drawn from the phone's own files.
 */
class Home(ctx: Context, private val calls: Calls) : ViewGroup(ctx) {
    interface Calls { fun go(to: String, from: View?); fun find(); fun settings(); fun empty() }
    private val d = resources.displayMetrics.density
    /** Clear of the phone's own bars; what the dock covers at the foot; how high the page can be seen; whether the rail stands beside it. */
    var safe = Rect(); var foot = 0; var room = 0; var rail = false

    private inner class Hail(c: Context) : View(c) {
        var a = ""; var b = ""; var size = 38f
        init { isClickable = true; isFocusable = true; isAccessibilityHeading = true; setOnClickListener { tick(); calls.go(Sets.RECENT, null) } }
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        override fun onMeasure(w: Int, h: Int) { val x = MeasureSpec.getSize(w); setMeasuredDimension(x, maxOf(context.px(56), (context.sp(size) * 1.12f + context.sp(15.5f) * 1.35f + 4 * d).toInt())) }
        override fun onDraw(c: Canvas) {
            val t = context.whole(a, size, width.toFloat(), Tint.ink, display = true, least = 22f); val s = context.whole(b, 15.5f, width - 26 * d, if (isPressed) Tint.champ else Tint.mute); var y = -t.fontMetrics.ascent * .92f; c.drawText(a, 0f, y, t); y += t.fontMetrics.descent * .8f - s.ascent() + 3 * d; c.drawText(b, 0f, y, s)
            Ico.draw(c, Ico.GO, s.measureText(b) + 15 * d, y + (s.ascent() + s.descent()) / 2, 17 * d, Tint.champ, p)
        }
        private val p = Paint()
    }
    private val hail = Hail(ctx); private val gear = Knob(ctx, Ico.DOTS, "Settings") { calls.settings() }; private val ask = Pill(ctx, "Search files", Ico.FIND, Pill.How.GLASS) { calls.find() }

    /** How much is free, and the leaf it is. */
    inner class Spare(c: Context) : View(c), Filling {
        override var shown = -1L; private var anim: android.animation.ValueAnimator? = null; private val now get() = if (shown >= 0) shown else Phone.free(); var left = 0f
        private fun share() = (now.toDouble() / maxOf(1L, Phone.whole())).toFloat()
        override fun heart() = Frond.heart(width / d, height / d, share()).let { it.first * d to it.second * d }
        fun tell() { val (a, b) = Phone.left(); contentDescription = "$a $b of ${whole()}"; invalidate() }
        private fun whole() = "${Math.round(Phone.whole() / 1e9)} GB"
        /** Space given back is seen coming back. */
        override fun climb(from: Long) { val to = Phone.free(); if (still || to <= from) { tell(); return }; anim?.cancel(); anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(1100).apply { interpolator = Kit.ease; addUpdateListener { val k = it.animatedValue as Float; shown = if (k >= 1f) -1 else (from + (to - from) * k).toLong(); invalidate() }; start() }; tell() }
        override fun onDraw(c: Canvas) {
            val (a, b) = Phone.left(now); val u = b.substringBefore(' '); val big = context.whole(a, if (width < 330 * d) 54f else 66f, width * .42f, Tint.ink, display = true, least = 40f); val unit = context.ink(context.sp(27f), Tint.ink, 400, true); val y = 6 * d - big.fontMetrics.ascent * .84f
            c.drawText(a, left, y, big); c.drawText(u, left + big.measureText(a) + 7 * d, y, unit); val s = context.whole("free of ${whole()}", 14.5f, width * .5f, Tint.mute);
            // The leaf begins clear of the figure, however large it's set
            c.save(); c.scale(d, d); Frond.draw(c, width / d, height / d, share(), (left + maxOf(big.measureText(a) + unit.measureText(u) + 7 * d, s.measureText("free of ${whole()}"))) / d - 4, cap = if (rail || width > 560 * d) 43f else (height / d * .70f - 36).coerceIn(24f, 43f)); c.restore(); c.drawText("free of ${whole()}", left, y + 5 * d - s.ascent(), s)
        }
    }
    val leaf = Spare(ctx); private val make = Pill(ctx, "Make room", Ico.GO, Pill.How.PLAIN, 48, 16f) { calls.go(Sets.ROOM, null) }
    private val head = ctx.text("Your folders", 24f, Kit.INK, displayFace = true).apply { isSingleLine = true; isAccessibilityHeading = true }; private val all = Pill(ctx, "View all", Ico.GO, Pill.How.PLAIN, 48) { calls.go(Reader.HOME.path, null) }

    /** One of the six, in its material's own best view: its name, what it weighs and its share of the phone stand inside it. */
    inner class Tile(c: Context, val s: Skin, val to: String) : View(c) {
        var a = ""; var b = ""; var part = ""; var now = false; /** How much of it is bare material, over the words. */ var deep = 100f; /** Its share of what's used. */ var share = 0f; var two = true; private var press = 0f; private var anim: android.animation.ValueAnimator? = null
        init { isClickable = true; isFocusable = true; setOnClickListener { tick(); calls.go(to, this) } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun drawableStateChanged() { super.drawableStateChanged(); val t = if (isPressed) 1f else 0f; anim?.cancel(); if (still) { press = t; invalidate() } else anim = android.animation.ValueAnimator.ofFloat(press, t).setDuration(if (isPressed) 90 else 260).apply { addUpdateListener { press = it.animatedValue as Float; invalidate() }; start() } }
        fun words() = (context.sp(16.5f) * 1.25f + context.sp(14f) * 1.3f + (if (two) context.sp(13f) * 1.3f else 0f) + 22 * d).toInt()
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (deep * d).toInt() + words())
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); c.save(); val k = 1 - .035f * press; c.scale(k, k, w / 2, h / 2); c.save(); c.scale(d, d); val t = tilt; val at = IntArray(2); getLocationInWindow(at); val far = ((at[0] + w / 2) / resources.displayMetrics.widthPixels - .5f) * .7f + (at[1] / d - 420) / 1400f
            Folder.draw(c, w / d, h / d, s, null, inner = true, melt = true, words = deep, now = now, lx = ((t?.x ?: 0f) + far * .55f).coerceIn(-1.3f, 1.3f), ly = t?.y ?: 0f, shine = t?.shine ?: .26f); c.restore()
            // Name; then what it weighs, with its share at the far edge; then how many. The share is a line of the material's own light along the foot
            val x = 13 * d; val e = w - 12 * d; val room = e - x; var y = deep * d; val soft = 0xFFD2D0C4.toInt()
            val n = context.whole(s.word, 16.5f, room, 0xFFF6F1E6.toInt(), 500); y -= n.ascent(); c.drawText(s.word, x, y, n)
            var z = 14f; var q = context.whole(a, z, room, soft); var r = context.ink(context.sp(z), s.lit, 500); while (part.isNotEmpty() && z > 10f && q.measureText(a) + r.measureText(part) + 6 * d > room) { z -= .5f; q = context.ink(context.sp(z), soft); r = context.ink(context.sp(z), s.lit, 500) }; y += n.descent() - q.ascent(); c.drawText(a, x, y, q); if (part.isNotEmpty()) c.drawText(part, e - r.measureText(part), y, r)
            if (two) { val o = context.whole(b, 13f, room, soft); y += q.descent() - o.ascent(); c.drawText(b, x, y, o) }
            val by = h - 9.5f * d; p.fresh(); p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 2.2f * d; p.color = 0x26FFFFFF; c.drawLine(x + d, by, e - d, by, p)
            if (share > 0f) { p.color = s.lit; p.setShadowLayer(5 * d, 0f, 0f, withAlpha(s.lit, .7f)); c.drawLine(x + d, by, x + d + (e - x - 2 * d) * share.coerceIn(.012f, 1f), by, p); p.clearShadowLayer() }
            c.restore(); if (isFocused) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Tint.champ; c.drawRoundRect(-3 * d, -3 * d, w + 3 * d, h + 3 * d, 21 * d, 21 * d, p) }
        }
        private val p = Paint()
    }
    var tilt: Tilt? = null
    val tiles = listOf(Tile(ctx, Skin.PHOTOS, Sets.PHOTOS), Tile(ctx, Skin.FILMS, Sets.FILMS), Tile(ctx, Skin.MUSIC, Sets.MUSIC), Tile(ctx, Skin.DOCUMENTS, Sets.PAPERS), Tile(ctx, Skin.DOWNLOADS, "${Reader.HOME.path}/Download"), Tile(ctx, Skin.APPS, Sets.ALL_APPS))
    fun lean() { if (isShown) tiles.forEach { it.invalidate() } }

    /** When the phone filled up: the wave, a light that runs along it once, and a place to touch for each month. */
    inner class Band(c: Context) : ViewGroup(c) {
        private val still0 = Still { invalidate() }; private var r: Ribbon? = null; private var key = ""; private val p = Paint(); private var wave = emptyList<Sets.Swell>(); private var began = 0L; private var due = true
        /** How far in the words keep, either side; the light runs the whole width. */
        var near = 0; var far = 0; private val keys by lazy { List(12) { Key(context).also { addView(it) } } }
        private inner class Key(c: Context) : View(c) {
            var to = ""; init { isClickable = true; isFocusable = true; setOnClickListener { tick(); calls.go(to, null) } }
            override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
            override fun drawableStateChanged() { super.drawableStateChanged(); this@Band.invalidate() }
        }
        init { setWillNotDraw(false); clipChildren = false; keys.size }

        // A tap opens a month. A finger that rests on the wave can then run along it: the month under it stands out and
        // says what came in it, and lifting opens that one. A quick sideways swipe still turns the panels
        private val kept = c.getSharedPreferences("schedario", Context.MODE_PRIVATE)
        /** He has used it once, so it needn't say what it is. */
        var known = kept.getBoolean("wave.known", false); private set
        private var at = -1; private var out = 0f; private var fade: android.animation.ValueAnimator? = null; private var x0 = 0f; private var y0 = 0f; private var mine = false; private var waited = 0
        val held get() = wave.getOrNull(at)
        fun full(s: Sets.Swell) = if (s.files == 0) (if (known()) "Nothing came in" else "Still reading") else "${Words.size(s.size)}, ${Words.count(s.files, "file")}" + if (s.mostly != Sets.REST) ", mostly ${Sets.names.getValue(s.mostly).lowercase()}" else ""
        fun ink(s: Sets.Swell) = wave.indexOf(s).let { i -> if (!Kit.dark || i < 1 || s.files == 0) Tint.mute else r?.lit(i) ?: Tint.mute }
        private val show = Runnable { on(index(x0)) }
        private val hold = object : Runnable { override fun run() { if (waited++ < 2) postOnAnimation(this) else { mine = true; parent?.requestDisallowInterceptTouchEvent(true); tick() } } }
        private fun index(x: Float) = r?.spans?.indexOfFirst { x >= it.first * d && x < it.second * d }?.takeIf { it >= 0 } ?: if (x < near) 0 else wave.size - 1
        private fun on(i: Int) { if (i == at) return; if (i >= 0 && at >= 0) tick(); val was = at; if (i >= 0) { at = i; if (was < 0) ease(1f) } else ease(0f) { at = -1; when0.tell() }; when0.tell(); invalidate() }
        private fun ease(to: Float, then: () -> Unit = {}) { fade?.cancel(); if (still) { out = to; then(); invalidate(); return }; var cut = false; fade = android.animation.ValueAnimator.ofFloat(out, to).setDuration(if (to > 0) 130 else 260).apply { addUpdateListener { out = it.animatedValue as Float; invalidate() }; addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationCancel(a: android.animation.Animator) { cut = true }; override fun onAnimationEnd(a: android.animation.Animator) { if (!cut) then() } }); start() } }
        private fun stop() { removeCallbacks(show); removeCallbacks(hold); mine = false }
        override fun onInterceptTouchEvent(e: android.view.MotionEvent) = e.actionMasked == android.view.MotionEvent.ACTION_DOWN && r != null && wave.isNotEmpty()
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { stop(); x0 = e.x; y0 = e.y; waited = 0; postDelayed(show, 80); postDelayed(hold, 190) }
                android.view.MotionEvent.ACTION_MOVE -> { if (!mine && kotlin.math.hypot(e.x - x0, e.y - y0) > android.view.ViewConfiguration.get(context).scaledTouchSlop) { removeCallbacks(hold); if (abs(e.x - x0) > abs(e.y - y0)) mine = true else { removeCallbacks(show); on(-1); return true } }
                    // Drawn well clear of the wave, the finger has changed its mind
                    if (mine) { removeCallbacks(show); on(if (e.y < -56 * d || e.y > height + 40 * d) -1 else index(e.x)) } }
                android.view.MotionEvent.ACTION_UP -> { val far = mine && (e.y < -56 * d || e.y > height + 40 * d) || !mine && kotlin.math.hypot(e.x - x0, e.y - y0) > 24 * d; stop(); if (far) { on(-1); return true }; val i = index(e.x); on(i); if (!known) { known = true; kept.edit().putBoolean("wave.known", true).apply() }; keys.getOrNull(i)?.performClick(); on(-1) }
                android.view.MotionEvent.ACTION_CANCEL -> { stop(); on(-1) }
            }
            return true
        }
        /** As many months as there's width to touch and read, never the same month of two years. */
        private fun many(w: Int) = ((w - near - far) / d / (60 * kotlin.math.sqrt(context.sp(1f) / d))).toInt().coerceIn(4, 12)
        fun tall() = ((Ribbon.HIGH + 3) * d + context.sp(14.5f) * 1.22f + context.sp(13f) * 1.3f).toInt()
        fun tell() { if (width > 0) lay(); invalidate() }
        private fun known() = Phone.read || Phone.lots.keys.any { it.startsWith(Sets.MONTH) }
        private fun say(s: Sets.Swell) = if (s.files == 0) (if (known()) "None" else "") else Words.size(s.size)
        fun again() { due = true; began = 0L; invalidate() }
        private fun lay() {
            wave = Sets.wave(Phone.lots, many(width) - 1); val w = width / d; val k = "$w|$near|$far|${wave.joinToString { "${it.id}${it.size / 5_000_000}${it.mostly}" }}|${Kit.dark}"
            if (k != key) { key = k; r = Ribbon(w, wave, near / d, far / d) }; val q = r!!; val n = Kit.dark
            keys.forEachIndexed { i, v -> val s = wave.getOrNull(i); if (s == null) v.layout(0, 0, 0, 0) else { val (a, b) = q.spans[i]; v.layout((a * d).toInt(), 0, (b * d).toInt(), height); v.to = s.id; v.contentDescription = "${Sets.name(s.id)}, ${say(s).ifEmpty { "reading" }}" + if (i > 0 && s.files > 0 && s.mostly != Sets.REST) ", mostly ${Sets.names.getValue(s.mostly).lowercase()}" else "" } }
            val o = Ribbon.PAD; still0.ask(k, (width + 2 * o * d).toInt(), ((Ribbon.HIGH + 2 * o) * d).toInt()) { it.scale(d, d); it.translate(o, o); q.paint(it, n) }
        }
        override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), tall()); keys.forEach { it.measure(0, 0) } }
        override fun onLayout(c: Boolean, a: Int, b: Int, e: Int, f: Int) { lay() }
        override fun onDraw(c: Canvas) {
            val q = r ?: return; val o = Ribbon.PAD * d; val b = still0.b
            if (b != null) { p.fresh(); p.isFilterBitmap = true; val all = RectF(-o, -o, width + o, Ribbon.HIGH * d + o)
                // Under a finger the rest of the wave falls back; each month meets the next at a waist, so the join isn't seen
                if (out > 0f && at in q.spans.indices) { p.alpha = (255 * (1 - .62f * out)).toInt(); c.drawBitmap(b, null, all, p); p.alpha = 255; val g = (q.spans[at].second - q.spans[at].first) * d * .34f; val l = q.spans[at].first * d - g; val e = q.spans[at].second * d + g; val s = c.saveLayerAlpha(l, -o, e, Ribbon.HIGH * d + o, (255 * out).toInt()); c.drawBitmap(b, null, all, p); p.fresh(); p.blendMode = android.graphics.BlendMode.DST_IN; p.shader = LinearGradient(l, 0f, e, 0f, intArrayOf(0, -1, -1, 0), floatArrayOf(0f, .36f, .64f, 1f), Shader.TileMode.CLAMP); c.drawRect(l, -o, e, Ribbon.HIGH * d + o, p); p.blendMode = null; c.restoreToCount(s) } else c.drawBitmap(b, null, all, p) }
            var beam = -999f; if (b != null && due && Phone.read && !still) { val t = android.os.SystemClock.uptimeMillis(); if (began == 0L) began = t + 260; val u = (t - began) / 1500f; if (u > 1.55f) { due = false; began = 0L } else { c.save(); c.scale(d, d); q.sweep(c, u); beam = if (u in 0f..1.1f) q.head(u) * d else -999f; c.restore(); postInvalidateOnAnimation() } }
            val ground = if (Kit.dark) 0xFF050907.toInt() else 0xFFEAE4D7.toInt()
            // The page's own line of light comes down through the first of the words; it dims behind them
            if (!rail && q.spans.size > 1) { val x = q.spans[0].second * d; val y = (Ribbon.HIGH * d + height) / 2f; c.save(); c.translate(x, y); c.scale(1f, .36f); p.fresh(); val g = if (Kit.dark) 0xFF06100B.toInt() else 0xFFE6E2D4.toInt(); p.shader = android.graphics.RadialGradient(0f, 0f, x * 1.25f, intArrayOf(g, withAlpha(g, .92f), withAlpha(g, 0f)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP); c.drawCircle(0f, 0f, x * 1.25f, p); c.restore() }
            wave.forEachIndexed { i, s ->
                val (a, e) = q.spans.getOrNull(i) ?: return@forEachIndexed; val x = (a + e) / 2 * d; val room = (e - a) * d - 4 * d
                if (keys[i].isPressed || keys[i].isFocused ) { p.fresh(); p.shader = android.graphics.RadialGradient(x, Ribbon.HIGH * d / 2, 46 * d, withAlpha(q.lit(i), .42f), withAlpha(q.lit(i), 0f), Shader.TileMode.CLAMP); c.drawCircle(x, Ribbon.HIGH * d / 2, 46 * d, p) }
                // As the light passes a month it lights its name: the one belongs to the other
                val near1 = if (beam < -900) 0f else ((x - beam) / (34 * d)).let { kotlin.math.exp(-it * it) }; val back = if (at < 0) 1f else if (i == at) 1f else 1 - .6f * out
                if (!titled && at >= 0 && out > .5f) return@forEachIndexed
                // The page's own lines of light give way around the words
                val t = context.whole(s.word, 14.5f, room, withAlpha(com.cerniera.kit.blendOpaque(Tint.ink, Tint.champ, near1), back), 500); val u = context.whole(say(s), 13f, room, withAlpha(Tint.mute, back)); val y = (Ribbon.HIGH + 2) * d - t.ascent() * .92f; val z = y + context.sp(13f) * 1.25f
                for ((k, v, l) in listOf(Triple(s.word, t, y), Triple(say(s), u, z))) { v.setShadowLayer(5 * d, 0f, 0f, ground); repeat(2) { c.drawText(k, x - v.measureText(k) / 2, l, v) }; v.clearShadowLayer(); c.drawText(k, x - v.measureText(k) / 2, l, v) }
            }
            if (!titled && out > .5f) held?.let { s -> val m = Sets.name(s.id)!!; val t = context.whole(m, 14.5f, width - near - far - 8 * d, Tint.ink, 500); val u = context.whole(full(s), 13f, width - near - far - 8 * d, ink(s)); val x = near + (width - near - far) / 2f; val y = (Ribbon.HIGH + 2) * d - t.ascent() * .92f; for ((k, v, z) in listOf(Triple(m, t, y), Triple(full(s), u, y + context.sp(13f) * 1.25f))) { v.setShadowLayer(5 * d, 0f, 0f, ground); repeat(2) { c.drawText(k, x - v.measureText(k) / 2, z, v) }; v.clearShadowLayer(); c.drawText(k, x - v.measureText(k) / 2, z, v) } }
        }
    }
    val band = Band(ctx); /** Whether the wave's own line of words is on the page; if not, its months give way to what it says. */
    private var titled = false
    /** The wave's line of words. At rest its name, and until it has been used once, what it is; under a finger, the month it is on and what came in it. */
    private inner class Told(c: Context) : View(c) {
        init { isAccessibilityHeading = true }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (context.sp(20f) * 1.36f).toInt())
        override fun onDraw(c: Canvas) {
            val s = band.held; val on = s != null; val a = s?.let { Sets.name(it.id) } ?: REST; val b = s?.let { band.full(it) } ?: if (band.known) "" else HINT
            val t = context.whole(a, 20f, width * .56f, Tint.ink, display = true); val y = height / 2f - (t.ascent() + t.descent()) / 2; c.drawText(a, 0f, y, t); if (b.isEmpty()) return
            val u = context.whole(b, 14f, width - t.measureText(a) - 14 * d, if (on) s.let { band.ink(it!!) } else Tint.mute); c.drawText(b, width - u.measureText(b), y, u)
        }
        fun tell() { contentDescription = band.held?.let { "Showing ${Sets.name(it.id)}, ${band.full(it)}" } ?: if (band.known) REST else "$REST. $HINT"; invalidate() }
    }
    private val when0 = Told(ctx)

    /** The bin, on phones with no rail to hold it. */
    inner class Bin(c: Context) : ViewGroup(c) {
        val cup = Basin(c, true) {}; private val p = Paint(); private val empty = Pill(c, "Empty", null, Pill.How.FOIL, 50) { calls.empty() }; private var say = ""; var slim = false
        init { setWillNotDraw(false); clipChildren = false; isClickable = true; isFocusable = true; addView(cup); addView(empty); setOnClickListener { tick(); calls.go(Pane.BIN, null) } }
        fun tell() { say = if (Phone.binned.isEmpty()) "Empty" else "${Words.size(Phone.binSize)}, ${Words.count(Phone.binned.size, "item")}"; contentDescription = "Recycle Bin, $say"; val v = if (Phone.binned.isEmpty()) GONE else VISIBLE; if (empty.visibility != v) { empty.visibility = v; requestLayout() }; cup.tell(); empty.invalidate(); invalidate() }
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        override fun onMeasure(w: Int, h: Int) { val hi = context.px(if (slim) 62 else 104); setMeasuredDimension(MeasureSpec.getSize(w), hi); cup.measure(MeasureSpec.makeMeasureSpec(hi - context.px(8), MeasureSpec.EXACTLY), 0); empty.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) / 2, MeasureSpec.AT_MOST), 0) }
        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { cup.layout(-context.px(2), context.px(4), cup.measuredWidth - context.px(2), context.px(4) + cup.measuredHeight); empty.layout(width - empty.measuredWidth, (height - empty.measuredHeight) / 2, width, (height + empty.measuredHeight) / 2) }
        override fun onDraw(c: Canvas) {
            val r = RectF(d / 2, d / 2, width - d / 2, height - d / 2); val q = (if (slim) 26 else 30) * d; if (isPressed) { p.fresh(); p.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, 0x662C7A52, 0, Shader.TileMode.CLAMP); c.drawRoundRect(r, q, q, p) }; if (isFocused) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Tint.champ; c.drawRoundRect(r, q, q, p) }
            val x = height - 2 * d; val room = (if (empty.visibility == VISIBLE) empty.left - 8 * d else width - 16 * d) - x; val a = context.whole("Recycle Bin", if (slim) 21f else 25f, room, Tint.ink, display = true); val s = context.whole(say, 14.5f, room, Tint.mute); val all = a.descent() - a.ascent() + s.descent() - s.ascent(); var y = (height - all) / 2 - a.ascent(); c.drawText("Recycle Bin", x, y, a); y += a.descent() - s.ascent(); c.drawText(say, x, y, s)
        }
    }
    val bin = Bin(ctx)

    init { clipChildren = false; clipToPadding = false; listOf(leaf, hail, gear, ask, make, head, all).forEach { addView(it) }; tiles.forEach { addView(it) }; addView(when0); addView(band); addView(bin) }

    fun dress() { head.setTextColor(Tint.ink); for (i in 0 until childCount) getChildAt(i).invalidate(); tell() }
    /** Today's words and figures. */
    fun tell() {
        val h = LocalTime.now().hour; hail.a = "Good " + if (h in 5..11) "morning" else if (h in 12..17) "afternoon" else "evening"; val (n, s) = Phone.fresh; hail.b = if (!Phone.read) "Reading the phone" else if (n == 0) "Nothing new today" else "$n new today, ${Words.size(s)}"; hail.contentDescription = "${hail.a}. ${hail.b}. See what's new"; hail.invalidate(); leaf.tell(); make.glow = Phone.tight; make.gain = if (Phone.easy > 0) "+${Words.size(Phone.easy)}" else ""
        val day = System.currentTimeMillis() - 86_400_000L
        val used = maxOf(1L, Phone.whole() - Phone.free())
        fun Tile.weigh(b: Long) { val k = b * 100.0 / used; part = if (b <= 0) "" else if (k < 1) "<1%" else "${Math.round(k)}%"; share = (k / 100).toFloat(); a = Words.size(b) }
        for (t in tiles) {
            when (t.to) { Sets.ALL_APPS -> { t.weigh(Phone.apps(used)); t.b = "and Android" }
                tiles[4].to -> { val q = Phone.total(t.to); t.weigh(q?.size ?: 0); t.b = Words.count(q?.files ?: 0, "item"); t.now = (q?.newest ?: 0) > day }
                else -> { val q = Phone.lots[t.to]; t.weigh(q?.size ?: 0); t.b = Words.count(q?.files ?: 0, "item"); t.now = (q?.newest ?: 0) > day } }
            t.contentDescription = "${t.s.word}, ${t.a}${if (t.part.isEmpty()) "" else ", ${t.part} of what's used"}, ${t.b}" + if (t.now) ", new today" else ""; t.invalidate()
        }
        band.tell(); when0.tell(); bin.tell()
    }

    // ---- Setting it out -------------------------------------------------------------------------------------------------

    private class At(val v: View, val x: Int, val y: Int); private val spots = ArrayList<At>()
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); spots.clear(); fun px(v: Number) = context.px(v)
        fun View.exact(a: Int) = measure(MeasureSpec.makeMeasureSpec(maxOf(0, a), MeasureSpec.EXACTLY), 0)
        fun View.most(a: Int) = measure(MeasureSpec.makeMeasureSpec(a, MeasureSpec.AT_MOST), 0)
        fun put(v: View, x: Int, y: Int) { v.visibility = VISIBLE; spots += At(v, x, y) }
        val inW = w - safe.left - safe.right; val inH = room - safe.top - safe.bottom; val beside = inW >= 520 * d && inH < 520 * d; val wide = inW >= 600 * d && !beside; val low = inH < 700 * d; val l = safe.left + px(if (rail) 38 else 20); val r = w - safe.right - px(20); val top = safe.top + px(if (beside) 10 else if (low) 8 else 16)
        listOf(gear, ask, bin).forEach { it.visibility = GONE }; val narrow = beside && r - l < 640 * d; val lw = if (narrow) px(276) else if (beside) ((r - l) * .44f).toInt() - px(13) else r - l; var y = top; var end = l + lw
        if (!rail) { gear.exact(px(50)); put(gear, end - gear.measuredWidth, y); end -= px(58) }; if (wide) { ask.most(px(260)); put(ask, end - ask.measuredWidth, y); end -= ask.measuredWidth + px(12) }
        hail.size = if (beside) 31f else if (low) 34f else 38f; hail.exact(end - l); put(hail, l, y); y += hail.measuredHeight + px(if (beside) 0 else 8)
        val spot = room - y - foot - band.tall() - (if (rail) 0 else px(70)) - px(4)
        // On a short phone turned on its side the wave would run under the dock: there it goes below the folders instead
        val moved = beside && spot < px(76); val lh = if (moved) px(104) else if (beside) spot.coerceIn(px(76), px(124)) else px(if (low) 128 else 142); leaf.left = (l - safe.left).toFloat(); val fw = if (beside) l + lw - safe.left else inW; leaf.measure(MeasureSpec.makeMeasureSpec(fw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(lh, MeasureSpec.EXACTLY)); put(leaf, safe.left, y); make.visibility = GONE; if (!rail) { make.most(if (narrow) (lw * .5f).toInt() else (lw - Phone.left().first.length * context.sp(if (inW < 330 * d) 24f else 30f) - context.sp(52f)).toInt().coerceAtLeast((lw * .44f).toInt())); put(make, l + lw + px(8) - make.measuredWidth, y + px(if (beside) 0 else 4)) }; y += lh
        val tx = if (beside) l + lw + px(if (narrow) 14 else 26) else l; val tw = r - tx; var ty = if (beside) top - px(4) else y; val gap = px(if (narrow) 10 else 14); val one = (tw - 2 * gap) / 3; all.most(tw / 2); head.textSize = 24f; while (head.textSize > context.sp(15f) && head.paint.measureText(head.text.toString()) > tw - all.measuredWidth) head.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, head.textSize - d); head.measure(MeasureSpec.makeMeasureSpec(tw - all.measuredWidth, MeasureSpec.AT_MOST), 0); put(head, tx, ty + (all.measuredHeight - head.measuredHeight) / 2); put(all, r + px(8) - all.measuredWidth, ty); ty += all.measuredHeight
        tiles.forEach { it.two = !beside }; val words = tiles[0].words(); val withBin = !rail; bin.slim = beside || low; if (!beside && withBin && (room - ty - foot - px(14 + 104 + 12 + 16) - band.tall() - 2 * words) / 2 < 66 * d) bin.slim = true
        // The folders take what height the rest leaves, so on most phones the whole page is seen at once
        val spare = if (beside) room - ty - safe.bottom - px(14) - 2 * words - px(12) else room - ty - foot - px(14) - band.tall() - (if (withBin) px((if (bin.slim) 62 else 104) + 12) else 0) - 2 * words - px(12) - px(6)
        // The wave is named where that leaves the folders a fair size
        when0.exact(r - l); val named = !beside && (spare / 2 < 66 * d || (spare - when0.measuredHeight - px(4)) / 2 >= 66 * d); titled = named; if (!named) when0.visibility = GONE; val rest = if (named) spare - when0.measuredHeight - px(4) else spare
        val high = (rest / 2 / d).coerceIn(if (beside) 50f else 66f, minOf(one / d * (if (one > 150 * d) .66f else 1.05f), 134f).coerceAtLeast(66f)); tiles.forEachIndexed { i, t -> t.deep = high; t.exact(one); put(t, tx + (i % 3) * (one + gap), ty + (i / 3) * (t.measuredHeight + px(12))) }; ty += 2 * tiles[0].measuredHeight + px(12)
        if (!beside) y = ty + px(14); if (named) { put(when0, l, y + px(4)); y += when0.measuredHeight + px(4) }
        // From the edge of the page, or of the rail's shore, to the other edge
        val bl = if (rail) l - px(14) else safe.left; val br = if (beside) l + lw + px(8) else w - safe.right; if (moved) { band.near = 0; band.far = px(8); band.exact(w - safe.right - tx); put(band, tx, ty + px(12)); ty += px(12) + band.measuredHeight } else { band.near = l - bl - px(8); band.far = if (beside) px(4) else px(12); band.exact(br - bl); put(band, bl, y); y += band.measuredHeight }; if (withBin) { y += px(if (beside) 8 else 12); bin.exact(if (beside) lw else tw); put(bin, l, y); y += bin.measuredHeight }
        setMeasuredDimension(w, maxOf(y + foot + px(4), if (beside) ty + safe.bottom + px(10) else 0, room))
    }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { spots.forEach { it.v.layout(it.x, it.y, it.x + it.v.measuredWidth, it.y + it.v.measuredHeight) } }
}
