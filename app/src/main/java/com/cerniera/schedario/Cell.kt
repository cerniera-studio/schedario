package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.cerniera.kit.Kit
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha

/** One thing on a page: a line, a picture among others, a folder in its own material, or a file beside its copy. */
class Cell(ctx: Context) : View(ctx) {
    enum class Way { ROW, TILE, FOLDER, TWIN }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path(); private val r = RectF(); private val src = Rect()

    var item: Item? = null; private set
    /** The one kept, when this is a pair. */
    private var keep: Item? = null
    private var way = Way.ROW; private var named = false; private var where = false
    private var pic: Bitmap? = null; private var pic2: Bitmap? = null
    private var label: StaticLayout? = null; private var labelOf = ""
    /** 0, as it is, to 1, chosen: a folder opens out to its square. */
    private var lit = 0f; private var opening: android.animation.ValueAnimator? = null
    var chosen = false; private set
    fun choose(on: Boolean, slowly: Boolean = true) {
        if (chosen == on && (slowly || lit == if (on) 1f else 0f)) return; chosen = on; describe(); opening?.cancel(); val to = if (on) 1f else 0f
        if (!slowly || still || !isAttachedToWindow) { lit = to; invalidate() } else opening = android.animation.ValueAnimator.ofFloat(lit, to).setDuration(280).apply { interpolator = Kit.ease; addUpdateListener { lit = it.animatedValue as Float; invalidate() }; start() }
    }
    /** Files are being chosen: each shows the ring it can be taken by. */
    var choosing = false; set(v) { if (field != v) { field = v; invalidate() } }
    /** Chosen to make room: in the leaf's green, as all that is there. */
    var green = false
    /** What's in hand can't be put here. */
    var dull = false; set(v) { if (field != v) { field = v; faint() } }
    /** The name it is about to be given, shown where it is. */
    var fresh: String? = null; set(v) { if (field != v) { field = v; labelOf = ""; invalidate() } }
    /** Something is held over this folder: it gives, to take it. 0 to 1. */
    private var open = 0f
    var offered = false; set(v) { if (field == v) return; field = v; android.animation.ValueAnimator.ofFloat(open, if (v) 1f else 0f).setDuration(if (still) 0 else 160).apply { interpolator = Kit.ease; addUpdateListener { open = it.animatedValue as Float; invalidate() } }.start() }
    var lifted = false; set(v) { if (field != v) { field = v; faint() } }

    /** [names]: the pictures here have their names written under them. [placed]: say where it is. */
    fun show(i: Item, how: Way, names: Boolean, placed: Boolean, kept: Item? = null) {
        val same = item?.path == i.path && item?.date == i.date && way == how && keep?.path == kept?.path; item = i; keep = kept; way = how; named = names; where = placed; labelOf = ""
        if (!same) { pic = null; pic2 = null; open = 0f; offered = false; lifted = false; fresh = null }
        if (pic == null && !i.dir) want(); faint(); describe(); invalidate()
    }

    private fun faint() { alpha = if (lifted) .25f else if (dull) .3f else if (item?.hidden == true) .5f else 1f }
    private val i0 get() = item!!
    private val own get() = Sets.known(i0.path)
    private fun under(i: Item) = if (i.path.startsWith(Apps.AT)) (if (i.date > 0) "Last opened ${Words.day(i.date).replaceFirstChar { if (it == 'T' || it == 'Y') it.lowercaseChar() else it }}" else "No record of it being opened")
        else if (i.from != null) "From ${Reader.title(i.from.substringBeforeLast('/'))}" else if (Sets.known(i.path)) (if (i.count < 0) "Tap to allow" else Sets.why[i.path]?.replaceFirstChar { it.uppercaseChar() } ?: Words.count(i.count, Sets.said[i.path] ?: if (i.path == Sets.CACHE || i.path == Sets.APPS) "app" else "file"))
        else if (where) "${if (i.dir) "Folder in" else "In"} ${Reader.title(i.path.substringBeforeLast('/'))}, ${Words.day(i.fresh)}" else if (i.dir) (if (i.count < 0) "Kept closed" else Words.count(i.count, "item")) else Words.day(i.date)
    private fun weight(i: Item) = if (i.size > 0 || !i.dir) Words.size(i.size) else if (own && i.count < 0) "Not weighed yet" else if (own || i.count == 0 || Phone.read) "Empty" else ""
    private fun describe() { item?.let { i -> contentDescription = if (keep != null) "Keeps ${keep!!.name} in ${Reader.title(keep!!.path.substringBeforeLast('/'))}. ${i.name} in ${Reader.title(i.path.substringBeforeLast('/'))} is the copy" + if (chosen) ", chosen" else "" else i.name + (if (i.dir) ", folder" else "") + ", " + under(i) + (if (i.size > 0) ", ${Words.size(i.size)}" else "") + if (chosen) ", chosen" else "" } }

    private fun size() = when (way) { Way.TILE -> (if (width > 0) width else (140 * d).toInt()).let { ((it + 63) / 64) * 64 }; else -> (96 * d).toInt() }.coerceIn(96, 720)
    private fun want() { val i = item ?: return; Reader.picture(context, i, size()) { b -> if (item?.path == i.path && b != null) { pic = b; invalidate() } }; keep?.let { k -> Reader.picture(context, k, size()) { b -> if (keep?.path == k.path && b != null) { pic2 = b; invalidate() } } } }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { labelOf = ""; if (way == Way.TILE && ow != 0) want() }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onInitializeAccessibilityNodeInfo(n: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(n); n.isSelected = chosen; if (choosing) { n.isCheckable = true; n.isChecked = chosen } }

    override fun onDraw(c: Canvas) {
        val i = item ?: return; c.save(); if (isPressed && way != Way.ROW && way != Way.TWIN) c.scale(.975f, .975f, width / 2f, height / 2f)
        when (way) { Way.ROW -> row(c, i); Way.TILE -> tile(c, i); Way.FOLDER -> folder(c, i); Way.TWIN -> twin(c, i) }; c.restore()
        if (isFocused || isSelected) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Tint.champ; c.drawRoundRect(-2 * d, -2 * d, width + 2 * d, height + 2 * d, 18 * d, 18 * d, p) }
    }

    private fun name(i: Item) = fresh ?: i.name
    private fun folder(c: Canvas, i: Item) {
        val w = width.toFloat(); val inner = w >= WIDE * d; val h = deep(w / d) * d; val s = Skin.of(i.path, Reader.HOME.path); c.save(); if (open > 0) c.scale(1 + .05f * open, 1 + .05f * open, w / 2, h / 2); c.save(); c.scale(d, d)
        Folder.draw(c, w / d, h / d, s, i.path, maxOf(lit, open * .85f), inner, !choosing && i.newest > System.currentTimeMillis() - 86_400_000L, words = h / d - 13 - (context.sp(17f) * 1.2f + context.sp(14f) * (if (i.size == 0L && !own) 1.25f else 2.5f)) / d); c.restore()
        val new = fresh != null && fresh != i.name; val a = if (i.size == 0L && !own) "" else weight(i); val b = if (a.isEmpty() && i.count == 0 && !own) "Empty" else under(i)
        if (inner) {
            val x = 15 * d; val room = w - x - 12 * d; val n = context.ink(context.sp(17f), if (new) Tint.PALE else -1, 500); val t = context.whole(a, 14f, room, -1); val u = context.whole(b, 14f, room, -1, least = 11f); for (z in listOf(n, t, u)) z.setShadowLayer(4 * d, 0f, d, 0xC0000000.toInt())
            var y = h - 13 * d - u.descent(); c.drawText(TextUtils.ellipsize(b, u, room, TextUtils.TruncateAt.END).toString(), x, y, u); if (a.isNotEmpty()) { y += u.ascent() - t.descent(); c.drawText(a, x, y, t) }; y += (if (a.isEmpty()) u else t).ascent() - n.descent(); c.drawText(TextUtils.ellipsize(name(i), n, room, if (new) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END).toString(), x, y, n)
        } else {
            val n = context.ink(context.sp(letters(w / d)), if (new) Tint.champ else Tint.ink, 500); var y = h + 5 * d - n.ascent(); c.drawText(TextUtils.ellipsize(name(i), n, w - 3 * d, TextUtils.TruncateAt.END).toString(), 3 * d, y, n); val s1 = a.ifEmpty { b }; val t = context.whole(s1, 12.5f, w - 3 * d, Tint.mute, least = 9f); y += n.descent() - t.ascent(); c.drawText(s1, 3 * d, y, t)
        }
        if (choosing && !own) ring(c, w - 25 * d, h * .085f * (1 - lit) + (20 + 5 * lit) * d); c.restore()
    }

    private fun face(c: Canvas, i: Item, b: Bitmap?, at: RectF, q: Float) {
        c.save(); path.rewind(); path.addRoundRect(at, q, q, Path.Direction.CW); c.clipPath(path); Thing.draw(c, i, b, at, src, p); if (i.kind == Kind.VIDEO) play(c, at); c.restore()
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x30FFFFFF; c.drawRoundRect(at.left + d / 2, at.top + d / 2, at.right - d / 2, at.bottom - d / 2, q, q, p)
        if (lit > 0) { p.strokeWidth = 2 * d; p.color = withAlpha(if (green) Tint.LIME else 0xFFF6DFAE.toInt(), lit); p.setShadowLayer(9 * d, 0f, 0f, withAlpha(if (green) Tint.LIME else 0xFFFFD98A.toInt(), .8f * lit)); c.drawRoundRect(at, q, q, p); p.clearShadowLayer() }
    }
    private fun play(c: Canvas, at: RectF) { val k = minOf(at.width() * .16f, 17 * d); p.reset(); p.isAntiAlias = true; p.color = 0x8C0E1311.toInt(); c.drawCircle(at.centerX(), at.centerY(), k, p); MarkView.draw(c, Mark.PLAY, at.centerX() + k * .06f, at.centerY(), k * 1.25f, Kit.Fixed.IVORY, p, Path()) }

    private fun row(c: Canvas, i: Item) {
        val w = width.toFloat(); val h = height.toFloat(); val on = maxOf(lit, if (isPressed) .5f else 0f)
        if (on > 0) { p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(-8 * d, 0f, w, 0f, withAlpha(if (green) Tint.lime else Tint.champ, .20f * on), 0, Shader.TileMode.CLAMP); c.drawRoundRect(-8 * d, 2 * d, w + 8 * d, h - 2 * d, 16 * d, 16 * d, p); p.shader = null }
        val q = 52 * d
        if (i.dir) { c.save(); c.translate(0f, (h - 46 * d) / 2); c.scale(d, d); Folder.draw(c, 52f, 46f, Skin.of(i.path, Reader.HOME.path), i.path, maxOf(lit, open)); c.restore() } else { r.set(0f, (h - q) / 2, q, (h + q) / 2); face(c, i, pic, RectF(r), 13 * d) }
        val new = fresh != null && fresh != i.name; val end = if (choosing) w - 40 * d else w; val name = context.ink(context.sp(17f), if (new) Tint.champ else Tint.ink); val under = context.ink(context.sp(14f), Tint.mute); val size = context.ink(context.sp(15f), Tint.champ)
        val said = if (i.size > 0 || !i.dir) Words.size(i.size) else ""; val sw = size.measureText(said); val left = q + 14 * d; val room = end - left - sw - 12 * d; val a = name.descent() - name.ascent(); val b = under.descent() - under.ascent(); val ty = (h - a - b - d) / 2 - name.ascent()
        // A long file name gives up its middle: how it starts and what kind of file it is are what's read
        c.drawText(TextUtils.ellipsize(name(i), name, room, if (i.dir) TextUtils.TruncateAt.END else TextUtils.TruncateAt.MIDDLE).toString(), left, ty, name); c.drawText(TextUtils.ellipsize(under(i), under, room, TextUtils.TruncateAt.END).toString(), left, ty + name.descent() + d - under.ascent(), under); c.drawText(said, end - sw, h / 2 - (size.ascent() + size.descent()) / 2, size)
        if (choosing) ring(c, w - 14 * d, h / 2)
    }

    private fun tile(c: Canvas, i: Item) {
        val w = width.toFloat(); val seen = i.kind == Kind.IMAGE || i.kind == Kind.VIDEO; val q = minOf(16 * d, w * .16f); val k = .035f * lit * w; r.set(k, k, w - k, w - k); val at = RectF(r); val new = fresh != null && fresh != i.name; face(c, i, pic, at, q)
        if (named) { val n = name(i); if (labelOf != n) { labelOf = n; label = whole(n, context.ink(context.sp(letters(w / d)), if (new) Tint.champ else Tint.ink), w.toInt()) }; c.save(); c.translate(0f, w + 5 * d); label?.draw(c); c.restore() }
        else if (!seen || new || i.kind == Kind.VIDEO && w > 84 * d) {
            // Among pictures, the odd one that isn't says what it is, and a film says what it weighs
            val s = if (new || !seen) name(i) else Words.size(i.size); val t = context.ink(context.sp(if (w > 100 * d) 13f else 11.5f), if (new) Tint.PALE else -1, 500); c.save(); path.rewind(); path.addRoundRect(at, q, q, Path.Direction.CW); c.clipPath(path); p.reset(); p.shader = LinearGradient(0f, w - 40 * d, 0f, w, 0, 0xD9050A08.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, w - 40 * d, w, w, p); p.shader = null; c.restore()
            c.drawText(TextUtils.ellipsize(s, t, w - 18 * d, TextUtils.TruncateAt.MIDDLE).toString(), 9 * d, w - 9 * d, t)
        }
        if (choosing) ring(c, w - 21 * d, 21 * d)
    }
    /** An empty ring, or a gold one with its tick. */
    private fun ring(c: Canvas, x: Float, y: Float) {
        val q = 13 * d; p.reset(); p.isAntiAlias = true; val dark = way != Way.ROW && way != Way.TWIN || Kit.dark; if (lit < 1f) { p.color = if (dark) 0x44000000 else 0x10000000; c.drawCircle(x, y, q, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.color = if (dark) -1 else Tint.mute; if (dark) p.setShadowLayer(3 * d, 0f, d, 0x80000000.toInt()); c.drawCircle(x, y, q, p); p.clearShadowLayer() }
        if (lit > 0f) { p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(0f, y - q, 0f, y + q, if (green) 0xFFDFF0B0.toInt() else 0xFFFFEEC6.toInt(), if (green) 0xFFA5C862.toInt() else 0xFFDCB365.toInt(), Shader.TileMode.CLAMP); p.alpha = (255 * lit).toInt(); p.setShadowLayer(8 * d, 0f, 0f, withAlpha(if (green) Tint.LIME else 0xFFFFD98A.toInt(), .6f * lit)); c.drawCircle(x, y, q * (.6f + .4f * lit) + d, p); Ico.draw(c, Ico.TICK, x, y, 17 * d, withAlpha(0xFF1B1509.toInt(), lit), p) }
    }

    private fun lay(n: String, t: android.text.TextPaint, w: Int): StaticLayout { val b = broken(n); return StaticLayout.Builder.obtain(b, 0, b.length, t, w).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).setIncludePad(false).build() }
    /** All of the name if it fits; else its middle goes, because the end is what tells two alike apart. */
    private fun whole(n: String, t: android.text.TextPaint, w: Int): StaticLayout {
        val all = lay(n, t, w); if (all.lineCount <= LINES) return all
        var a = 6; var b = n.length - 1; var best = all
        while (a <= b) { val m = (a + b) / 2; val end = m * 11 / 20; val l = lay(n.take(m - end) + "…" + n.takeLast(end), t, w); if (l.lineCount <= LINES) { best = l; a = m + 1 } else b = m - 1 }
        return best
    }

    /** What stays on the left, its copy on the right, joined by a line. */
    private fun twin(c: Canvas, i: Item) {
        val k = keep ?: return; val all = width.toFloat(); val w = if (choosing) all - 34 * d else all; val h = height.toFloat(); val gap = 26 * d; val half = (w - gap) / 2; val q = 50 * d; if (lit > 0) { p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(all, 0f, half, 0f, withAlpha(Tint.lime, .18f * lit), 0, Shader.TileMode.CLAMP); c.drawRoundRect(half, 2 * d, all + 8 * d, h - 2 * d, 16 * d, 16 * d, p); p.shader = null }
        if (isPressed) { p.reset(); p.isAntiAlias = true; p.color = Tint.line; c.drawRoundRect(-8 * d, 2 * d, w + 8 * d, h - 2 * d, 14 * d, 14 * d, p) }
        fun side(x: Float, f: Item, b: Bitmap?, stays: Boolean) {
            val sv = if (stays || lit > .5f) c.save() else c.saveLayerAlpha(x, 0f, x + half, h, 190); val l0 = lit; if (stays) lit = 0f; r.set(x, (h - q) / 2, x + q, (h + q) / 2); face(c, f, b, RectF(r), 12 * d); lit = l0
            val n = context.ink(context.sp(15f), Tint.ink); val u = context.ink(context.sp(13.5f), if (stays) Tint.champ else Tint.mute); val left = x + q + 10 * d; val room = half - q - 10 * d; val y = h / 2 - 3 * d
            c.drawText(TextUtils.ellipsize(f.name, n, room, TextUtils.TruncateAt.MIDDLE).toString(), left, y, n); c.drawText(TextUtils.ellipsize((if (stays) "Kept, in " else "In ") + Reader.title(f.path.substringBeforeLast('/')), u, room, TextUtils.TruncateAt.END).toString(), left, y + context.sp(19f), u); c.restoreToCount(sv)
        }
        side(0f, k, pic2, true); side(half + gap, i, pic, false); p.reset(); p.isAntiAlias = true; p.color = Tint.champ; p.strokeWidth = 1.4f * d; p.strokeCap = Paint.Cap.ROUND; c.drawLine(half + 5 * d, h / 2, half + gap - 5 * d, h / 2, p); if (choosing) ring(c, all - 14 * d, h / 2)
    }

    companion object {
        const val LINES = 3
        /** From here up a folder's words stand on it; below, under it. In dp. */
        const val WIDE = 128f
        /** How high a folder [w] dp wide is. */
        fun deep(w: Float) = if (w >= WIDE) (w * .88f).coerceIn(126f, 178f) else w * .86f
        /** Smaller across, slightly smaller letters, but never too small to read. */
        fun letters(wide: Float) = if (wide > 120) 14f else if (wide > 80) 13f else 12f
        /** Room for a line to turn at the marks file names are made of, not only at spaces. */
        fun broken(n: String) = n.replace("_", "_\u200B").replace("-", "-\u200B").replace(".", "\u200B.")
    }
}
