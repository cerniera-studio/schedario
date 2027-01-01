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

    /** [want]: how full it would be, drawn as an outline round it; 0 for none. [cap]: how far it may swell, where words stand over it. */
    fun draw(c: Canvas, w: Float, h: Float, share: Float, from: Float = 0f, want: Float = 0f, cap: Float = 43f) {
        val n = Kit.dark; val wide = w > 560; fun full(s: Float) = 13 + (cap - 13) * minOf(1f, s.pow(.55f) * 1.7f)
        val big = full(share); val a = maxOf(w * if (wide) .40f else .30f, minOf(from, w * .55f)); val b = w * if (wide) .745f else .88f; val cy = h * if (wide) .55f else .70f
        fun mid(x: Float) = mid(x, w, h, wide)
        fun th(x: Float): Float { val u = (x - a) / (b - a); return if (u <= 0 || u >= 1) 0f else big * sin(PI1 * u.pow(.86f)).coerceAtLeast(0f).pow(.92f) }
        for (i in 0 until 7) {
            val s = (i - 3) * 8f; q.rewind(); var x = -6f
            while (x <= w + 6) { val inside = x > a && x < b; val e = minOf(1f, minOf(abs(x - a), abs(x - b)) / (w * .26f)); val y = if (inside) mid(x) + (if (i < 4) -1 else 1) * th(x) else mid(x) + s * e * e; if (x < -5) q.moveTo(x, y) else q.lineTo(x, y); x += 4 }
            p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = if (i == 3) 1.4f else .8f; p.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0x004FA074, if (n) 0x556CBF8C else 0x604F7A5A, if (n) 0xA0E3C68F.toInt() else 0x908A6A34.toInt(), 0x00E3C68F), floatArrayOf(0f, .25f, .8f, 1f), Shader.TileMode.CLAMP); c.drawPath(q, p)
        }
        if (want > share) {
            val k = (full(want) + 3) / big; q.rewind(); var x = a; q.moveTo(a, mid(a)); while (x <= b) { q.lineTo(x, mid(x) - th(x) * k); x += 2 }; x = b; while (x >= a) { q.lineTo(x, mid(x) + th(x) * .94f * k); x -= 2 }; q.close()
            p.fresh(); p.color = withAlpha(Tint.lime, if (n) .20f else .18f); p.setShadowLayer(20f, 0f, 0f, withAlpha(Tint.lime, if (n) .8f else .4f)); c.drawPath(q, p); p.clearShadowLayer(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = Tint.lime; c.drawPath(q, p)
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
 * When the phone filled up, as one ribbon of light: a swell for each month, its height the true size of the files
 * dated in it, in the colour of whatever most of them are. All that came before runs off the edge in loose strands,
 * as it is more than could be drawn to scale. It never breaks: at each waist it turns over, one edge becoming the
 * other, so a single line runs from end to end. Every point eases to the next, and there is never a corner. In dp.
 * [l] and [r] are how far in its words keep; the light itself runs the whole width.
 */
class Ribbon(val w: Float, private val m: List<Sets.Swell>, private val l: Float, private val r: Float) {
    class Tone(val body: Int, val lit: Int)
    private val n = m.size; private val cy = HIGH / 2; private val slot = (w - l - r) / n; private val most = m.drop(1).maxOf { it.size }.coerceAtLeast(1L).toFloat(); private val tones = m.map { tone(it.mostly) }
    /** Where each month starts and ends. */
    val spans = List(n) { l + it * slot to l + (it + 1) * slot }
    private val hh = FloatArray(n) { if (it == 0) .7f else 1.3f + 26f * m[it].size / most }
    private val kx = ArrayList<Float>(); private val kh = ArrayList<Float>(); private val km = ArrayList<Float>()
    private class Turn(val x: Float, val s: Float, val up: Boolean)
    private val turns = (0 until n - 1).map { Turn(spans[it].second, slot * .40f, it % 2 == 1) }
    init {
        fun rest(a: Float, b: Float, c: Float) { kx += a; kh += b; km += c }
        rest(0f, .8f, 0f); for (i in 0 until n) { rest(mid(i), hh[i], 0f); if (i < n - 1) { val t = minOf(hh[i], hh[i + 1]); rest(spans[i].second, maxOf(1.1f, t * .30f), (if (i % 2 == 1) 1 else -1) * minOf(4f, t * .3f)) } }; rest(w, .4f, 0f)
    }
    fun mid(i: Int) = (spans[i].first + spans[i].second) / 2
    fun lit(i: Int) = tones[i].lit
    private fun at(k: List<Float>, x: Float): Float { if (x <= kx[0]) return k[0]; for (i in 1 until kx.size) if (x <= kx[i]) { val u = (x - kx[i - 1]) / (kx[i] - kx[i - 1]); return k[i - 1] + (k[i] - k[i - 1]) * (1 - cos(PI1 * u)) / 2 }; return k.last() }
    private fun top(x: Float) = cy + at(km, x) - at(kh, x)
    private fun bot(x: Float) = cy + at(km, x) + at(kh, x)
    private fun cross(j: Turn, x: Float): Float { val u = ((x - j.x + j.s) / (2 * j.s)).coerceIn(0f, 1f); val e = u * u * u * (u * (u * 6 - 15) + 10); val t = top(x); val b = bot(x); return if (j.up) b + (t - b) * e else t + (b - t) * e }
    private val x0 = 0f; private val x1 = w
    private fun run(p: Path, a: Float, b: Float, step: Float, first: Boolean, f: (Float) -> Float) { var x = a; var go = first; while (if (step > 0) x <= b else x >= b) { if (go) p.moveTo(x, f(x)) else p.lineTo(x, f(x)); go = false; x += step } }
    private fun piece(i: Int) = Path().apply {
        val a = turns.getOrNull(i - 1); val b = turns.getOrNull(i); val l = a?.let { it.x - it.s } ?: x0; val r = b?.let { it.x + it.s } ?: x1
        fun t(x: Float) = if (b != null && !b.up && x > b.x - b.s) cross(b, x) else if (a != null && a.up && x < a.x + a.s) cross(a, x) else top(x)
        fun u(x: Float) = if (b != null && b.up && x > b.x - b.s) cross(b, x) else if (a != null && !a.up && x < a.x + a.s) cross(a, x) else bot(x)
        val s = if (i == 1) spans[0].second else l; run(this, s, r, 1f, true, ::t); run(this, r, s, -1f, false, ::u); close()
    }
    /** The running line: over the first crest, across, under the second, and on. */
    val line: FloatArray = ArrayList<Float>().apply { var x = x0; while (x <= x1) { val j = turns.firstOrNull { abs(x - it.x) <= it.s }; add(x); add(if (j != null) cross(j, x) else if (turns.count { x > it.x } % 2 == 1) bot(x) else top(x)); x += 1f } }.toFloatArray()

    fun paint(c: Canvas, night: Boolean) {
        val p = Paint(); fun dim(v: Int, k: Float) = rgb((((v shr 16) and 255) * k).toInt().coerceAtMost(255) shl 16 or (((v shr 8) and 255) * k).toInt().coerceAtMost(255).shl(8) or ((v and 255) * k).toInt().coerceAtMost(255))
        val room = RectF(-PAD, -PAD, w + PAD, HIGH + PAD)
        // Each month lights the air about it, as far as it weighs
        for (i in 1 until n) { p.fresh(); p.shader = RadialGradient(mid(i), cy, slot * .8f, withAlpha(tones[i].body, (if (night) .36f else .20f) * m[i].size / most), withAlpha(tones[i].body, 0f), Shader.TileMode.CLAMP); c.drawRect(room, p) }
        // What came before: strands that gather into the first of the months
        val from = spans[0].second + slot * .1f; val pale = rgb(if (night) 0xD9CFA8 else 0x7C6A42)
        for (k in 0 until if (m[0].size > 0) 9 else 1) { val o = if (m[0].size > 0) (k - 4) * 4.6f else 0f; p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = if (k == 4 || m[0].size == 0L) 1.3f else .9f; p.shader = LinearGradient(0f, 0f, from, 0f, intArrayOf(withAlpha(pale, .10f), withAlpha(pale, .62f), withAlpha(pale, .85f)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(Path().apply { run(this, 0f, from, 2f, true) { x -> val u = 1 - x / from; cy + at(km, x) + o * (1 - cos(PI1 * u)) / 2 * (1 + .12f * sin(x * .05f + k)) } }, p) }
        val whole = Path().apply { run(this, from, x1, 1f, true, ::top); run(this, x1, from, -1f, false, ::bot); close() }; p.fresh(); p.color = rgb(0x0A0F0C); p.setShadowLayer(11f, 0f, 4f, if (night) 0xCC000000.toInt() else 0x66000000); c.drawPath(whole, p)
        for (i in 1 until n) {
            val s = tones[i]; val h = hh[i]; val q = piece(i)
            c.save(); c.clipPath(q); p.fresh(); p.shader = LinearGradient(0f, cy - h, 0f, cy + h, intArrayOf(dim(s.body, 1.12f), dim(s.body, .66f), dim(s.body, .26f)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP); c.drawRect(room, p)
            for ((x, o) in listOf(spans[i].first - 4 to if (i > 1) tones[i - 1].body else s.body, spans[i].second + 4 to tones.getOrElse(i + 1) { s }.body)) { p.shader = RadialGradient(x, cy, slot * .55f, withAlpha(o, .5f), withAlpha(o, 0f), Shader.TileMode.CLAMP); c.drawRect(room, p) }
            p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = minOf(6f, h * .5f); p.color = withAlpha(s.lit, .6f); p.maskFilter = BlurMaskFilter(minOf(5f, 1 + h * .25f), BlurMaskFilter.Blur.NORMAL); c.drawPath(q, p); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = .7f; p.color = withAlpha(s.lit, .20f)
            if (h > 4) for (k in 1 until 7) { val f = k / 7f; val g = Path(); run(g, maxOf(x0, spans[i].first - slot * .4f), minOf(x1, spans[i].second + slot * .4f), 2f, true) { x -> top(x) + (bot(x) - top(x)) * (f + .09f * sin(x * .03f + k * .9f)) }; c.drawPath(g, p) }
            c.restore()
        }
        fun edge(i: Int) = if (i == 0) pale else if (night) tones[i].lit else dim(tones[i].lit, .70f)
        val tint = LinearGradient(0f, 0f, w, 0f, intArrayOf(withAlpha(pale, .1f)) + IntArray(n) { edge(it) } + intArrayOf(withAlpha(edge(n - 1), 0f)), floatArrayOf(0f) + FloatArray(n) { mid(it) / w } + floatArrayOf(1f), Shader.TileMode.CLAMP)
        p.fresh(); p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.shader = tint; p.strokeWidth = 1f; p.alpha = 128; for (f in listOf(::top, ::bot)) c.drawPath(Path().apply { run(this, from, x1, 1f, true, f) }, p)
        p.alpha = 255; p.strokeWidth = 1.7f; p.setShadowLayer(if (night) 6f else 3f, 0f, 0f, 0xA0FFF6D8.toInt()); c.drawPath(strand(0, line.size / 2), p)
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
        /** How tall the light itself is, and how far its glow may spread beyond. */
        const val HIGH = 58f; const val PAD = 20f
        private fun tone(id: String) = when (id) { Sets.PHOTOS -> Tone(rgb(0x3E8C46), rgb(0xBEDE80)); Sets.FILMS -> Tone(rgb(0xB08024), rgb(0xF6CA68)); Sets.MUSIC -> Tone(rgb(0xA64E18), rgb(0xFFB068)); Sets.PAPERS -> Tone(rgb(0xB09262), rgb(0xF0DCB4)); Sets.INSTALLS -> Tone(rgb(0x6A4E96), rgb(0xBFA4E6)); else -> Tone(rgb(0x687070), rgb(0xCED4D2)) }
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
