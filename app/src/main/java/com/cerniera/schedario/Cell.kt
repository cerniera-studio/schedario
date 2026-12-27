package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextUtils
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.cerniera.kit.Kit
import com.cerniera.kit.text.ink

/**
 * One thing in a folder, drawn one of three ways: a drawer with its contents showing, a tile in a
 * gallery, or a row. A drawer is a dark opening, the newest files standing in it, and a front in the
 * chosen finish with the folder's name on a card in a brass holder.
 */
class Cell(ctx: Context) : View(ctx) {
    enum class Way { DRAWER, TILE, ROW }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path(); private val r = RectF(); private val src = Rect()

    var item: Item? = null; private set
    private var way = Way.ROW
    private var front = Front.AVORIO
    private var cut = 0
    private var inside: List<Item> = emptyList()
    private val pics = HashMap<String, Bitmap>()
    private var haze: Bitmap? = null; private var hazeOf = ""
    /** Chosen, with others or alone. */
    var chosen = false; set(v) { if (field != v) { field = v; invalidate(); describe() } }
    /** A file is held over this drawer: it opens to take it. 0 to 1. */
    private var open = 0f
    var offered = false; set(v) { if (field == v) return; field = v; android.animation.ValueAnimator.ofFloat(open, if (v) 1f else 0f).setDuration(160).apply { interpolator = Kit.ease; addUpdateListener { open = it.animatedValue as Float; invalidate() } }.start() }
    /** Being carried: its place stays, faintly. */
    var lifted = false; set(v) { if (field != v) { field = v; alpha = if (v) .32f else 1f } }

    fun show(i: Item, how: Way, f: Front, place: Int) {
        val same = item == i && way == how && front == f
        item = i; way = how; front = f; cut = place % 3
        if (!same) { inside = emptyList(); pics.clear(); hazeOf = ""; open = 0f; offered = false; lifted = false }
        describe(); isActivated = false
        if (i.dir) Reader.glimpse(i) { l -> if (item == i) { inside = l; l.forEach(::want); invalidate() } } else want(i)
        invalidate()
    }

    private fun describe() { item?.let { contentDescription = it.name + ", " + (if (it.dir) "folder, " else "") + Words.under(it) + if (chosen) ", chosen" else "" } }

    private fun size() = when (way) { Way.ROW -> (92 * d).toInt(); Way.DRAWER -> (100 * d).toInt(); Way.TILE -> (if (width > 0) width else (140 * d).toInt()).let { ((it + 63) / 64) * 64 } }.coerceIn(96, 720)

    private fun want(i: Item) {
        val of = item
        Reader.picture(context, i, size()) { b -> if (item == of && b != null) { pics[i.path] = b; hazeOf = ""; invalidate() } }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { hazeOf = ""; if (way == Way.TILE && ow != 0) item?.let { if (!it.dir) want(it) } }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onInitializeAccessibilityNodeInfo(n: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(n); n.isSelected = chosen }

    override fun onDraw(c: Canvas) {
        val i = item ?: return
        c.save()
        if (isPressed && way != Way.ROW) c.scale(.975f, .975f, width / 2f, height / 2f)
        when (way) { Way.ROW -> row(c, i); Way.TILE -> if (i.dir) drawer(c, i) else tile(c, i); Way.DRAWER -> drawer(c, i) }
        c.restore()
        if (isFocused || isSelected) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawRoundRect(d, d, width - d, height - d, 13 * d, 13 * d, p) }
    }

    // ---- The drawer --------------------------------------------------------------------------------

    private fun drawer(c: Canvas, i: Item) {
        val w = width.toFloat(); val h = height.toFloat(); val rad = minOf(13 * d, h * .2f)
        path.rewind(); path.addRoundRect(0f, 0f, w, h, rad, rad, Path.Direction.CW)
        c.save(); c.clipPath(path)
        hold(c, w, h)
        // The front, slid a little further out while something is held over it
        val fh = Math.round(h * .62f); val top = h - fh + open * h * .13f
        c.save(); c.translate(0f, top)
        p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(0f, -9 * d, 0f, 0f, 0, 0x59000000, Shader.TileMode.CLAMP); c.drawRect(0f, -9 * d, w, 0f, p); p.shader = null
        if (front.glass) frosted(c, w, h, fh)
        p.reset(); p.isFilterBitmap = true
        c.drawBitmap(Materials.front(front, width, fh, d, cut), 0f, 0f, p)
        // Its name stays where it was: it's the one thing to read just as something is let go over it
        card(c, i, w, fh - open * h * .13f)
        c.restore(); c.restore()
        if (chosen) tick(c, w - 17 * d, 17 * d)
    }

    /** The opening and what stands in it. */
    private fun hold(c: Canvas, w: Float, h: Float) {
        p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(0f, 0f, 0f, h * .46f, Materials.HOLE, Materials.HOLE_NEAR, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p)
        // The front edge of the cabinet throws its shade on the back of the opening
        p.shader = LinearGradient(0f, 0f, 0f, 7 * d, 0x66000000, 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, 7 * d, p); p.shader = null
        val tops = if (front.glass) floatArrayOf(.10f, .075f, .12f, .06f) else floatArrayOf(.25f, .18f, .23f, .13f)
        val lean = floatArrayOf(-3f, 2f, -1.5f, 3f)
        val side = 9 * d; val room = w - 2 * side
        inside.asReversed().forEachIndexed { k, f ->
            r.set(side + room * (.03f + .22f * k), h * tops[k], side + room * (.35f + .22f * k), h * 1.12f)
            c.save(); c.rotate(lean[k], r.centerX(), h)
            p.reset(); p.isAntiAlias = true; p.setShadowLayer(3 * d, 0f, -d * .5f, 0x66000000); p.color = 0xFF808080.toInt(); c.drawRoundRect(r, 3 * d, 3 * d, p); p.clearShadowLayer()
            path.rewind(); path.addRoundRect(r, 3 * d, 3 * d, Path.Direction.CW); c.clipPath(path)
            // A picture keeps its own shape at the top of its card rather than being stretched down it
            thing(c, f, RectF(r.left, r.top, r.right, if (Reader.drawn(f) && f.kind != Kind.AUDIO) r.bottom else r.top + r.width() * 1.35f), f.name.hashCode())
            c.restore()
        }
        path.rewind(); path.addRoundRect(0f, 0f, w, h, 13 * d, 13 * d, Path.Direction.CW)
    }

    /** Frosted glass: a small copy of the opening, softened once and kept, so a swipe never blurs anything afresh. */
    private fun frosted(c: Canvas, w: Float, h: Float, fh: Int) {
        val key = "$width $height ${Kit.dark} ${inside.hashCode()} ${pics.size}"
        if (hazeOf != key) {
            val k = 7f; val bw = (w / k).toInt().coerceAtLeast(8); val bh = (h / k).toInt().coerceAtLeast(8)
            haze = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888).also { b -> val s = Canvas(b); s.scale(bw / w, bh / h); hold(s, w, h); soften(b); soften(b) }
            hazeOf = key
        }
        val b = haze ?: return
        c.save(); c.clipPath(Materials.outline(w, fh.toFloat(), d))
        p.reset(); p.isFilterBitmap = true; p.colorFilter = RICH
        src.set(0, 0, b.width, b.height); r.set(0f, fh - h, w, fh.toFloat()); c.drawBitmap(b, src, r, p)
        p.colorFilter = null; c.restore()
    }

    private fun card(c: Canvas, i: Item, w: Float, fh: Float) {
        val small = w < 130 * d
        val name = context.ink(resources.displayMetrics.let { context.sp(if (small) 13f else 15.5f) }, front.ink, 500)
        val side = (if (small) 6 else 9) * d; val high = (name.descent() - name.ascent()) + 12 * d
        r.set(side, fh - side - high, w - side, fh - side)
        p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, front.card[0], front.card[1], Shader.TileMode.CLAMP); c.drawRoundRect(r, 5 * d, 5 * d, p)
        // Let in under the holder's lip
        p.shader = LinearGradient(0f, r.top, 0f, r.top + 3.5f * d, 0x30000000, 0, Shader.TileMode.CLAMP); c.drawRoundRect(r, 5 * d, 5 * d, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = front.lip; c.drawLine(r.left + 5 * d, r.bottom + 1.2f * d, r.right - 5 * d, r.bottom + 1.2f * d, p)
        p.strokeWidth = 1.5f * d; p.color = front.frame; c.drawRoundRect(r, 5 * d, 5 * d, p)
        val y = r.centerY() - (name.ascent() + name.descent()) / 2; val pad = (if (small) 6 else 9) * d
        var right = r.right - pad
        if (!small && i.count >= 0) { val n = context.ink(context.sp(13f), front.glow, 500); val s = i.count.toString(); right -= n.measureText(s); c.drawText(s, right, y, n); right -= 7 * d }
        c.drawText(TextUtils.ellipsize(i.name, name, right - r.left - pad, TextUtils.TruncateAt.END).toString(), r.left + pad, y, name)
    }

    // ---- Tiles and rows ------------------------------------------------------------------------------

    private fun tile(c: Canvas, i: Item) {
        val w = width.toFloat(); val h = height.toFloat(); val rad = 6 * d
        path.rewind(); path.addRoundRect(0f, 0f, w, h, rad, rad, Path.Direction.CW); c.save(); c.clipPath(path)
        r.set(0f, 0f, w, h); thing(c, i, RectF(r), i.name.hashCode())
        val pictured = i.kind == Kind.IMAGE || (i.kind == Kind.VIDEO && pics.containsKey(i.path))
        if (!pictured) {
            // No picture says what it is, so its name does
            val t = context.ink(context.sp(13f), Kit.Fixed.IVORY, 500); val high = t.descent() - t.ascent() + 9 * d
            p.reset(); p.color = 0xE60E1311.toInt(); c.drawRect(0f, h - high, w, h, p)
            c.drawText(TextUtils.ellipsize(i.name, t, w - 12 * d, TextUtils.TruncateAt.MIDDLE).toString(), 6 * d, h - high / 2 - (t.ascent() + t.descent()) / 2, t)
        }
        if (i.kind == Kind.VIDEO) { p.reset(); p.isAntiAlias = true; p.color = 0x990E1311.toInt(); c.drawCircle(w - 17 * d, h - 17 * d - if (pictured) 0f else 26 * d, 11 * d, p); MarkView.draw(c, Mark.PLAY, w - 16.3f * d, h - 17 * d - if (pictured) 0f else 26 * d, 14 * d, Kit.Fixed.IVORY, p, Path()) }
        if (chosen) { p.reset(); p.color = 0x4D0E1311; c.drawRect(0f, 0f, w, h, p) }
        c.restore()
        if (chosen) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = Kit.Fixed.CHAMPAGNE; c.drawRoundRect(1.25f * d, 1.25f * d, w - 1.25f * d, h - 1.25f * d, rad, rad, p); tick(c, w - 17 * d, 17 * d) }
    }

    private fun row(c: Canvas, i: Item) {
        val w = width.toFloat(); val h = height.toFloat()
        if (isPressed || chosen) { p.reset(); p.isAntiAlias = true; p.color = if (chosen) (Kit.CHAMPAGNE and 0xFFFFFF) or 0x2E000000 else Kit.HAIRLINE; c.drawRoundRect(0f, 2 * d, w, h - 2 * d, 10 * d, 10 * d, p) }
        val s = 46 * d; val x = 6 * d; val y = (h - s) / 2
        r.set(x, y, x + s, y + s)
        c.save(); path.rewind(); path.addRoundRect(r, 7 * d, 7 * d, Path.Direction.CW); c.clipPath(path)
        if (i.dir) little(c, x, y, s) else thing(c, i, RectF(r), i.name.hashCode())
        c.restore()
        if (chosen) { p.reset(); p.isAntiAlias = true; p.color = 0x660E1311; c.drawRoundRect(x, y, x + s, y + s, 7 * d, 7 * d, p); tick(c, x + s / 2, y + s / 2) }
        val name = context.ink(context.sp(16f), Kit.INK, 500); val under = context.ink(context.sp(13.5f), Kit.MUTED, 400)
        val left = x + s + 13 * d; val room = w - left - 8 * d
        val gap = 3 * d; val a = name.descent() - name.ascent(); val b = under.descent() - under.ascent(); var ty = (h - a - b - gap) / 2 - name.ascent()
        // A long file name gives up its middle: how it starts and what kind of file it is are what's read
        c.drawText(TextUtils.ellipsize(i.name, name, room, if (i.dir) TextUtils.TruncateAt.END else TextUtils.TruncateAt.MIDDLE).toString(), left, ty, name)
        ty += name.descent() + gap - under.ascent(); under.alpha = (under.alpha * quiet).toInt()
        c.drawText(TextUtils.ellipsize(Words.under(i), under, room, TextUtils.TruncateAt.END).toString(), left, ty, under)
        p.reset(); p.color = Kit.HAIRLINE; c.drawRect(left, h - 1, w - 4 * d, h, p)
    }

    /** A drawer the size of a stamp, for a folder in a list. */
    private fun little(c: Canvas, x: Float, y: Float, s: Float) {
        c.save(); c.translate(x, y); p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(0f, 0f, 0f, s * .5f, Materials.HOLE, Materials.HOLE_NEAR, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, s, s, p); p.shader = null
        inside.asReversed().take(3).forEachIndexed { k, f -> val q = RectF(s * (.1f + .27f * k), s * (.17f - .03f * k), s * (.38f + .27f * k), s); c.save(); c.clipRect(q); thing(c, f, q, f.name.hashCode()); c.restore() }
        val fh = Math.round(s * .58f); c.translate(0f, s - fh)
        if (front.glass) { p.reset(); p.color = 0x8CDFE8E1.toInt(); c.drawPath(Materials.outline(s, fh.toFloat(), d), p) }
        c.drawBitmap(Materials.front(front, s.toInt(), fh, d, cut), 0f, 0f, null); c.restore()
    }

    /** A file as itself: its own picture if it has one, else the paper, ledger, sleeve or film it is. */
    private fun thing(c: Canvas, i: Item, at: RectF, seed: Int) {
        // The frosted copy is drawn off screen, where pictures held in graphics memory can't go
        val b = pics[i.path]?.let { if (!c.isHardwareAccelerated && it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        if (b == null) { Art.draw(c, at, i.kind, seed, p); return }
        val k = maxOf(at.width() / b.width, at.height() / b.height); val sw = at.width() / k; val sh = at.height() / k
        // A page is read from its top; a picture from its middle
        val sx = (b.width - sw) / 2; val sy = if (i.kind == Kind.PDF) 0f else (b.height - sh) / 2
        src.set(sx.toInt(), sy.toInt(), Math.ceil((sx + sw).toDouble()).toInt().coerceAtMost(b.width), Math.ceil((sy + sh).toDouble()).toInt().coerceAtMost(b.height))
        p.reset(); p.isFilterBitmap = true; p.isAntiAlias = true; c.drawBitmap(b, src, at, p)
        if (i.kind == Kind.VIDEO && way != Way.TILE) Art.film(c, at, p)
    }

    private fun tick(c: Canvas, x: Float, y: Float) {
        p.reset(); p.isAntiAlias = true; p.color = Kit.Fixed.CHAMPAGNE; c.drawCircle(x, y, 11 * d, p)
        MarkView.draw(c, Mark.TICK, x, y, 17 * d, Kit.Fixed.VISCONTI_GROUND, p, Path())
    }

    companion object {
        /** Concentrato: the small print of every row, fading while a pane is flung across. */
        var quiet = 1f
        private val RICH = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.55f) })

        /** One pass of a 5 by 5 box over a very small picture. */
        private fun soften(b: Bitmap) {
            val w = b.width; val h = b.height; val a = IntArray(w * h); b.getPixels(a, 0, w, 0, 0, w, h); val o = IntArray(w * h)
            fun pass(from: IntArray, to: IntArray, step: Int, len: Int, lines: Int, jump: Int) {
                for (l in 0 until lines) for (q in 0 until len) {
                    var rr = 0; var g = 0; var bb = 0
                    for (k in -2..2) { val v = from[l * jump + (q + k).coerceIn(0, len - 1) * step]; rr += v shr 16 and 255; g += v shr 8 and 255; bb += v and 255 }
                    to[l * jump + q * step] = (255 shl 24) or (rr / 5 shl 16) or (g / 5 shl 8) or bb / 5
                }
            }
            pass(a, o, 1, w, h, w); pass(o, a, w, h, w, 1); b.setPixels(a, 0, w, 0, 0, w, h)
        }
    }
}
