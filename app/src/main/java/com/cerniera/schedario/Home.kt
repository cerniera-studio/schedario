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

private fun Paint.fresh() { reset(); isAntiAlias = true }

/**
 * The first page (Mechack, 31 Dec 2026, from the design he approved: "Yes!!! This is what I'm talking about"): a
 * greeting and what's new, free space as a leaf, six folders in their own materials, storage as one ribbon of light,
 * and the bin as a glass. Everything on it is live: it is drawn from the phone's own files.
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
    inner class Room(c: Context) : View(c) {
        var shown = -1L; private var anim: android.animation.ValueAnimator? = null; private val now get() = if (shown >= 0) shown else Phone.free(); var left = 0f
        private fun share() = (now.toDouble() / maxOf(1L, Phone.whole())).toFloat()
        fun heart() = Frond.heart(width / d, height / d, share()).let { it.first * d to it.second * d }
        fun tell() { val (a, b) = Phone.left(); contentDescription = "$a $b of ${whole()}"; invalidate() }
        private fun whole() = "${Math.round(Phone.whole() / 1e9)} GB"
        /** Space given back is seen coming back. */
        fun climb(from: Long) { val to = Phone.free(); if (still || to <= from) { tell(); return }; anim?.cancel(); anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(1100).apply { interpolator = Kit.ease; addUpdateListener { val k = it.animatedValue as Float; shown = if (k >= 1f) -1 else (from + (to - from) * k).toLong(); invalidate() }; start() }; tell() }
        override fun onDraw(c: Canvas) {
            val (a, b) = Phone.left(now); val u = b.substringBefore(' '); val big = context.whole(a, if (width < 330 * d) 54f else 66f, width * .42f, Tint.ink, display = true, least = 40f); val unit = context.ink(context.sp(27f), Tint.ink, 400, true); val y = 6 * d - big.fontMetrics.ascent * .84f
            c.drawText(a, left, y, big); c.drawText(u, left + big.measureText(a) + 7 * d, y, unit); val s = context.whole("free of ${whole()}", 14.5f, width * .5f, Tint.mute);
            // The leaf begins clear of the figure, however large it's set
            c.save(); c.scale(d, d); Frond.draw(c, width / d, height / d, share(), (left + maxOf(big.measureText(a) + unit.measureText(u) + 7 * d, s.measureText("free of ${whole()}"))) / d - 4); c.restore(); c.drawText("free of ${whole()}", left, y + 5 * d - s.ascent(), s)
        }
    }
    val leaf = Room(ctx); private val make = Pill(ctx, "Make room", Ico.SPARK, Pill.How.GOLD) { calls.go(Sets.ROOM, null) }
    private val head = ctx.text("Your folders", 24f, Kit.INK, displayFace = true).apply { isSingleLine = true; isAccessibilityHeading = true }; private val all = Pill(ctx, "View all", Ico.GO, Pill.How.PLAIN, 48) { calls.go(Reader.HOME.path, null) }

    /** One of the six, in its material's own best view. */
    inner class Tile(c: Context, val s: Skin, val to: String) : View(c) {
        var a = ""; var b = ""; var now = false; var deep = 100f; var two = true; private var press = 0f; private var anim: android.animation.ValueAnimator? = null
        init { isClickable = true; isFocusable = true; setOnClickListener { tick(); calls.go(to, this) } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun drawableStateChanged() { super.drawableStateChanged(); val t = if (isPressed) 1f else 0f; anim?.cancel(); if (still) { press = t; invalidate() } else anim = android.animation.ValueAnimator.ofFloat(press, t).setDuration(if (isPressed) 90 else 260).apply { addUpdateListener { press = it.animatedValue as Float; invalidate() }; start() } }
        fun words() = (5 * d + context.sp(16.5f) * 1.25f + context.sp(14f) * 1.3f + (if (two) context.sp(13f) * 1.3f else 0f) + 3 * d).toInt()
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (deep * d).toInt() + words())
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); c.save(); c.scale(d, d); val k = 1 - .04f * press; c.scale(k, k, w / d / 2, deep / 2); val t = tilt; val at = IntArray(2); getLocationInWindow(at); val far = ((at[0] + w / 2) / resources.displayMetrics.widthPixels - .5f) * .7f + (at[1] / d - 420) / 1400f
            Folder.draw(c, w / d, deep, s, null, now = now, lx = ((t?.x ?: 0f) + far * .55f).coerceIn(-1.3f, 1.3f), ly = t?.y ?: 0f, shine = t?.shine ?: .26f); c.restore()
            if (isFocused) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Tint.champ; c.drawRoundRect(-3 * d, -3 * d, w + 3 * d, height + 3 * d, 18 * d, 18 * d, p) }
            var y = deep * d + 5 * d; val x = 3 * d; val n = context.whole(s.word, 16.5f, w - x, Tint.ink, 500); y -= n.ascent(); c.drawText(s.word, x, y, n); val q = context.whole(a, 14f, w - x, Tint.mute); y += n.descent() - q.ascent(); c.drawText(a, x, y, q); if (two) { val r = context.whole(b, 13f, w - x, Tint.mute); y += q.descent() - r.ascent(); c.drawText(b, x, y, r) }
        }
        private val p = Paint()
    }
    var tilt: Tilt? = null
    val tiles = listOf(Tile(ctx, Skin.PHOTOS, Sets.PHOTOS), Tile(ctx, Skin.FILMS, Sets.FILMS), Tile(ctx, Skin.MUSIC, Sets.MUSIC), Tile(ctx, Skin.DOCUMENTS, Sets.PAPERS), Tile(ctx, Skin.DOWNLOADS, "${Reader.HOME.path}/Download"), Tile(ctx, Skin.APPS, Sets.ALL_APPS))
    fun lean() { if (isShown) tiles.forEach { it.invalidate() } }

    /** Storage by kind: the ribbon, a light that runs along it once, and five places to touch. */
    inner class Band(c: Context) : ViewGroup(c) {
        private val still0 = Still { invalidate() }; private var r: Ribbon? = null; private var key = ""; private val p = Paint(); private var used = 1L; private var sizes = LongArray(5); private var began = 0L; private var due = true
        private val keys = Ribbon.SORTS.map { s -> object : View(c) { init { isClickable = true; isFocusable = true; setOnClickListener { tick(); calls.go(s.id, null) } }; override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun drawableStateChanged() { super.drawableStateChanged(); this@Band.invalidate() } }.also { addView(it) } }
        init { setWillNotDraw(false); clipChildren = false }
        fun tell() { used = maxOf(1L, Phone.whole() - Phone.free()); sizes = LongArray(5) { val id = Ribbon.SORTS[it].id; if (id == Sets.ALL_APPS) Phone.apps(used) else Phone.lots[id]?.size ?: 0L }; Ribbon.SORTS.forEachIndexed { i, s -> keys[i].contentDescription = "${s.word}, ${say(i)} of what's used" }; if (width > 0) lay(); invalidate() }
        private fun say(i: Int): String { val k = sizes[i] * 100.0 / used; return if (sizes[i] > 0 && k < 1) "<1%" else "${Math.round(k)}%" }
        fun again() { due = true; began = 0L; invalidate() }
        private fun lay() { val w = width / d; val k = "$w|${sizes.joinToString { (it / 50_000_000).toString() }}|${Kit.dark}"; if (k != key) { key = k; r = Ribbon(w, sizes); r!!.spans.forEachIndexed { i, (a, b) -> keys[i].layout((a * d).toInt(), 0, (b * d).toInt(), height) } }; val q = r!!; val n = Kit.dark; still0.ask(k, (width + 28 * d).toInt(), (height + 28 * d).toInt()) { it.scale(d, d); it.translate(14f, 14f); q.paint(it, n) } }
        override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), context.px(Ribbon.HIGH)); keys.forEach { it.measure(0, 0) } }
        override fun onLayout(c: Boolean, a: Int, b: Int, e: Int, f: Int) { key = ""; lay() }
        override fun onDraw(c: Canvas) {
            val q = r ?: return; val b = still0.b ?: return; p.fresh(); p.isFilterBitmap = true; c.drawBitmap(b, null, RectF(-14 * d, -14 * d, width + 14 * d, height + 14 * d), p)
            if (due && Phone.read && !still) { val t = android.os.SystemClock.uptimeMillis(); if (began == 0L) began = t + 260; val u = (t - began) / 1500f; if (u > 1.55f) { due = false; began = 0L } else { c.save(); c.scale(d, d); q.sweep(c, u); c.restore(); postInvalidateOnAnimation() } }
            if (q.wide) { val t = context.ink(context.sp(16f), if (Kit.dark) -1 else 0xFF2A251E.toInt()); c.drawText("Storage", 26 * d, height / 2f - 4 * d, t); c.drawText("by kind", 26 * d, height / 2f - 4 * d + context.sp(20f), t) }
            Ribbon.SORTS.forEachIndexed { i, s ->
                val (a, e) = q.spans[i]; val x = (a + e) / 2 * d; val room = (e - a) * d - 4 * d; val t = context.whole(s.word, 14.5f, room, -1, 500); val u = context.whole(say(i), 13f, room, -1); val m = height / 2f; for (z in listOf(t, u)) z.setShadowLayer(4 * d, 0f, d, 0xC0000000.toInt())
                if (keys[i].isPressed || keys[i].isFocused) { p.fresh(); p.color = 0x30FFFFFF; c.drawCircle(x, m, 40 * d, p) }; Ico.draw(c, s.skin.path, x, m - 18 * d + d, 21 * d, 0x90000000.toInt(), p, 2.4f); Ico.draw(c, s.skin.path, x, m - 18 * d, 21 * d, -1, p, 1.6f); c.drawText(s.word, x - t.measureText(s.word) / 2, m + 9 * d, t); c.drawText(say(i), x - u.measureText(say(i)) / 2, m + 9 * d + context.sp(15.5f), u); t.clearShadowLayer(); u.clearShadowLayer()
            }
        }
    }
    val band = Band(ctx)

    /** The bin, on phones with no rail to hold it. */
    inner class Bin(c: Context) : ViewGroup(c) {
        val cup = Tumbler(c, true) {}; private val p = Paint(); private val empty = Pill(c, "Empty", null, Pill.How.FOIL, 50) { calls.empty() }; private var say = ""; var slim = false
        init { setWillNotDraw(false); clipChildren = false; isClickable = true; isFocusable = true; addView(cup); addView(empty); setOnClickListener { tick(); calls.go(Pane.BIN, null) } }
        fun tell() { say = if (Phone.binned.isEmpty()) "Empty" else "${Words.size(Phone.binSize)}, ${Words.count(Phone.binned.size, "item")}"; contentDescription = "Recycle Bin, $say"; val v = if (Phone.binned.isEmpty()) GONE else VISIBLE; if (empty.visibility != v) { empty.visibility = v; requestLayout() }; cup.tell(); empty.invalidate(); invalidate() }
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        override fun onMeasure(w: Int, h: Int) { val hi = context.px(if (slim) 62 else 104); setMeasuredDimension(MeasureSpec.getSize(w), hi); cup.measure(MeasureSpec.makeMeasureSpec(hi, MeasureSpec.EXACTLY), 0); empty.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) / 2, MeasureSpec.AT_MOST), 0) }
        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { cup.layout(0, 0, height, height); empty.layout(width - context.px(16) - empty.measuredWidth, (height - empty.measuredHeight) / 2, width - context.px(16), (height + empty.measuredHeight) / 2) }
        override fun onDraw(c: Canvas) {
            val r = RectF(d / 2, d / 2, width - d / 2, height - d / 2); val q = (if (slim) 26 else 30) * d; p.fresh(); p.shader = LinearGradient(width * .35f, 0f, width.toFloat(), 0f, 0, if (isPressed) 0x662C7A52 else 0x402C7A52, Shader.TileMode.CLAMP); c.drawRoundRect(r, q, q, p); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = (if (isFocused) 2 else 1) * d; p.color = if (isFocused) Tint.champ else Tint.line; c.drawRoundRect(r, q, q, p)
            val x = height + 4 * d; val room = (if (empty.visibility == VISIBLE) empty.left - 8 * d else width - 16 * d) - x; val a = context.whole("Recycle Bin", if (slim) 21f else 25f, room, Tint.ink, display = true); val s = context.whole(say, 14.5f, room, Tint.mute); val all = a.descent() - a.ascent() + s.descent() - s.ascent(); var y = (height - all) / 2 - a.ascent(); c.drawText("Recycle Bin", x, y, a); y += a.descent() - s.ascent(); c.drawText(say, x, y, s)
        }
    }
    val bin = Bin(ctx)

    init { clipChildren = false; clipToPadding = false; listOf(leaf, hail, gear, ask, make, head, all).forEach { addView(it) }; tiles.forEach { addView(it) }; addView(band); addView(bin) }

    fun dress() { head.setTextColor(Tint.ink); for (i in 0 until childCount) getChildAt(i).invalidate(); tell() }
    /** Today's words and figures. */
    fun tell() {
        val h = LocalTime.now().hour; hail.a = "Good " + if (h in 5..11) "morning" else if (h in 12..17) "afternoon" else "evening"; val (n, s) = Phone.fresh; hail.b = if (!Phone.read) "Reading the phone" else if (n == 0) "Nothing new today" else "$n new today, ${Words.size(s)}"; hail.contentDescription = "${hail.a}. ${hail.b}. See what's new"; hail.invalidate(); leaf.tell()
        val day = System.currentTimeMillis() - 86_400_000L
        for (t in tiles) {
            when (t.to) { Sets.ALL_APPS -> { t.a = Words.size(Phone.apps(maxOf(1L, Phone.whole() - Phone.free()))); t.b = "and Android" }
                tiles[4].to -> { val q = Phone.total(t.to); t.a = Words.size(q?.size ?: 0); t.b = Words.count(q?.files ?: 0, "item"); t.now = (q?.newest ?: 0) > day }
                else -> { val q = Phone.lots[t.to]; t.a = Words.size(q?.size ?: 0); t.b = Words.count(q?.files ?: 0, "item"); t.now = (q?.newest ?: 0) > day } }
            t.contentDescription = "${t.s.word}, ${t.a}, ${t.b}" + if (t.now) ", new today" else ""; t.invalidate()
        }
        band.tell(); bin.tell()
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
        val lh = if (beside) (room - y - foot - px(96) - (if (rail) 0 else px(70)) - px(4)).coerceIn(px(94), px(124)) else px(if (low) 128 else 142); leaf.left = (l - safe.left).toFloat(); val fw = if (beside) l + lw - safe.left else inW; leaf.measure(MeasureSpec.makeMeasureSpec(fw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(lh, MeasureSpec.EXACTLY)); put(leaf, safe.left, y); make.most((lw * .62f).toInt()); put(make, l + lw - make.measuredWidth, y + px(if (beside) 6 else 12)); y += lh
        val tx = if (beside) l + lw + px(if (narrow) 14 else 26) else l; val tw = r - tx; var ty = if (beside) top - px(4) else y; val gap = px(if (narrow) 10 else 14); val one = (tw - 2 * gap) / 3; all.most(tw / 2); head.textSize = 24f; while (head.textSize > context.sp(15f) && head.paint.measureText(head.text.toString()) > tw - all.measuredWidth) head.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, head.textSize - d); head.measure(MeasureSpec.makeMeasureSpec(tw - all.measuredWidth, MeasureSpec.AT_MOST), 0); put(head, tx, ty + (all.measuredHeight - head.measuredHeight) / 2); put(all, r + px(8) - all.measuredWidth, ty); ty += all.measuredHeight
        tiles.forEach { it.two = !beside }; val words = tiles[0].words(); val withBin = !rail; bin.slim = beside || low; if (!beside && withBin && (room - ty - foot - px(14 + 96 + 104 + 12 + 16) - 2 * words) / 2 < 80 * d) bin.slim = true
        // The folders take what height the rest leaves, so on most phones the whole page is seen at once
        val rest = if (beside) room - ty - safe.bottom - px(14) - 2 * words - px(10) else room - ty - foot - px(14 + 96) - (if (withBin) px((if (bin.slim) 62 else 104) + 12) else 0) - 2 * words - px(10) - px(6)
        val high = (rest / 2 / d).coerceIn(if (beside) 58f else 80f, minOf(one / d * (if (one > 150 * d) .72f else 1.05f), 134f).coerceAtLeast(80f)); tiles.forEachIndexed { i, t -> t.deep = high; t.exact(one); put(t, tx + (i % 3) * (one + gap), ty + (i / 3) * (t.measuredHeight + px(10))) }; ty += 2 * tiles[0].measuredHeight + px(10)
        if (!beside) y = ty + px(14); band.exact(if (beside) lw else tw); put(band, l, y); y += band.measuredHeight; if (withBin) { y += px(if (beside) 8 else 12); bin.exact(if (beside) lw else tw); put(bin, l, y); y += bin.measuredHeight }
        setMeasuredDimension(w, maxOf(y + foot + px(4), if (beside) ty + safe.bottom + px(10) else 0, room))
    }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { spots.forEach { it.v.layout(it.x, it.y, it.x + it.v.measuredWidth, it.y + it.v.measuredHeight) } }
}
