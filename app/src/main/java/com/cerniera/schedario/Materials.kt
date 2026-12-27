package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import com.cerniera.kit.Kit
import java.util.Random

/**
 * The drawer fronts' finishes, A to Z as every picker shows them. The colours start from the Kit's
 * Finish.kt, so a drawer and a widget in the same finish are the same material. Only the front wears
 * it: the ground, the names in lists and the files themselves stay calm (Mechack, 27 Dec 2026).
 */
enum class Front(val word: String, val card: IntArray, val ink: Int, val glow: Int, val frame: Int, val lip: Int) {
    AVORIO("Avorio", intArrayOf(c(0xFFFFFDF6), c(0xFFFFFDF6)), c(0xFF2A211A), c(0xFF9E1B22), c(0xFFB08F55), c(0xFFFFFFFF)),
    OTTONE("Ottone", intArrayOf(c(0xFFEBD9AE), c(0xFFE2CC98)), c(0xFF241A0E), c(0xFF5E3D10), c(0xFF7A5A28), c(0xFFFFF1CC)),
    VETRO("Vetro", intArrayOf(c(0xE6F6F2EA), c(0xE6F6F2EA)), c(0xFF15191A), c(0xFF5E4319), c(0xB3FFFFFF), c(0x73FFFFFF)),
    VISCONTI("Visconti", intArrayOf(c(0xFF0B1F17), c(0xFF0B1F17)), c(0xFFEFE6D3), c(0xFFD3B27C), c(0xFFA98C5A), c(0x66D3B27C));

    /** Seen through: what is in the drawer shows behind it, frosted. */
    val glass get() = this == VETRO

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } }
}

private fun c(v: Long) = v.toInt()

object Materials {
    /** The inside of a drawer: dark at the back, lighter towards the front. */
    val HOLE get() = if (Kit.dark) c(0xFF040605) else c(0xFF8F8168)
    val HOLE_NEAR get() = if (Kit.dark) c(0xFF0D1512) else c(0xFFB9AD95)
    val RAISED_TOP get() = if (Kit.dark) c(0xFF24342D) else c(0xFFF8F4EA)
    val RAISED_LOW get() = if (Kit.dark) c(0xFF141E19) else c(0xFFDDD4C2)
    val LIT get() = if (Kit.dark) c(0xFF4C6258) else c(0xFFFFFFFF)
    val BRASS get() = if (Kit.dark) c(0xFFA98C5A) else c(0xFFB08F55)
    val WELL get() = if (Kit.dark) c(0xFF101814) else c(0xFFCFC5B1)

    private val kept = LruCache<String, Bitmap>(24)
    fun forget() = kept.evictAll()

    /** The outline of a front: gently rounded, with the finger pull cut from its top edge. */
    fun outline(w: Float, h: Float, d: Float): Path {
        val top = minOf(11f * d, h * 0.3f); val low = minOf(13f * d, h * 0.34f)
        val body = Path().apply { addRoundRect(0f, 0f, w, h, floatArrayOf(top, top, top, top, low, low, low, low), Path.Direction.CW) }
        body.op(Path().apply { addOval(pull(w, h, d), Path.Direction.CW) }, Path.Op.DIFFERENCE)
        return body
    }

    /** The finger pull: an oval let into the top edge, half of it above the front. */
    private fun pull(w: Float, h: Float, d: Float): RectF { val r = minOf(26f * d, w * 0.17f); val k = minOf(12f * d, h * 0.2f); return RectF(w / 2 - r, -k, w / 2 + r, k) }

    /**
     * One front, painted once for its size and kept. [cut] is where in the material it was cut from, so
     * no two neighbours show quite the same piece.
     */
    fun front(f: Front, w: Int, h: Int, d: Float, cut: Int): Bitmap = kept["$f $w $h $cut"] ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        paint(Canvas(b), f, w.toFloat(), h.toFloat(), d, cut); kept.put("$f $w $h $cut", b)
    }

    private fun paint(c: Canvas, f: Front, w: Float, h: Float, d: Float, cut: Int) {
        val shape = outline(w, h, d)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun fill(s: Shader) { p.shader = s; p.style = Paint.Style.FILL; c.drawRect(0f, 0f, w, h, p) }
        fun down(vararg stops: Pair<Float, Long>) = LinearGradient(0f, 0f, 0f, h, IntArray(stops.size) { c(stops[it].second) }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)
        fun across(lean: Float, vararg stops: Pair<Float, Long>) = LinearGradient(0f, 0f, w, h * lean, IntArray(stops.size) { c(stops[it].second) }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)
        val rnd = Random(0x5CED0L + f.ordinal * 97L + cut * 31L)
        val line = Paint().apply { strokeWidth = 1f }
        when (f) {
            Front.AVORIO -> {
                fill(down(0f to 0xFFF9F4E8, .4f to 0xFFF3ECDD, 1f to 0xFFDED4BF))
                // A matte face: grain too fine to see as marks, there to stop it reading as plastic
                for (i in 0 until (w * h / 9f / d).toInt()) { line.color = if (rnd.nextBoolean()) 0x0E6B5533 else 0x24FFFFFF; c.drawPoint(rnd.nextFloat() * w, rnd.nextFloat() * h, line) }
            }
            Front.OTTONE -> {
                c.drawColor(c(0xFFC9A566))
                // Brushed straight across, one pixel at a time
                var y = 0.5f
                while (y < h) {
                    for (k in 0..rnd.nextInt(2)) {
                        line.color = if (rnd.nextBoolean()) ((rnd.nextFloat() * 23).toInt() shl 24) or 0xFFF6E0 else ((rnd.nextFloat() * 18).toInt() shl 24) or 0x422C0E
                        val x = (rnd.nextFloat() - 0.3f) * w; c.drawLine(x, y, x + w * (0.6f + rnd.nextFloat() * 0.7f), y, line)
                    }
                    y += 1f
                }
                // Light thrown at right angles to the grain, in soft upright bands
                fill(across(0.1f, 0f to 0x4D7A5620, .13f to 0x99FFFBE8, .24f to 0x33FFF6DC, .38f to 0x4D6E4C1A, .55f to 0x7AFFFBE8, .66f to 0x14FFF6DC, .84f to 0x595E3F14, 1f to 0x4DFFF6DC))
                fill(down(0f to 0x8CFFFAEA, .07f to 0x1FFFF6DC, .22f to 0x00FFF6DC, .62f to 0x005A3C12, 1f to 0x385A3C12))
            }
            Front.VETRO -> {
                fill(down(0f to 0x59DFE8E1, 1f to 0x73B9C9BF))
                fill(across(0.25f, .34f to 0x00FFFFFF, .46f to 0x2EFFFFFF, .58f to 0x00FFFFFF))
                fill(down(0f to 0x66FFFFFF, .46f to 0x0AFFFFFF, 1f to 0x00FFFFFF))
            }
            Front.VISCONTI -> {
                fill(down(0f to 0xFF24523F, .45f to 0xFF1A3F31, 1f to 0xFF0E261D))
                // One sharp reflection high on the clear coat
                fill(down(0f to 0x33EFE6D3, .15f to 0x0FEFE6D3, .16f to 0x00EFE6D3, 1f to 0x00EFE6D3))
            }
        }
        // Cut to shape, softly
        val hold = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        val mask = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ALPHA_8).also { Canvas(it).drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG)) }
        c.drawBitmap(mask, 0f, 0f, hold)
        // Its edges, lit from the upper left as everything in the family is, and shaded along the foot
        c.save(); c.clipPath(shape)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f * maxOf(1f, d * 0.9f)
        p.shader = when (f) {
            Front.AVORIO -> down(0f to 0xFFFFFFFF, .4f to 0x40FFFFFF, .8f to 0x40B8AB92, 1f to 0xD9B8AB92)
            Front.OTTONE -> across(1f, 0f to 0xF2FFF6DC, .34f to 0x66FFF1CC, .7f to 0x336A4512, 1f to 0xA66A4512)
            Front.VETRO -> across(1f, 0f to 0xE6FFFFFF, .34f to 0x73FFFFFF, .7f to 0x33FFFFFF, 1f to 0x59FFFFFF)
            Front.VISCONTI -> down(0f to 0xB3D3B27C, .5f to 0x40D3B27C, 1f to 0x8C050E0A)
        }
        c.drawPath(shape, p); c.restore()
    }

    /** A raised control: buttons, the pair's thumb, the sheet of the dock. */
    fun raised(c: Canvas, r: RectF, radius: Float, d: Float, p: Paint, brass: Boolean = false) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL
        p.setShadowLayer(5f * d, 0f, 2f * d, if (Kit.dark) 0x90000000.toInt() else 0x384A3D24)
        p.color = RAISED_LOW; c.drawRoundRect(r, radius, radius, p); p.clearShadowLayer()
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, RAISED_TOP, RAISED_LOW, Shader.TileMode.CLAMP); c.drawRoundRect(r, radius, radius, p)
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(LIT, LIT and 0xFFFFFF, 0, 0x40000000), floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; val i = d / 2
        c.drawRoundRect(r.left + i, r.top + i, r.right - i, r.bottom - i, radius - i, radius - i, p); p.shader = null
        if (brass) { p.color = BRASS; c.drawRoundRect(r, radius, radius, p) }
    }

    /** A channel let into the ground, for a thumb to slide in. */
    fun well(c: Canvas, r: RectF, radius: Float, d: Float, p: Paint) {
        p.reset(); p.isAntiAlias = true; p.color = WELL; c.drawRoundRect(r, radius, radius, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0x4D000000, 0x0D000000, LIT and 0x60FFFFFF), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r.left + d, r.top + d, r.right - d, r.bottom - d, radius, radius, p); p.shader = null
    }
}

fun Context.sp(v: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

/** What a file looks like when it has no picture of its own: paper, ledger, sleeve, film, drawn as themselves. */
object Art {
    private val sleeves = longArrayOf(0xFF7E2A2A, 0xFF2F4A44, 0xFFB07A34, 0xFF3A3F57, 0xFF8C6A6A)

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
                p.color = sleeves[s % sleeves.size].toInt(); c.drawRect(r, p)
                val m = minOf(w, h); p.color = 0xFF14110F.toInt(); c.drawCircle(r.centerX(), r.top + m / 2, m * .36f, p)
                p.color = 0xFFD9BB86.toInt(); c.drawCircle(r.centerX(), r.top + m / 2, m * .12f, p); p.color = 0xFF14110F.toInt(); c.drawCircle(r.centerX(), r.top + m / 2, m * .025f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(1f, u * .5f); p.color = 0x24FFFFFF; for (k in 0..3) c.drawCircle(r.centerX(), r.top + m / 2, m * (.18f + .045f * k), p); p.style = Paint.Style.FILL
            }
            Kind.VIDEO -> { face(0xFF2E2822, 0xFF151210); film(c, r, p) }
            Kind.IMAGE -> { face(0xFFD9CDB6, 0xFFB8AA90); p.color = 0x40FFFFFF; c.drawRect(r.left + 4 * u, r.top + 4 * u, r.right - 4 * u, r.bottom - 4 * u, p) }
            Kind.APP -> { face(0xFF24523F, 0xFF12291F); p.color = 0xFFD9BB86.toInt(); c.drawRoundRect(r.centerX() - 9 * u, r.top + h / 2 - 9 * u, r.centerX() + 9 * u, r.top + h / 2 + 9 * u, 4 * u, 4 * u, p) }
            else -> { face(0xFFFBF4E2, 0xFFE6DBC2); p.color = 0x55B8141E; p.strokeWidth = maxOf(1f, u); c.drawLine(r.left, r.top + 9 * u, r.right, r.top + 9 * u, p) }
        }
    }

    /** Film's sprocket holes along the top and bottom of a video. */
    fun film(c: Canvas, r: RectF, p: Paint) {
        val b = r.width() * .16f; p.shader = null; p.style = Paint.Style.FILL
        p.color = 0xFF1B1713.toInt(); c.drawRect(r.left, r.top, r.right, r.top + b, p); c.drawRect(r.left, r.bottom - b, r.right, r.bottom, p)
        p.color = 0xFFD9D2C0.toInt(); val k = b * .42f; var x = r.left + k
        while (x < r.right) { c.drawRect(x, r.top + b * .29f, x + k, r.top + b * .71f, p); c.drawRect(x, r.bottom - b * .71f, x + k, r.bottom - b * .29f, p); x += k * 2.2f }
    }
}

/** The app's few marks, drawn on a 24 grid in one line weight. */
enum class Mark { BACK, VIEW, CLOSE, MOVE, COPY, BIN, SHARE, RENAME, PLAY, PAUSE, TICK }

class MarkView(ctx: Context, var mark: Mark, says: String, private val raised: Boolean = true, private val tint: Int? = null, tap: () -> Unit) : android.view.View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val d = resources.displayMetrics.density
    init { contentDescription = says; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); tap() } }
    fun show(m: Mark, says: String) { if (m != mark) { mark = m; contentDescription = says; invalidate() } }
    override fun drawableStateChanged() { super.drawableStateChanged(); alpha = if (isEnabled) 1f else .36f; val s = if (isPressed) .95f else 1f; animate().scaleX(s).scaleY(s).setDuration(90).start(); invalidate() }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    override fun onDraw(c: Canvas) {
        val m = minOf(width, height).toFloat(); val x = width / 2f; val y = height / 2f
        if (raised) { val r = m / 2 - 3 * d; Materials.raised(c, RectF(x - r, y - r, x + r, y + r), r, d, p) }
        if (isFocused) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawCircle(x, y, m / 2 - d, p) }
        draw(c, mark, x, y, 23f * d, tint ?: Kit.INK, p, path)
    }

    companion object {
        fun draw(c: Canvas, mark: Mark, x: Float, y: Float, size: Float, colour: Int, p: Paint, path: Path) {
            c.save(); c.translate(x - size / 2, y - size / 2); c.scale(size / 24, size / 24)
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = colour; path.rewind()
            fun l(vararg v: Float) { path.moveTo(v[0], v[1]); for (i in 2 until v.size step 2) path.lineTo(v[i], v[i + 1]) }
            when (mark) {
                Mark.BACK -> l(14.5f, 5.5f, 8f, 12f, 14.5f, 18.5f)
                Mark.VIEW -> { l(4f, 7f, 12.6f, 7f); l(17.4f, 7f, 20f, 7f); l(4f, 17f, 6.6f, 17f); l(11.4f, 17f, 20f, 17f); path.addCircle(15f, 7f, 2.3f, Path.Direction.CW); path.addCircle(9f, 17f, 2.3f, Path.Direction.CW) }
                Mark.CLOSE -> { l(6f, 6f, 18f, 18f); l(18f, 6f, 6f, 18f) }
                Mark.MOVE -> { l(3.5f, 8f, 3.5f, 19f, 20.5f, 19f, 20.5f, 8f); l(12f, 3f, 12f, 14f); l(7.8f, 10f, 12f, 14.2f, 16.2f, 10f) }
                Mark.COPY -> { path.addRoundRect(8f, 8f, 20f, 20f, 2f, 2f, Path.Direction.CW); l(16f, 4.5f, 6f, 4.5f); l(4.5f, 6f, 4.5f, 16f); path.moveTo(4.5f, 6f); path.quadTo(4.5f, 4.5f, 6f, 4.5f) }
                Mark.BIN -> { l(4.5f, 7f, 19.5f, 7f); l(9.5f, 7f, 9.5f, 4f, 14.5f, 4f, 14.5f, 7f); l(6.3f, 7f, 7.3f, 20f, 16.7f, 20f, 17.7f, 7f); l(10.3f, 11f, 10.6f, 16.3f); l(13.7f, 11f, 13.4f, 16.3f) }
                Mark.SHARE -> { l(12f, 14.5f, 12f, 3.5f); l(8f, 7.3f, 12f, 3.3f, 16f, 7.3f); l(8f, 11f, 5.5f, 11f, 5.5f, 20.3f, 18.5f, 20.3f, 18.5f, 11f, 16f, 11f) }
                Mark.RENAME -> { l(4f, 20f, 5f, 15.7f, 16f, 4.7f, 19.3f, 8f, 8.3f, 19f, 4f, 20f); l(13.7f, 7f, 17f, 10.3f) }
                Mark.PLAY -> { l(8.5f, 5.5f, 18.5f, 12f, 8.5f, 18.5f); path.close() }
                Mark.PAUSE -> { p.strokeWidth = 2.4f; l(9f, 6f, 9f, 18f); l(15f, 6f, 15f, 18f) }
                Mark.TICK -> l(6f, 12.5f, 10.3f, 16.8f, 18.3f, 7.8f)
            }
            c.drawPath(path, p); c.restore()
        }
    }
}
