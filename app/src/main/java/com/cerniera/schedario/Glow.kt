package com.cerniera.schedario

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.cerniera.kit.Kit
import com.cerniera.kit.withAlpha
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private fun rgb(v: Int) = v or (255 shl 24)
private fun Paint.fresh() { reset(); isAntiAlias = true }
private const val PI1 = PI.toFloat()

/** A picture made off the main thread and kept until what it shows has changed; the last one stands in until the next is ready. */
class Still(private val told: () -> Unit) {
    var b: Bitmap? = null; private set; private var key = ""; var since = 0L; private set
    fun ask(k: String, w: Int, h: Int, paint: (Canvas) -> Unit) { if (k == key || w <= 0 || h <= 0) return; key = k; Reader.later { val n = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); runCatching { paint(Canvas(n)) }; Reader.main.post { if (key == k) { if (b == null) since = android.os.SystemClock.uptimeMillis(); b = n; told() } } } }
}

/** The page behind everything: near black, with a current of green light that holds the side rail and feeds the page. In dp. */
object Sky {
    private fun curve(v: FloatArray, dx: Float = 0f, dy: Float = 0f, o: Float = 0f, f: Float = 0f) = Path().apply { moveTo(v[0] + dx * o, v[1] + dy * o); var j = 2; while (j < v.size) { cubicTo(v[j] + dx * o, v[j + 1] + dy * o, v[j + 2] + dx * o * (1 - .28f * f), v[j + 3] + dy * o, v[j + 4] + dx * o, v[j + 5] + dy * o * (1 + .2f * f)); j += 6 } }
    private fun silk(c: Canvas, p: Paint, v: FloatArray, dx: Float, dy: Float, n: Int, step: Float, colour: Int, a: Float, mode: BlendMode) { for (i in n downTo 0) { val f = i.toFloat() / n; p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = step * 2.3f; p.color = withAlpha(colour, a * (1 - f).pow(2.1f)); p.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL); p.blendMode = mode; c.drawPath(curve(v, dx, dy, i * step, f), p) } }

    /** Where the bright edges run, for a page [w] by [h] with a rail [r] wide, or none. */
    fun lines(w: Float, h: Float, r: Float): Pair<FloatArray, FloatArray> {
        val a = if (r > 0) floatArrayOf(r + 34, -20f, r - 6, h * .16f, r + 22, h * .27f, r + 16, h * .40f, r + 10, h * .54f, r - 44, h * .60f, r - 34, h * .74f, r - 24, h * .90f, r + 40, h - 6, w * .62f, h + 26)
            else floatArrayOf(-20f, h * .60f, w * .12f, h * .70f, w * .02f, h * .86f, w * .34f, h * .95f, w * .6f, h * 1.03f, w * .8f, h * .98f, w + 30, h * .86f)
        val x = if (r > 0) r + w * .34f else w * .52f; return a to floatArrayOf(x, -24f, x + w * .12f, h * .10f, w * .90f, h * .05f, w + 30, h * .19f)
    }
    fun paint(c: Canvas, w: Float, h: Float, r: Float, n: Boolean) {
        val p = Paint(); c.drawColor(if (n) 0xFF050907.toInt() else 0xFFEAE4D7.toInt()); p.shader = RadialGradient(w * .75f, h * .95f, h * .8f, if (n) 0xA0123526.toInt() else 0x80B9C9B4.toInt(), 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p)
        val col = rgb(if (n) 0x468C5C else 0x5C8A68); val a = if (n) .125f else .10f; val mode = if (n) BlendMode.SCREEN else BlendMode.MULTIPLY; val (l, t) = lines(w, h, r)
        if (r > 0) { silk(c, p, l, -1f, .05f, 34, 4.2f, col, a, mode); silk(c, p, l, .6f, -.5f, 12, 3f, col, a * .5f, mode) } else silk(c, p, l, -.35f, 1f, 26, 4.4f, col, a, mode)
        silk(c, p, t, .25f, -1f, 20, 4.6f, col, a * .8f, mode)
    }
    /** The rail's own edge, for what must stop at it. */
    fun shore(w: Float, h: Float, r: Float) = curve(lines(w, h, r).first)
    private var kept: Triple<String, Path, Path>? = null; private val p = Paint()
    /** The two bright edges, drawn sharp over the picture. */
    fun edges(c: Canvas, w: Float, h: Float, r: Float, a: Float = 1f) {
        val n = Kit.dark; val k = "$w|$h|$r"; val q = kept?.takeIf { it.first == k } ?: lines(w, h, r).let { Triple(k, curve(it.first), curve(it.second)) }.also { kept = it }
        fun edge(e: Path, s: Shader?, colour: Int) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = colour; p.shader = s; p.setShadowLayer(13f, 0f, 0f, withAlpha(0xFF7FD39A.toInt(), (if (n) 1f else .5f) * a)); if (s == null) p.alpha = (p.alpha * a).toInt(); c.drawPath(e, p); if (a > .5f) c.drawPath(e, p) }
        // Behind a page of names it is only a glimmer
        if (r > 0) edge(q.second, LinearGradient(0f, 0f, 0f, h, if (n) intArrayOf(0x00CFE8C0, rgb(0xF0E2B0), rgb(0xC9EFC4), rgb(0x7FD39A)) else intArrayOf(0x00CFE8C0, rgb(0x8A6A34), rgb(0x4F7A5A), rgb(0x4F7A5A)), floatArrayOf(0f, .3f, .62f, 1f), Shader.TileMode.CLAMP), -1)
        else edge(q.second, null, if (n) 0x80A9DCB4.toInt() else 0x704F7A5A)
        edge(q.third, null, if (n) 0x60BFE6C2 else 0x504F7A5A)
    }
}

/** Free space as a leaf: the more room, the fuller it grows. In dp, [w] by [h]; [share] is how much of the phone is free. */
object Frond {
    private val p = Paint(); private val q = Path()
    /** Where its middle is, for what flies to it. */
    fun heart(w: Float, h: Float, share: Float): Pair<Float, Float> { val wide = w > 560; val x = w * if (wide) .57f else .59f; return x to mid(x, w, h, wide) }
    private fun mid(x: Float, w: Float, h: Float, wide: Boolean) = h * (if (wide) .55f else .70f) + sin(x / w * 6.1f + .7f) * if (wide) 15f else 9f

    fun draw(c: Canvas, w: Float, h: Float, share: Float, from: Float = 0f) {
        val n = Kit.dark; val wide = w > 560; val big = 13 + 30 * minOf(1f, share.pow(.55f) * 1.7f); val a = maxOf(w * if (wide) .40f else .30f, minOf(from, w * .55f)); val b = w * if (wide) .745f else .88f; val cy = h * if (wide) .55f else .70f
        fun mid(x: Float) = mid(x, w, h, wide)
        fun th(x: Float): Float { val u = (x - a) / (b - a); return if (u <= 0 || u >= 1) 0f else big * sin(PI1 * u.pow(.86f)).coerceAtLeast(0f).pow(.92f) }
        for (i in 0 until 7) {
            val s = (i - 3) * 8f; q.rewind(); var x = -6f
            while (x <= w + 6) { val inside = x > a && x < b; val e = minOf(1f, minOf(abs(x - a), abs(x - b)) / (w * .26f)); val y = if (inside) mid(x) + (if (i < 4) -1 else 1) * th(x) else mid(x) + s * e * e; if (x < -5) q.moveTo(x, y) else q.lineTo(x, y); x += 4 }
            p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = if (i == 3) 1.4f else .8f; p.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0x004FA074, if (n) 0x556CBF8C else 0x604F7A5A, if (n) 0xA0E3C68F.toInt() else 0x908A6A34.toInt(), 0x00E3C68F), floatArrayOf(0f, .25f, .8f, 1f), Shader.TileMode.CLAMP); c.drawPath(q, p)
        }
        q.rewind(); var x = a; q.moveTo(a, mid(a)); while (x <= b) { q.lineTo(x, mid(x) - th(x)); x += 2 }; x = b; while (x >= a) { q.lineTo(x, mid(x) + th(x) * .94f); x -= 2 }; q.close()
        p.fresh(); p.color = rgb(0x103524); p.setShadowLayer(22f, 0f, 0f, if (n) 0x553FAE74 else 0x44000000); c.drawPath(q, p); p.clearShadowLayer()
        p.shader = LinearGradient(a, 0f, b, 0f, intArrayOf(rgb(0x0F3A26), rgb(0x2F7D4C), rgb(0x7FA84E), rgb(0xD3B45C), rgb(0xF0D793)), floatArrayOf(0f, .34f, .66f, .88f, 1f), Shader.TileMode.CLAMP); c.drawPath(q, p)
        p.shader = LinearGradient(0f, cy - big, 0f, cy + big, intArrayOf(0x40FFFFFF, 0x08FFFFFF, 0xA800150A.toInt()), floatArrayOf(0f, .35f, 1f), Shader.TileMode.CLAMP); c.drawPath(q, p)
        c.save(); c.clipPath(q); val v = if (wide) 30 else 24; val e = Path(); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1f
        for (i in -3 until v) { val x0 = a + (b - a) * i / v; val x1 = x0 + (b - a) * .2f; e.moveTo(x0, mid(x0) + big * 1.1f); e.cubicTo(x0 + (x1 - x0) * .25f, mid(x0) + big * .2f, x0 + (x1 - x0) * .55f, mid(x1) - big * .3f, x1, mid(x1) - big * 1.1f) }
        p.color = 0x4AEAFFCE; c.drawPath(e, p); c.translate(2.4f, 1f); p.color = 0x5500200F; c.drawPath(e, p); c.restore()
        for (m in floatArrayOf(-1f, .94f)) { q.rewind(); q.moveTo(a, mid(a)); x = a; while (x <= b) { q.lineTo(x, mid(x) + m * th(x)); x += 2 }; p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f; p.shader = LinearGradient(a, 0f, b, 0f, intArrayOf(rgb(0x8FD3A2), rgb(0xEAF3B8), rgb(0xFFE2A0)), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP); p.setShadowLayer(8f, 0f, 0f, 0xFFD9F0A0.toInt()); c.drawPath(q, p) }
    }
}

/**
 * Storage as one ribbon of light inside glass. It never breaks: at each waist it turns over, one edge becoming the
 * other, so a single line runs from end to end. Every point eases to the next, and there is never a corner. In dp.
 */
class Ribbon(val w: Float, private val sizes: LongArray) {
    class Sort(val id: String, val word: String, val skin: Skin, val body: Int, val lit: Int)
    private val n = SORTS.size; private val h = HIGH; private val all = sizes.sum().coerceAtLeast(1L).toFloat(); val wide = w > 560
    /** Where each kind starts and ends. */
    val spans: List<Pair<Float, Float>>
    private val wd: FloatArray; private val hh: FloatArray; private val kx = ArrayList<Float>(); private val kh = ArrayList<Float>(); private val km = ArrayList<Float>()
    private class Turn(val x: Float, val s: Float, val up: Boolean)
    private val turns: List<Turn>
    init {
        val lead = if (wide) 128f else 12f; val end = if (wide) 30f else 12f; val room = w - lead - end; val least = minOf(if (wide) 82f else 60f, room / n); val ex = FloatArray(n) { (sizes[it] / all).pow(.6f) }; val sum = ex.sum().coerceAtLeast(.001f); wd = FloatArray(n) { least + (room - least * n) * ex[it] / sum }
        var x = lead; spans = wd.map { v -> val a = x; x += v; a to x }; hh = FloatArray(n) { 34 + 11 * minOf(1f, (sizes[it] / all).pow(.34f) * 1.1f) }
        fun rest(a: Float, b: Float, m: Float) { kx += a; kh += b; km += m }
        rest(if (wide) 96f else 3f, .6f, if (wide) 5f else 3f); for (i in 0 until n) { rest((spans[i].first + spans[i].second) / 2, hh[i], 0f); if (i < n - 1) rest(spans[i].second, 12 + .10f * minOf(wd[i], wd[i + 1]), if (i % 2 == 1) 6f else -6f) }; rest(w - 3, .6f, -3f)
        turns = (0 until n - 1).map { Turn(spans[it].second, minOf(wd[it], wd[it + 1]) * .40f, it % 2 == 1) }
    }
    private fun at(k: List<Float>, x: Float): Float { if (x <= kx[0]) return k[0]; for (i in 1 until kx.size) if (x <= kx[i]) { val u = (x - kx[i - 1]) / (kx[i] - kx[i - 1]); return k[i - 1] + (k[i] - k[i - 1]) * (1 - cos(PI1 * u)) / 2 }; return k.last() }
    private fun top(x: Float) = h / 2 + at(km, x) - at(kh, x)
    private fun bot(x: Float) = h / 2 + at(km, x) + at(kh, x)
    private fun cross(j: Turn, x: Float): Float { val u = ((x - j.x + j.s) / (2 * j.s)).coerceIn(0f, 1f); val e = u * u * u * (u * (u * 6 - 15) + 10); val t = top(x); val b = bot(x); return if (j.up) b + (t - b) * e else t + (b - t) * e }
    private val x0 = kx.first(); private val x1 = kx.last()
    private fun run(p: Path, a: Float, b: Float, step: Float, first: Boolean, f: (Float) -> Float) { var x = a; var go = first; while (if (step > 0) x <= b else x >= b) { if (go) p.moveTo(x, f(x)) else p.lineTo(x, f(x)); go = false; x += step } }
    private fun piece(i: Int) = Path().apply {
        val a = turns.getOrNull(i - 1); val b = turns.getOrNull(i); val l = a?.let { it.x - it.s } ?: x0; val r = b?.let { it.x + it.s } ?: x1
        fun t(x: Float) = if (b != null && !b.up && x > b.x - b.s) cross(b, x) else if (a != null && a.up && x < a.x + a.s) cross(a, x) else top(x)
        fun u(x: Float) = if (b != null && b.up && x > b.x - b.s) cross(b, x) else if (a != null && !a.up && x < a.x + a.s) cross(a, x) else bot(x)
        run(this, l, r, 1f, true, ::t); run(this, r, l, -1f, false, ::u); close()
    }
    /** The running line: over the first crest, across, under the second, and on. */
    val line: FloatArray = ArrayList<Float>().apply { var x = x0; while (x <= x1) { val j = turns.firstOrNull { abs(x - it.x) <= it.s }; add(x); add(if (j != null) cross(j, x) else if (turns.count { x > it.x } % 2 == 1) bot(x) else top(x)); x += 1f } }.toFloatArray()

    fun paint(c: Canvas, night: Boolean) {
        val p = Paint(); val r = h / 2; val box = RectF(0f, 0f, w, h); val glass = Path().apply { addRoundRect(box, r, r, Path.Direction.CW) }
        p.fresh(); p.shader = LinearGradient(0f, 0f, w, 0f, if (night) intArrayOf(rgb(0x2C3331), rgb(0x121816), rgb(0x0B100E)) else intArrayOf(rgb(0xC6C0B1), rgb(0xB2AC9D), rgb(0xA9A394)), floatArrayOf(0f, .34f, 1f), Shader.TileMode.CLAMP); p.setShadowLayer(11f, 0f, 6f, 0x88000000.toInt()); c.drawPath(glass, p)
        c.save(); c.clipPath(glass); val whole = Path().apply { run(this, x0, x1, 1f, true, ::top); run(this, x1, x0, -1f, false, ::bot); close() }; p.fresh(); p.color = rgb(0x0A0F0C); p.setShadowLayer(13f, 0f, 4f, 0xCC000000.toInt()); c.drawPath(whole, p)
        for (i in 0 until n) {
            val s = SORTS[i]; fun dim(k: Float) = rgb((((s.body shr 16) and 255) * k).toInt() shl 16 or ((((s.body shr 8) and 255) * k).toInt() shl 8) or ((s.body and 255) * k).toInt())
            val q = piece(i)
            c.save(); c.clipPath(q); p.fresh(); p.shader = LinearGradient(0f, r - hh[i], 0f, r + hh[i], intArrayOf(s.body, dim(.62f), dim(.26f)), null, Shader.TileMode.CLAMP); c.drawRect(box, p)
            for ((x, o) in listOf(spans[i].first - 6 to SORTS.getOrElse(i - 1) { s }.body, spans[i].second + 6 to SORTS.getOrElse(i + 1) { s }.body)) { p.shader = RadialGradient(x, r, wd[i] * .62f, withAlpha(o, .55f), withAlpha(o, 0f), Shader.TileMode.CLAMP); c.drawRect(box, p) }
            p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = withAlpha(s.lit, .55f); p.maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL); c.drawPath(q, p); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = .8f; p.color = 0x16FFFFFF
            for (k in 1 until 5) { val f = k / 5f; val g = Path(); run(g, maxOf(x0, spans[i].first - 40), minOf(x1, spans[i].second + 40), 2f, true) { x -> top(x) + (bot(x) - top(x)) * (f + .10f * sin((x - x0) * .021f + k * .8f)) }; c.drawPath(g, p) }
            c.restore()
        }
        val tint = LinearGradient(0f, 0f, w, 0f, IntArray(n) { SORTS[it].lit }, FloatArray(n) { (spans[it].first + spans[it].second) / 2 / w }, Shader.TileMode.CLAMP); p.fresh(); p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.shader = tint; p.strokeWidth = 1f; p.alpha = 107
        for (f in listOf(::top, ::bot)) c.drawPath(Path().apply { run(this, x0, x1, 1f, true, f) }, p); p.alpha = 255; p.strokeWidth = 1.7f; val l = strand(0, line.size / 2); p.setShadowLayer(5f, 0f, 3f, 0x99000000.toInt()); c.drawPath(l, p); p.setShadowLayer(6f, 0f, 0f, 0xA0FFF6D8.toInt()); c.drawPath(l, p); c.restore()
        p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f; p.shader = LinearGradient(0f, 0f, w, h * .6f, intArrayOf(0x78FFFFFF, 0x30FFFFFF, 0x20FFFFFF, rgb(0xF4D696)), floatArrayOf(0f, .35f, .8f, 1f), Shader.TileMode.CLAMP); c.drawRoundRect(.7f, .7f, w - .7f, h - .7f, r, r, p)
    }
    private fun strand(a: Int, b: Int, out: Path = Path()) = out.apply { rewind(); for (i in a until minOf(b, line.size / 2)) if (i == a) moveTo(line[i * 2], line[i * 2 + 1]) else lineTo(line[i * 2], line[i * 2 + 1]) }

    /** One light runs the whole line, as Fold Motion's do: a single head, the line behind it left glowing, then at rest. [u] past 1.55 is over. */
    private val q = Paint(); private val s = Path()
    fun sweep(c: Canvas, u: Float) {
        if (u <= 0 || u > 1.55f) return; val m = line.size / 2; val e = minOf(1f, u); val k = if (e < .5f) 2 * e * e else 1 - (2 - 2 * e) * (2 - 2 * e) / 2; val at = (k * (m - 1)).toInt(); val fade = if (u > 1) maxOf(0f, 1 - (u - 1) / .55f) else 1f
        fun seg(a: Int, colour: Int, wide: Float, glow: Float) { if (at - a < 2) return; q.fresh(); q.style = Paint.Style.STROKE; q.strokeCap = Paint.Cap.ROUND; q.strokeJoin = Paint.Join.ROUND; q.strokeWidth = wide; q.color = colour; if (glow > 0) q.setShadowLayer(glow, 0f, 0f, 0xFFFFDF9A.toInt()); c.drawPath(strand(a, at + 1, s), q) }
        seg(0, withAlpha(rgb(0xFFF0CD), .42f * fade), 1.8f, 7f); if (u > 1) return
        val tail = m * .20f * sin(PI1 * minOf(1f, e * 1.02f)) + 8; for (i in 0 until 6) seg(maxOf(0, (at - tail * (1 - i / 6f)).toInt()), withAlpha(rgb(0xFFF6DC), .13f + .07f * i), 1.4f + i * .25f, if (i == 5) 6f else 0f)
        val x = line[at * 2]; val y = line[at * 2 + 1]; q.fresh(); q.shader = RadialGradient(x, y, 22f, intArrayOf(rgb(0xFFFDF4), 0xE0FFF0C8.toInt(), 0x50FFD98A, 0x00FFD98A), floatArrayOf(0f, .12f, .4f, 1f), Shader.TileMode.CLAMP); c.drawCircle(x, y, 22f, q)
    }
    companion object {
        const val HIGH = 96f
        val SORTS = listOf(Sort(Sets.PHOTOS, "Photos", Skin.PHOTOS, rgb(0x3E8C46), rgb(0xB2D678)), Sort(Sets.FILMS, "Films", Skin.FILMS, rgb(0xB08024), rgb(0xF4C460)), Sort(Sets.MUSIC, "Music", Skin.MUSIC, rgb(0x623E94), rgb(0xB692E0)), Sort(Sets.PAPERS, "Docs", Skin.DOCUMENTS, rgb(0xB09262), rgb(0xF0DCB4)), Sort(Sets.ALL_APPS, "Apps", Skin.APPS, rgb(0x687070), rgb(0xCED4D2)))
    }
}

/** The bin: a real glass, with what was thrown away standing in it. A square of [w] dp. */
object Vessel {
    class Card(val i: Item, val pic: Bitmap?)
    fun spots(w: Float) = List(4) { i -> val r = w * .38f * .62f; Triple(w / 2 + (i - 1.5f) * r * .5f, w * .27f + w * .63f * .34f - w * .02f + floatArrayOf(4f, -9f, 0f, -4f)[i] + 16, floatArrayOf(-.22f, .10f, -.06f, .24f)[i]) }

    private fun cup(cx: Float, r: Float, rb: Float, yt: Float, yb: Float, ry: Float) = Path().apply {
        moveTo(cx - r, yt); cubicTo(cx - r * .98f, yt + (yb - yt) * .6f, cx - rb * 1.06f, yb - ry, cx - rb, yb - ry * .6f); cubicTo(cx - rb * .8f, yb + ry * .7f, cx + rb * .8f, yb + ry * .7f, cx + rb, yb - ry * .6f); cubicTo(cx + rb * 1.06f, yb - ry, cx + r * .98f, yt + (yb - yt) * .6f, cx + r, yt)
        arcTo(RectF(cx - r, yt - r * .20f, cx + r, yt + r * .20f), 0f, -180f, false); close()
    }
    fun paint(c: Canvas, w: Float, cards: List<Card>, n: Boolean) {
        val h = w; val p = Paint(); val cx = w / 2; val r = w * .38f; val yt = h * .27f; val yb = h * .90f; val rb = r * .74f; val z = w / 112
        c.save(); c.translate(cx, yb); c.scale(1f, .28f); p.shader = RadialGradient(0f, 0f, r * 1.35f, if (n) 0x70F6CF82 else 0x408A6A34, 0, Shader.TileMode.CLAMP); c.drawCircle(0f, 0f, r * 1.35f, p); c.restore()
        val out = cup(cx, r, rb, yt, yb, 9 * z); p.fresh(); p.shader = LinearGradient(cx - r, 0f, cx + r, 0f, if (n) intArrayOf(0x38CFE9E2, 0x401A2A26, 0x300B1512, 0x40E9DCB6) else intArrayOf(0xA0FFFFFF.toInt(), 0x50FFFFFF, 0x40FFFFFF, 0xA0E9DCB6.toInt()), floatArrayOf(0f, .16f, .6f, 1f), Shader.TileMode.CLAMP); c.drawPath(out, p)
        val r2 = r * .62f; val t2 = yt + (yb - yt) * .34f; val b2 = yb - 7 * z; val src = Rect()
        cards.take(4).zip(spots(w)).forEach { (k, q) ->
            c.save(); c.translate(q.first, q.second); c.rotate(q.third * 57.3f); val s = w * .13f; val at = RectF(-s, -s * 1.3f, s, s * 1.9f); p.fresh(); p.color = rgb(0x222222); p.setShadowLayer(6f, 0f, 1f, 0x99000000.toInt()); c.drawRoundRect(at, 4f, 4f, p); p.clearShadowLayer()
            c.clipPath(Path().apply { addRoundRect(at, 4f, 4f, Path.Direction.CW) }); Thing.draw(c, k.i, k.pic, at, src, p); p.fresh(); p.color = 0x55FFFFFF; c.drawRect(-s, -s * 1.3f, s, -s * 1.3f + 1, p); c.restore()
        }
        val inn = cup(cx, r2, r2 * .92f, t2 + 10 * z, b2, 6 * z); p.fresh(); p.shader = LinearGradient(0f, t2, 0f, b2, if (n) intArrayOf(0x4A8FD0CF, 0x664F9A9C, 0xA0E7CF92.toInt()) else intArrayOf(0x507FB0AE, 0x706FA3A2, 0xA0C79A4E.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP); c.drawPath(inn, p)
        p.shader = LinearGradient(cx - r2, 0f, cx + r2, 0f, intArrayOf(0x66FFFFFF, 0x08FFFFFF, 0, 0x44FFFFFF), floatArrayOf(0f, .2f, .8f, 1f), Shader.TileMode.CLAMP); c.drawPath(inn, p); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.1f; p.color = 0xA0E9F6F0.toInt(); c.drawPath(inn, p)
        p.strokeWidth = 1.3f; p.shader = LinearGradient(cx - r, yt, cx + r, yb, if (n) intArrayOf(0xD0FFFFFF.toInt(), 0x40FFFFFF, rgb(0xFFE3A8)) else intArrayOf(rgb(0x7A7466), 0x807A7466.toInt(), rgb(0xA97C3A)), null, Shader.TileMode.CLAMP); c.drawPath(out, p); p.shader = null; p.color = if (n) 0xB8FFFFFF.toInt() else rgb(0x7A7466); c.drawOval(cx - r, yt - r * .2f, cx + r, yt + r * .2f, p)
        for ((x, a) in listOf(-.80f to .6f, .84f to .3f)) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 2.6f * z; p.color = withAlpha(-1, a); c.drawPath(Path().apply { moveTo(cx + r * x, yt + 14 * z); quadTo(cx + r * x * .97f, yt + (yb - yt) * .55f, cx + r * x * .84f, yb - 17 * z) }, p) }
        p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * z; p.color = rgb(if (n) 0xFFDF9D else 0xA97C3A); p.setShadowLayer(10f, 0f, 0f, 0xFFFFD98A.toInt()); c.drawArc(cx - rb * .98f, yb - 3 * z - 6 * z, cx + rb * .98f, yb + 3 * z, 8.6f, 162.8f, false, p)
    }
}
