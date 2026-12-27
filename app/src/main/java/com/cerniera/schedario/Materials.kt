package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.cerniera.kit.Kit
import com.cerniera.kit.withAlpha

/**
 * What the slings under the lines are made of, A to Z as every picker shows them (Mechack, 27 Dec 2026:
 * Smoked in Ottone's place). [top] and [low] are the material in the light and at its foot; [body] is what
 * it looks like with nothing behind it; [ink] and [mark] are written on it.
 */
enum class Front(val word: String, val top: Int, val low: Int, val lip: Int, val body: IntArray, val ink: Int, val mark: Int) {
    AVORIO("Avorio", c(0xFFFBF6EC), c(0xFFD8CBB2), c(0xFFFFFFFF), intArrayOf(c(0xFFFBF6EC), c(0xFFE0D5BF)), c(0xFF1D1B19), c(0xFF745829)),
    SMOKED("Smoked", c(0xB01D2320), c(0xEE090C0B), c(0x66FFFFFF), intArrayOf(c(0xFF1C2320), c(0xFF0B0F0D)), c(0xFFF1EEE7), c(0xFFD9BB86)),
    VETRO("Vetro", c(0x66FFFFFF), c(0xA8E6ECE8), c(0xE6FFFFFF), intArrayOf(c(0xFFE4E9E4), c(0xFFCBD5CE)), c(0xFF1D1B19), c(0xFF654C22)),
    VISCONTI("Visconti", c(0xFF2B5A46), c(0xFF0F271D), c(0x99D9BB86), intArrayOf(c(0xFF2B5A46), c(0xFF10291F)), c(0xFFF6F1E6), c(0xFFD9BB86));

    companion object { fun of(name: String?) = if (name == "OTTONE") SMOKED else entries.firstOrNull { it.name == name } }
}

private fun c(v: Long) = v.toInt()

/** One hung line: its two ends, how far it sags, and how far a finger has it drawn aside, and where. */
class Strand {
    var x0 = 0f; var y0 = 0f; var x1 = 0f; var y1 = 0f; var sag = 0f; var aside = 0f; var at = .5f
    fun x(u: Float) = x0 + (x1 - x0) * u
    fun y(u: Float) = y0 + (y1 - y0) * u + CAT[(u * N).toInt().coerceIn(0, N)].let { if (u * N % 1f < .001f) it else Hang.at(u) } * sag + if (aside == 0f) 0f else aside * Hang.pluck(u, at.coerceIn(.04f, .96f))
    /** Along the line; [k] of its sag only, for the lip of the sling; [back] runs right to left, to close a shape. */
    fun trace(p: Path, k: Float = 1f, off: Float = 0f, back: Boolean = false, start: Boolean = !back) {
        for (j in 0..N) { val i = if (back) N - j else j; val u = i / N.toFloat(); val yy = y(u) - CAT[i] * sag * (1 - k) + off; if (j == 0 && start) p.moveTo(x(u), yy) else p.lineTo(x(u), yy) }
    }
    fun set(o: Strand) { x0 = o.x0; y0 = o.y0; x1 = o.x1; y1 = o.y1; sag = o.sag; aside = o.aside; at = o.at }

    companion object { const val N = 36; val CAT = FloatArray(N + 1) { Hang.at(it / N.toFloat()) } }
}

/** Thread, light and sling. The light means something: how recently a folder changed, or that something is on its way. */
object Skin {
    private val shape = Path(); private val lip = Path(); private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow get() = if (Kit.dark) c(0xFFFFCE80) else c(0xFFD6841E)
    val lit get() = if (Kit.dark) c(0xFFFFECC4) else c(0xFFE88C18)

    /** The files, and the material they lie in: over the lower third of them, thickest at the lowest point. */
    fun sling(c: Canvas, s: Strand, f: Front, d: Float, haze: Bitmap?, files: ((Canvas, RectF) -> Unit)?) {
        val deep = s.sag + maxOf(0f, s.aside) * .6f; if (deep < 2.5f * d) return
        val top = minOf(s.y0, s.y1); val box = RectF(s.x0, top, s.x1, top + deep + Math.abs(s.y1 - s.y0) + 6 * d)
        c.save(); shape.rewind(); shape.moveTo(s.x0, s.y0); shape.lineTo(s.x1, s.y1); s.trace(shape, back = true, start = false); shape.close(); c.clipPath(shape)
        files?.invoke(c, box)
        p.reset(); p.shader = LinearGradient(0f, top, 0f, top + deep * .32f, 0x59000000, 0, Shader.TileMode.CLAMP); c.drawRect(box, p); p.shader = null
        shape.rewind(); s.trace(shape, .68f); s.trace(shape, back = true, start = false); shape.close()
        if (f == Front.VETRO && haze != null) { c.save(); c.clipPath(shape); p.reset(); p.isFilterBitmap = true; c.drawBitmap(haze, null, box, p); c.restore() }
        p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(0f, top + deep * .4f, 0f, top + deep + 4 * d, f.top, f.low, Shader.TileMode.CLAMP); c.drawPath(shape, p); p.shader = null
        lip.rewind(); s.trace(lip, .68f, .6f * d); p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = f.lip; c.drawPath(lip, p); c.restore()
    }

    fun thread(c: Canvas, s: Strand, d: Float, colour: Int, wide: Float = 1.5f, dashed: Boolean = false) {
        shape.rewind(); s.trace(shape); p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = wide * d; p.strokeCap = Paint.Cap.ROUND; p.color = colour
        if (dashed) p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(2 * d, 5 * d), 0f); c.drawPath(shape, p); p.pathEffect = null
    }

    /** The thread itself alight, from its middle out: the longer, the more recently something in it changed. 0 to 1. */
    fun lamp(c: Canvas, s: Strand, d: Float, much: Float, alpha: Float = 1f) {
        if (much < .04f || alpha < .02f) return
        val half = .08f + .42f * much; val w = s.x1 - s.x0; val a = s.x0 + w * (.5f - half); val b = s.x0 + w * (.5f + half)
        shape.rewind(); s.trace(shape); p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE
        fun pass(wide: Float, colour: Int, k: Float) { p.strokeWidth = wide * d; p.shader = LinearGradient(a, 0f, b, 0f, intArrayOf(withAlpha(colour, 0f), withAlpha(colour, k * .55f * alpha), withAlpha(colour, k * alpha), withAlpha(colour, k * .55f * alpha), withAlpha(colour, 0f)), floatArrayOf(0f, .25f, .5f, .75f, 1f), Shader.TileMode.CLAMP); c.drawPath(shape, p) }
        val k = .45f + .55f * much; for (i in 0..5) pass(17f - i * 2.7f, glow, (if (Kit.dark) .075f else .06f) * k); pass(2.4f, lit, k); p.shader = null
    }

    private var round: Bitmap? = null; private var roundOf = 0
    /** A point of light on its way along a line, or down the crease. */
    fun spark(c: Canvas, x: Float, y: Float, r: Float, alpha: Float) {
        if (alpha <= .01f) return; val g = glow
        val b = round?.takeIf { roundOf == g } ?: Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { b -> val q = Paint(); q.shader = RadialGradient(64f, 64f, 64f, intArrayOf(g, withAlpha(g, .55f), withAlpha(g, .14f), withAlpha(g, 0f)), floatArrayOf(0f, .18f, .5f, 1f), Shader.TileMode.CLAMP); Canvas(b).drawRect(0f, 0f, 128f, 128f, q); round = b; roundOf = g }
        p.reset(); p.isFilterBitmap = true; p.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt(); c.drawBitmap(b, null, RectF(x - r, y - r, x + r, y + r), p)
    }

    /** The sling's skin when it has come right out: the foot of the panel, with the line along its edge. */
    fun foot(c: Canvas, s: Strand, f: Front, d: Float, to: Float, alpha: Float) {
        shape.rewind(); s.trace(shape); shape.lineTo(s.x1, to); shape.lineTo(s.x0, to); shape.close()
        p.reset(); p.isAntiAlias = true; p.shader = LinearGradient(0f, s.y0, 0f, maxOf(to, s.y0 + 40 * d), f.body[0], f.body[1], Shader.TileMode.CLAMP); p.alpha = (alpha * 255).toInt(); c.drawPath(shape, p); p.shader = null
        c.save(); c.clipPath(shape); lip.rewind(); s.trace(lip, 1f, 1.8f * d); p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.color = f.lip; p.alpha = (p.alpha * alpha).toInt(); c.drawPath(lip, p); c.restore()
    }

    private val tones = intArrayOf(c(0xFF6FA0BE), c(0xFF6B3C50), c(0xFFF0BE84), c(0xFFA9C4B6), c(0xFF33507A))
    /** A small sling in a material, for the pickers and the first page. */
    fun sample(c: Canvas, r: RectF, f: Front, d: Float) {
        val s = Strand().apply { x0 = r.left; x1 = r.right; y0 = r.top; y1 = r.top; sag = r.height() }
        val haze = if (f == Front.VETRO) Bitmap.createBitmap(tones, tones.size, 1, Bitmap.Config.ARGB_8888) else null
        sling(c, s, f, d, haze) { k, b -> val q = Paint(); val w = b.width() / tones.size; tones.forEachIndexed { i, t -> q.shader = LinearGradient(0f, b.top, 0f, b.bottom, t, com.cerniera.kit.blend(t, 0xFFF4E3C4.toInt(), .45f), Shader.TileMode.CLAMP); k.drawRect(b.left + i * w, b.top, b.left + (i + 1) * w - d, b.bottom, q) } }
        thread(c, s, d, Kit.CHAMPAGNE, 1.4f)
    }
}

fun Context.sp(v: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

/** What a file looks like when it has no picture of its own: paper, ledger, sleeve, film, drawn as themselves. */
object Art {
    private val sleeves = longArrayOf(0xFF5E2C30, 0xFF2C5046, 0xFF6B5230, 0xFF34395A, 0xFF5B3F55)
    private fun shade(t: Long): Long { fun q(s: Int) = ((t shr s) and 255) * 6 / 10
        return 0xFF000000L or (q(16) shl 16) or (q(8) shl 8) or q(0) }

    fun draw(c: Canvas, r: RectF, kind: Kind, seed: Int, p: Paint) {
        p.reset(); p.isAntiAlias = true
        val w = r.width(); val h = r.height(); val u = w / 46f
        fun face(a: Long, b: Long) { p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, r.top, 0f, r.bottom, a.toInt(), b.toInt(), Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null }
        fun rules(from: Float, gap: Float, colour: Long) { p.color = colour.toInt(); p.strokeWidth = maxOf(1f, u); var y = r.top + from; while (y < r.bottom - 2 * u) { c.drawLine(r.left + 5 * u, y, r.right - 5 * u, y, p); y += gap } }
        val s = Math.floorMod(seed, 997)
        when (kind) {
            Kind.PDF -> { face(0xFFFFFDF6, 0xFFEDE6D6); rules(13 * u, 6 * u, 0x2E5A5345); p.color = 0xFFB8141E.toInt(); c.drawRect(r.left, r.top, r.left + w * .36f, r.top + 5 * u, p) }
            Kind.TEXT -> { face(0xFFFFFDF6, 0xFFEDE6D6); rules(9 * u, 6 * u, 0x3A5A5345) }
            Kind.SHEET -> { face(0xFFF7F6EC, 0xFFEFEDDF); p.color = 0x553B6B4D; p.strokeWidth = maxOf(1f, u); var y = r.top + 8 * u; while (y < r.bottom) { c.drawLine(r.left, y, r.right, y, p); y += 8 * u }; var x = r.left + 12 * u; while (x < r.right) { c.drawLine(x, r.top, x, r.bottom, p); x += 11 * u } }
            Kind.ZIP -> { face(0xFFD8B879, 0xFFB38F4C); p.color = 0xFF6D5122.toInt(); var y = r.top + 2 * u; while (y < r.bottom) { c.drawRect(r.centerX() - 3.5f * u, y, r.centerX() + 3.5f * u, y + 2 * u, p); y += 5 * u } }
            Kind.AUDIO -> {
                val t = sleeves[s % sleeves.size]; face(t, shade(t)); p.color = 0xFFD9BB86.toInt(); p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 1.3f * u
                val m = minOf(w, h); val y = r.top + h / 2; var x = r.left + 5 * u; var k = s; while (x < r.right - 4 * u) { k = (k * 73 + 41) % 997; val a = m * (.03f + .26f * (k % 100) / 100f * (k % 37) / 37f + .04f * kotlin.math.abs(kotlin.math.sin(x / (6 * u)))); c.drawLine(x, y - a, x, y + a, p); x += 2.7f * u }; p.strokeCap = Paint.Cap.BUTT
            }
            Kind.VIDEO -> face(0xFF2E2822, 0xFF151210)
            Kind.IMAGE -> { face(0xFFD9CDB6, 0xFFB8AA90); p.color = 0x40FFFFFF; c.drawRect(r.left + 4 * u, r.top + 4 * u, r.right - 4 * u, r.bottom - 4 * u, p) }
            Kind.APP -> { face(0xFF24523F, 0xFF12291F); p.color = 0xFFD9BB86.toInt(); c.drawRoundRect(r.centerX() - 9 * u, r.top + h / 2 - 9 * u, r.centerX() + 9 * u, r.top + h / 2 + 9 * u, 4 * u, 4 * u, p) }
            else -> { face(0xFFFBF4E2, 0xFFE6DBC2); p.color = 0x55B8141E; p.strokeWidth = maxOf(1f, u); c.drawLine(r.left, r.top + 9 * u, r.right, r.top + 9 * u, p) }
        }
    }
}

/** The app's few marks, drawn on a 24 grid in one line weight. */
enum class Mark { BACK, FIND, PLUS, ALL, HIDE, SHOW, INFO, HOME, DOWN, CLOSE, MOVE, COPY, BIN, SHARE, PLAY, PAUSE, TICK }

class MarkView(ctx: Context, var mark: Mark, says: String, private val ring: Boolean = false, tint: Int? = null, tap: () -> Unit) : android.view.View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val d = resources.displayMetrics.density
    var tint: Int? = tint; set(v) { if (field != v) { field = v; invalidate() } }
    init { contentDescription = says; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); tap() } }
    fun show(m: Mark, says: String) { if (m != mark) { mark = m; contentDescription = says; invalidate() } }
    override fun drawableStateChanged() { super.drawableStateChanged(); alpha = if (isEnabled) 1f else .36f; val s = if (isPressed) .95f else 1f; animate().scaleX(s).scaleY(s).setDuration(90).start(); invalidate() }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    override fun onDraw(c: Canvas) {
        val m = minOf(width, height).toFloat(); val x = width / 2f; val y = height / 2f
        if (ring) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.color = tint ?: Kit.CHAMPAGNE; c.drawCircle(x, y, m / 2 - 1.5f * d, p) }
        if (isPressed) { p.reset(); p.isAntiAlias = true; p.color = (tint ?: Kit.INK) and 0xFFFFFF or 0x1F000000; c.drawCircle(x, y, m / 2 - 2 * d, p) }
        if (isFocused) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawCircle(x, y, m / 2 - d, p) }
        draw(c, mark, x, y, 25f * d, tint ?: if (ring) Kit.CHAMPAGNE else Kit.INK, p, path)
    }

    companion object {
        fun draw(c: Canvas, mark: Mark, x: Float, y: Float, size: Float, colour: Int, p: Paint, path: Path) {
            c.save(); c.translate(x - size / 2, y - size / 2); c.scale(size / 24, size / 24)
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = colour; path.rewind()
            fun l(vararg v: Float) { path.moveTo(v[0], v[1]); for (i in 2 until v.size step 2) path.lineTo(v[i], v[i + 1]) }
            when (mark) {
                Mark.BACK -> l(14.5f, 5.5f, 8f, 12f, 14.5f, 18.5f)
                Mark.FIND -> { path.addCircle(10.6f, 10.6f, 6.4f, Path.Direction.CW); l(15.3f, 15.3f, 20f, 20f) }
                Mark.PLUS -> { l(12f, 5f, 12f, 19f); l(5f, 12f, 19f, 12f) }
                Mark.ALL -> { l(3.5f, 7f, 5.5f, 9f, 8.8f, 4.8f); l(12f, 7f, 20.5f, 7f); l(3.5f, 16f, 5.5f, 18f, 8.8f, 13.8f); l(12f, 16f, 20.5f, 16f) }
                Mark.HIDE, Mark.SHOW -> { path.moveTo(2.8f, 12f); path.quadTo(12f, .4f, 21.2f, 12f); path.quadTo(12f, 23.6f, 2.8f, 12f); path.addCircle(12f, 12f, 2.6f, Path.Direction.CW); if (mark == Mark.HIDE) l(5f, 20f, 19f, 4f) }
                Mark.INFO -> { path.addCircle(12f, 12f, 8.6f, Path.Direction.CW); l(12f, 11f, 12f, 16.4f); l(12f, 7.6f, 12f, 7.8f) }
                Mark.HOME -> { l(12f, 20f, 12f, 9f); l(7.5f, 13.3f, 12f, 8.8f, 16.5f, 13.3f); l(5f, 4.2f, 19f, 4.2f) }
                Mark.DOWN -> l(6f, 9.5f, 12f, 15.5f, 18f, 9.5f)
                Mark.CLOSE -> { l(6f, 6f, 18f, 18f); l(18f, 6f, 6f, 18f) }
                Mark.MOVE -> { l(3.5f, 8f, 3.5f, 19f, 20.5f, 19f, 20.5f, 8f); l(12f, 3f, 12f, 14f); l(7.8f, 10f, 12f, 14.2f, 16.2f, 10f) }
                Mark.COPY -> { path.addRoundRect(8f, 8f, 20f, 20f, 2f, 2f, Path.Direction.CW); l(16f, 4.5f, 6f, 4.5f); l(4.5f, 6f, 4.5f, 16f); path.moveTo(4.5f, 6f); path.quadTo(4.5f, 4.5f, 6f, 4.5f) }
                Mark.BIN -> { l(4.5f, 7f, 19.5f, 7f); l(9.5f, 7f, 9.5f, 4f, 14.5f, 4f, 14.5f, 7f); l(6.3f, 7f, 7.3f, 20f, 16.7f, 20f, 17.7f, 7f); l(10.3f, 11f, 10.6f, 16.3f); l(13.7f, 11f, 13.4f, 16.3f) }
                Mark.SHARE -> { l(12f, 14.5f, 12f, 3.5f); l(8f, 7.3f, 12f, 3.3f, 16f, 7.3f); l(8f, 11f, 5.5f, 11f, 5.5f, 20.3f, 18.5f, 20.3f, 18.5f, 11f, 16f, 11f) }
                Mark.PLAY -> { l(8.5f, 5.5f, 18.5f, 12f, 8.5f, 18.5f); path.close() }
                Mark.PAUSE -> { p.strokeWidth = 2.4f; l(9f, 6f, 9f, 18f); l(15f, 6f, 15f, 18f) }
                Mark.TICK -> l(6f, 12.5f, 10.3f, 16.8f, 18.3f, 7.8f)
            }
            c.drawPath(path, p); c.restore()
        }
    }
}
