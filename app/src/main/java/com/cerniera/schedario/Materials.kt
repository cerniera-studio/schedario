package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.cerniera.kit.Kit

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
enum class Mark { BACK, FIND, PLUS, ALL, HIDE, SHOW, INFO, HOME, DOWN, CLOSE, MOVE, COPY, BIN, SHARE, PLAY, PAUSE, TICK, PICTURE, FILM, MUSIC, PAPER, LOAD, APP, MORE, PEN, WALL, PRINT, OPEN }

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
                Mark.PICTURE -> { path.addRect(4f, 5f, 20f, 19f, Path.Direction.CW); l(4f, 16f, 9f, 11f, 13f, 15f, 15f, 13f, 20f, 17f); l(15.5f, 9f, 15.6f, 9f) }
                Mark.FILM -> { path.addRect(4f, 5f, 20f, 19f, Path.Direction.CW); l(10f, 9f, 15f, 12f, 10f, 15f); path.close() }
                Mark.MUSIC -> { l(9f, 17f, 9f, 6f, 19f, 4f, 19f, 15f); path.addCircle(6.5f, 17f, 2.5f, Path.Direction.CW); path.addCircle(16.5f, 15f, 2.5f, Path.Direction.CW) }
                Mark.PAPER -> { l(6f, 3f, 14f, 3f, 18f, 7f, 18f, 21f, 6f, 21f); path.close(); l(9f, 11f, 15f, 11f); l(9f, 15f, 15f, 15f) }
                Mark.LOAD -> { l(12f, 4f, 12f, 15f); l(7.5f, 10.5f, 12f, 15f, 16.5f, 10.5f); l(5f, 20f, 19f, 20f) }
                Mark.APP -> { path.addRect(5f, 5f, 19f, 19f, Path.Direction.CW); l(12f, 8.5f, 12f, 14.5f); l(9.5f, 12f, 12f, 14.5f, 14.5f, 12f) }
                Mark.MORE -> { p.strokeWidth = 2.4f; l(5f, 12f, 5.1f, 12f); l(12f, 12f, 12.1f, 12f); l(19f, 12f, 19.1f, 12f) }
                Mark.PEN -> { l(5f, 19f, 6f, 15f, 16f, 5f, 19f, 8f, 9f, 18f); path.close() }
                Mark.WALL -> { path.addRect(6f, 3f, 18f, 21f, Path.Direction.CW); l(6f, 16f, 10f, 12f, 13f, 15f, 15f, 13f, 18f, 16f); l(10.5f, 6f, 13.5f, 6f) }
                Mark.PRINT -> { l(7f, 9f, 7f, 4f, 17f, 4f, 17f, 9f); l(7f, 17f, 4f, 17f, 4f, 9f, 20f, 9f, 20f, 17f, 17f, 17f); path.addRect(7f, 14f, 17f, 20f, Path.Direction.CW) }
                Mark.OPEN -> { l(11f, 6f, 5f, 6f, 5f, 19f, 18f, 19f, 18f, 13f); l(14f, 4f, 20f, 4f, 20f, 10f); l(20f, 4f, 12f, 12f) }
                Mark.TICK -> l(6f, 12.5f, 10.3f, 16.8f, 18.3f, 7.8f)
            }
            c.drawPath(path, p); c.restore()
        }
    }
}
