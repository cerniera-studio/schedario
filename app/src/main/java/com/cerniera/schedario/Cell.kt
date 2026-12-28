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

/** One thing inside a folder: a row, a tile among others, or a file beside its copy. */
class Cell(ctx: Context) : View(ctx) {
    enum class Way { ROW, TILE, TWIN }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path(); private val r = RectF(); private val src = Rect()

    var item: Item? = null; private set
    /** The one kept, when this is a pair. */
    private var keep: Item? = null
    private var way = Way.ROW; private var front = Front.AVORIO; private var named = false; private var heavy = 0f; private var where = false
    private var pic: Bitmap? = null; private var pic2: Bitmap? = null
    private var label: StaticLayout? = null; private var labelOf = ""
    var chosen = false; set(v) { if (field != v) { field = v; invalidate(); describe() } }
    /** Something is held over this folder: it gives, to take it. 0 to 1. */
    private var open = 0f
    var offered = false; set(v) { if (field == v) return; field = v; android.animation.ValueAnimator.ofFloat(open, if (v) 1f else 0f).setDuration(160).apply { interpolator = Kit.ease; addUpdateListener { open = it.animatedValue as Float; invalidate() } }.start() }
    var lifted = false; set(v) { if (field != v) { field = v; faint() } }

    /** [names]: this folder's tiles have their names written under them. [weight]: how much a folder holds, 0 to 1. [placed]: say where it is. */
    fun show(i: Item, how: Way, f: Front, names: Boolean, weight: Float, placed: Boolean, kept: Item? = null) {
        val same = item?.path == i.path && item?.date == i.date && way == how && keep?.path == kept?.path
        item = i; keep = kept; way = how; front = f; named = names; heavy = weight; where = placed; labelOf = ""
        if (!same) { pic = null; pic2 = null; open = 0f; offered = false; lifted = false; inside = emptyList(); faces.clear() }
        if (i.dir && !same) look(i)
        if (pic == null && !i.dir) want()
        faint(); describe(); invalidate()
    }

    private fun faint() { alpha = if (lifted) .25f else if (item?.hidden == true) .5f else 1f }
    private fun under(i: Item) = (if (i.path.startsWith(Apps.AT)) (if (i.date > 0) "Last opened ${Words.day(i.date).replaceFirstChar { if (it == 'T' || it == 'Y') it.lowercaseChar() else it }}" else "No record of it being opened") else if (i.from != null) "From ${Reader.title(i.from.substringBeforeLast('/'))}" else if (where) "In ${Reader.title(i.path.substringBeforeLast('/'))}, ${Words.day(i.fresh)}" else if (i.dir) (if (i.count < 0) "Kept closed by Android" else Words.count(i.count, "item")) else Words.day(i.date))
    private fun describe() { item?.let { i -> contentDescription = if (keep != null) "Keeps ${keep!!.name} in ${Reader.title(keep!!.path.substringBeforeLast('/'))}. ${i.name} in ${Reader.title(i.path.substringBeforeLast('/'))} is the copy. Tap to keep that one instead" else i.name + (if (i.dir) ", folder" else "") + ", " + under(i) + (if (i.size > 0) ", ${Words.size(i.size)}" else "") + if (chosen) ", chosen" else "" } }

    private fun size() = when (way) { Way.TILE -> (if (width > 0) width else (140 * d).toInt()).let { ((it + 63) / 64) * 64 }; else -> (96 * d).toInt() }.coerceIn(96, 720)
    private fun want() { val i = item ?: return; Reader.picture(context, i, size()) { b -> if (item?.path == i.path && b != null) { pic = b; invalidate() } }; keep?.let { k -> Reader.picture(context, k, size()) { b -> if (keep?.path == k.path && b != null) { pic2 = b; invalidate() } } } }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { labelOf = ""; if (way == Way.TILE && ow != 0) want() }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onInitializeAccessibilityNodeInfo(n: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(n); n.isSelected = chosen }

    override fun onDraw(c: Canvas) {
        val i = item ?: return
        c.save(); if (isPressed && way == Way.TILE) c.scale(.975f, .975f, width / 2f, height / 2f)
        when (way) { Way.ROW -> row(c, i); Way.TILE -> tile(c, i); Way.TWIN -> twin(c, i) }
        c.restore()
        if (isFocused || isSelected) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawRoundRect(d, d, width - d, height - d, 2 * d, 2 * d, p) }
    }

    /** A folder is a pack here too: what's newest in it, standing behind its edge, which is as thick as what it holds. */
    private var inside: List<Item> = emptyList(); private val faces = HashMap<String, Bitmap>()
    private fun little(c: Canvas, at: RectF, i: Item) {
        c.save(); c.clipRect(at); p.reset(); p.color = com.cerniera.kit.blendOpaque(Kit.GROUND, Kit.CHAMPAGNE, .10f + .12f * open); c.drawRect(at, p)
        val t = maxOf(7 * d, at.height() * (.13f + .62f * heavy)) * (1 - .3f * open); val y = at.bottom - t; val n = inside.size
        inside.forEachIndexed { k, f -> val w = at.width() / n; val q = RectF(at.left + k * w, at.top + at.height() * .14f, at.left + (k + 1) * w - (if (k < n - 1) d else 0f), at.bottom); Thing.draw(c, f, faces[f.path], q, src, p) }
        Pack.body(c, at.left, at.right, y, t, i.path, front, inside.map { Layer(1f / n, Tone.of(it)) }, d); Pack.edge(c, at.left, at.right, y, d, Kit.CHAMPAGNE); c.restore()
    }
    private fun look(i: Item) { if (i.count <= 0) return; Reader.glimpse(i) { l -> if (item?.path == i.path) { inside = l.take(3); inside.forEach { f -> Reader.picture(context, f, 96) { b -> if (b != null && item?.path == i.path) { faces[f.path] = b; Tone.learn(f, b) { invalidate() }; invalidate() } } }; invalidate() } } }

    private fun face(c: Canvas, i: Item, b: Bitmap?, at: RectF) { c.save(); path.rewind(); path.addRoundRect(at, 2 * d, 2 * d, Path.Direction.CW); c.clipPath(path); Thing.draw(c, i, b, at, src, p); if (i.kind == Kind.VIDEO) play(c, at); c.restore() }
    private fun play(c: Canvas, at: RectF) { val k = minOf(at.width() * .16f, 17 * d); p.reset(); p.isAntiAlias = true; p.color = 0x8C0E1311.toInt(); c.drawCircle(at.centerX(), at.centerY(), k, p); MarkView.draw(c, Mark.PLAY, at.centerX() + k * .06f, at.centerY(), k * 1.25f, Kit.Fixed.IVORY, p, Path()) }

    private fun row(c: Canvas, i: Item) {
        val w = width.toFloat(); val h = height.toFloat()
        if (isPressed || chosen) { p.reset(); p.isAntiAlias = true; p.color = if (chosen) withAlpha(Kit.CHAMPAGNE, .16f) else Kit.HAIRLINE; c.drawRoundRect(-8 * d, 2 * d, w + 8 * d, h - 2 * d, 2 * d, 2 * d, p) }
        val q = 50 * d; r.set(0f, (h - q) / 2, q, (h + q) / 2)
        if (i.dir) little(c, RectF(r), i) else face(c, i, pic, RectF(r))
        if (chosen) tick(c, r.right - 5 * d, r.bottom - 5 * d)
        val name = context.ink(context.sp(17f), Kit.INK); val under = context.ink(context.sp(14f), Kit.MUTED); val size = context.ink(context.sp(14.5f), Kit.CHAMPAGNE)
        val said = if (i.size > 0 || !i.dir) Words.size(i.size) else ""; val sw = size.measureText(said); val left = q + 14 * d; val room = w - left - sw - 12 * d
        val a = name.descent() - name.ascent(); val b = under.descent() - under.ascent(); val ty = (h - a - b - 1 * d) / 2 - name.ascent()
        // A long file name gives up its middle: how it starts and what kind of file it is are what's read
        c.drawText(TextUtils.ellipsize(i.name, name, room, if (i.dir) TextUtils.TruncateAt.END else TextUtils.TruncateAt.MIDDLE).toString(), left, ty, name)
        c.drawText(TextUtils.ellipsize(under(i), under, room, TextUtils.TruncateAt.END).toString(), left, ty + name.descent() + d - under.ascent(), under)
        c.drawText(said, w - sw, h / 2 - (size.ascent() + size.descent()) / 2, size)
        p.reset(); p.color = Kit.HAIRLINE; c.drawRect(0f, h - 1, w, h, p)
    }

    private fun tile(c: Canvas, i: Item) {
        val w = width.toFloat(); r.set(0f, 0f, w, w); val at = RectF(r); val seen = i.kind == Kind.IMAGE || i.kind == Kind.VIDEO
        if (i.dir) little(c, at, i) else face(c, i, pic, at)
        if (chosen) { p.reset(); p.isAntiAlias = true; p.color = 0x730E1311; c.drawRoundRect(r, 2 * d, 2 * d, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = Kit.Fixed.CHAMPAGNE; r.inset(1.2f * d, 1.2f * d); c.drawRoundRect(r, 2 * d, 2 * d, p); tick(c, w - 16 * d, 16 * d) }
        if (named) {
            // Under every tile, however many across: a document is known by its name, not its picture
            if (labelOf != i.name) { labelOf = i.name; val t = context.ink(context.sp(letters(w / d)), Kit.INK); label = whole(i.name, t, w.toInt()) }
            c.save(); c.translate(0f, w + 5 * d); label?.draw(c); c.restore()
        } else if (!seen && !chosen) {
            // Among pictures, the odd one that isn't says what it is
            val t = context.ink(context.sp(if (w > 100 * d) 13f else 11.5f), Kit.Fixed.IVORY, 500); p.reset(); p.shader = LinearGradient(0f, w - 34 * d, 0f, w, 0, 0xD90E1311.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, w - 34 * d, w, w, p); p.shader = null
            c.drawText(TextUtils.ellipsize(i.name, t, w - 12 * d, TextUtils.TruncateAt.MIDDLE).toString(), 6 * d, w - 7 * d, t)
        }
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
        val k = keep ?: return; val w = width.toFloat(); val h = height.toFloat(); val gap = 34 * d; val half = (w - gap) / 2; val q = 50 * d
        if (isPressed) { p.reset(); p.isAntiAlias = true; p.color = Kit.HAIRLINE; c.drawRoundRect(-8 * d, 2 * d, w + 8 * d, h - 2 * d, 2 * d, 2 * d, p) }
        fun side(x: Float, f: Item, b: Bitmap?, stays: Boolean) {
            val sv = if (stays) c.save() else c.saveLayerAlpha(x, 0f, x + half, h, 140); r.set(x, (h - q) / 2, x + q, (h + q) / 2); face(c, f, b, RectF(r))
            val n = context.ink(context.sp(15f), Kit.INK); val u = context.ink(context.sp(13.5f), if (stays) Kit.CHAMPAGNE else Kit.MUTED); val left = x + q + 10 * d; val room = half - q - 10 * d; val y = h / 2 - 3 * d
            c.drawText(TextUtils.ellipsize(f.name, n, room, TextUtils.TruncateAt.MIDDLE).toString(), left, y, n); c.drawText(TextUtils.ellipsize((if (stays) "Keep, in " else "Bin, in ") + Reader.title(f.path.substringBeforeLast('/')), u, room, TextUtils.TruncateAt.END).toString(), left, y + context.sp(19f), u); c.restoreToCount(sv)
        }
        side(0f, k, pic2, true); side(half + gap, i, pic, false)
        Pack.edge(c, half + 4 * d, half + gap - 4 * d, h / 2, d, Kit.CHAMPAGNE)
        p.reset(); p.color = Kit.HAIRLINE; c.drawRect(0f, h - 1, w, h, p)
    }

    private fun tick(c: Canvas, x: Float, y: Float) { p.reset(); p.color = Kit.Fixed.CHAMPAGNE; c.drawRect(x - 10 * d, y - 10 * d, x + 10 * d, y + 10 * d, p); MarkView.draw(c, Mark.TICK, x, y, 17 * d, Kit.Fixed.VISCONTI_GROUND, p, Path()) }

    companion object {
        const val LINES = 3
        /** Smaller across, slightly smaller letters, but never too small to read. */
        fun letters(wide: Float) = if (wide > 120) 14f else if (wide > 80) 13f else 12f
        /** Room for a line to turn at the marks file names are made of, not only at spaces. */
        fun broken(n: String) = n.replace("_", "_\u200B").replace("-", "-\u200B").replace(".", "\u200B.")
    }
}
