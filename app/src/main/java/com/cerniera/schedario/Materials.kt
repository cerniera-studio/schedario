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
 * What the cards are made of, A to Z as every picker shows them. A pack of cards is seen from its edge: [top] to
 * [low] is that edge in the light and in the shade, [line] the seam between two cards. [ink] and [mark] are
 * written on it; [tint] is how much of the files' own colours shows through.
 */
enum class Front(val word: String, val top: Int, val low: Int, val line: Int, val ink: Int, val mark: Int, val tint: Float) {
    AVORIO("Avorio", c(0xFFFAF5EA), c(0xFFD6C9B0), c(0xA86F5C38), c(0xFF1D1B19), c(0xFF6E4F20), .2f),
    SMOKED("Smoked", c(0xFF3E4441), c(0xFF121614), c(0x42FFFFFF), c(0xFFF1EEE7), c(0xFFD9BB86), .17f),
    VETRO("Vetro", c(0xFFEEF4F0), c(0xFFB0C1B8), c(0x803F5A4C), c(0xFF16201B), c(0xFF5A441E), .24f),
    VISCONTI("Visconti", c(0xFF346C54), c(0xFF0F281E), c(0x68D9BB86), c(0xFFF6F1E6), c(0xFFE0C48F), .17f);

    companion object { fun of(name: String?) = if (name == "OTTONE") SMOKED else entries.firstOrNull { it.name == name } }
}

private fun c(v: Long) = v.toInt()

/** One card in a pack: how much of it this file is, and its colour. */
class Layer(val share: Float, val tone: Int)

/**
 * The card index (Mechack, 28 Dec 2026: Bauhaus first, "with elements of Gaudí, with elements of Alfa Romeo").
 * A folder is a pack of cards seen from its edge: level, square, and as thick as what it holds. A line bends only
 * under a finger or something carried; light means something changed.
 */
object Pack {
    private val p = Paint(); private val path = Path(); private val at = RectF()
    private val slabs = android.util.LruCache<String, Bitmap>(90)
    val lit get() = if (Kit.dark) c(0xFFFFE3AE) else c(0xFFD8720F)
    val glow get() = if (Kit.dark) c(0xFFFFC46A) else c(0xFFE88A1E)
    /** The bin's red, light enough to read by night. */
    val red get() = if (Kit.dark) c(0xFFF0656A) else c(0xFFA5161E)

    /** A pack's edge, one pixel wide and drawn once: each file a layer, tinted by its own colour, then the cards' edges. */
    private fun slab(id: String, f: Front, t: Float, l: List<Layer>): Bitmap {
        val h = if (t > 90) 240 else if (t > 50) 140 else if (t > 24) 76 else if (t > 9) 32 else 8
        val key = "$id|${f.name}|$h|${l.size}|${l.fold(7) { a, x -> a * 31 + x.tone }}"; slabs[key]?.let { return it }
        val b = Bitmap.createBitmap(1, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val q = Paint()
        q.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), f.top, f.low, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, 1f, h.toFloat(), q); q.shader = null
        val m = l.take(maxOf(1, h / 11)); val sum = m.sumOf { Math.sqrt(it.share + .002) }.toFloat(); var y = 0f
        m.forEachIndexed { i, x ->
            val th = maxOf(2f, Math.sqrt(x.share + .002).toFloat() / sum * h); q.color = withAlpha(x.tone, f.tint * (.6f + (i * 5 % 7) / 9f)); c.drawRect(0f, y, 1f, y + th, q)
            if (i < m.size - 1) { q.color = f.line; val e = Math.round(y + th) - 1f; c.drawRect(0f, e, 1f, e + 1, q) }; y += th
        }
        if (h > 12) for (k in 0 until h step 4) { q.color = if (k % 8 != 0) 0x24000000 else 0x10FFFFFF; c.drawRect(0f, k.toFloat(), 1f, k + 1f, q) }
        slabs.put(key, b); return b
    }

    private val along = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(0x33000000, 0x2BFFFFFF, 0x08FFFFFF, 0x3D000000), floatArrayOf(0f, .2f, .34f, 1f), Shader.TileMode.CLAMP)
    private val under = LinearGradient(0f, 0f, 0f, 1f, 0, 0x47000000, Shader.TileMode.CLAMP); private val m = android.graphics.Matrix()

    /** Where a finger or a file bends a line: level everywhere else. */
    private fun bend(x0: Float, x1: Float, y: Float, dip: Float, u: Float, d: Float) { val x = x0 + (x1 - x0) * u; val r = 90 * d; path.lineTo(maxOf(x0, x - r), y); path.cubicTo(x - r * .45f, y, x - r * .4f, y + dip, x, y + dip); path.cubicTo(x + r * .4f, y + dip, x + r * .45f, y, minOf(x1, x + r), y); path.lineTo(x1, y) }

    fun body(c: Canvas, x0: Float, x1: Float, y: Float, t: Float, id: String, f: Front, l: List<Layer>, d: Float, alpha: Float = 1f, dip: Float = 0f, u: Float = .5f) {
        if (t < .4f || alpha < .02f || x1 <= x0) return
        val s = c.save(); val end = y + t + dip * .35f; val a = (alpha.coerceAtMost(1f) * 255).toInt()
        if (dip > .5f) { path.rewind(); path.moveTo(x0, y); bend(x0, x1, y, dip, u, d); path.lineTo(x1, end); path.lineTo(x0, end); path.close(); c.clipPath(path) }
        at.set(x0, y, x1, end); p.reset(); p.isFilterBitmap = false; p.alpha = a; c.drawBitmap(slab(id, f, t / d, l), null, at, p)
        m.setScale(x1 - x0, 1f); m.postTranslate(x0, 0f); along.setLocalMatrix(m); p.reset(); p.shader = along; p.alpha = a; c.drawRect(at, p)
        if (t > 8 * d) { val e = 7 * d; m.setScale(1f, e); m.postTranslate(0f, end - e); under.setLocalMatrix(m); p.reset(); p.shader = under; p.alpha = a; c.drawRect(x0, end - e, x1, end, p) }
        p.shader = null; c.restoreToCount(s)
    }

    fun edge(c: Canvas, x0: Float, x1: Float, y: Float, d: Float, colour: Int, alpha: Float = 1f, dip: Float = 0f, u: Float = .5f, wide: Float = 1.5f) {
        if (alpha < .02f) return; p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = wide * d; p.color = withAlpha(colour, alpha.coerceAtMost(1f))
        if (Math.abs(dip) < .4f) { c.drawLine(x0, y, x1, y, p); return }; path.rewind(); path.moveTo(x0, y); bend(x0, x1, y, dip, u, d); c.drawPath(path, p)
    }

    /** How lately: four lamps for today, three this week, two this month, one this season. */
    fun lamps(ms: Long, now: Long = System.currentTimeMillis()): Int { if (ms <= 0) return 0; val h = (now - ms) / 3_600_000; return if (h < 24) 4 else if (h < 168) 3 else if (h < 720) 2 else if (h < 2200) 1 else 0 }
    fun lights(c: Canvas, right: Float, y: Float, n: Int, d: Float, alpha: Float) {
        for (i in 0 until n) { val x = right - 12 * d - i * 16 * d; val s = c.save(); c.translate(x + 6 * d, y - .7f * d); c.scale(1f, .5f); spark(c, 0f, 0f, 13 * d, .5f * alpha); c.restoreToCount(s); p.reset(); p.color = withAlpha(lit, alpha); c.drawRect(x, y - 2.2f * d, x + 12 * d, y + .8f * d, p) }
    }
    /** Light run along the line that has just taken something. [k] 0 to 1. */
    fun run(c: Canvas, x0: Float, x1: Float, y: Float, k: Float, d: Float) { val x = x0 + (x1 - x0) * k; val a = Math.sin(k * Math.PI).toFloat(); val s = c.save(); c.translate(x, y); c.scale(1f, .12f); spark(c, 0f, 0f, 80 * d, a); c.restoreToCount(s); p.reset(); p.color = withAlpha(lit, a); c.drawRect(x - 24 * d, y - 1.2f * d, x + 24 * d, y + 1.2f * d, p) }

    private var round: Bitmap? = null; private var roundOf = 0
    private fun spark(c: Canvas, x: Float, y: Float, r: Float, alpha: Float) {
        if (alpha <= .01f) return; val g = glow
        val b = round?.takeIf { roundOf == g } ?: Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { b -> val q = Paint(); q.shader = RadialGradient(64f, 64f, 64f, intArrayOf(g, withAlpha(g, .55f), withAlpha(g, .14f), withAlpha(g, 0f)), floatArrayOf(0f, .18f, .5f, 1f), Shader.TileMode.CLAMP); Canvas(b).drawRect(0f, 0f, 128f, 128f, q); round = b; roundOf = g }
        p.reset(); p.isFilterBitmap = true; p.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt(); at.set(x - r, y - r, x + r, y + r); c.drawBitmap(b, null, at, p)
    }

    private val tones = intArrayOf(c(0xFF6FA0BE), c(0xFF6B3C50), c(0xFFF0BE84), c(0xFFA9C4B6), c(0xFF33507A)).map { Layer(.2f, it) }
    /** A small pack in a material, for the pickers and the first page. */
    fun sample(c: Canvas, r: RectF, f: Front, d: Float) { body(c, r.left, r.right, r.top, r.height(), "sample", f, tones, d); edge(c, r.left, r.right, r.top, d, Kit.CHAMPAGNE) }
}

/** What colour a file is, seen from its edge: its picture's own if it has one, else its paper's. */
object Tone {
    private val known = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun of(i: Item): Int = known[i.path] ?: when (i.kind) { Kind.PDF, Kind.TEXT -> c(0xFFF2EBDC); Kind.SHEET -> c(0xFFB9CDB4); Kind.ZIP -> c(0xFFC6A468); Kind.AUDIO -> intArrayOf(c(0xFF5E2C30), c(0xFF2C5046), c(0xFF6B5230), c(0xFF34395A), c(0xFF5B3F55))[Math.floorMod(i.name.hashCode(), 5)]; Kind.VIDEO -> c(0xFF2E2822); Kind.APP -> c(0xFF24523F); Kind.IMAGE -> c(0xFFC9BCA2); else -> c(0xFFEFE4CB) }
    /** Read off the main thread; [then] on it, once, when the colour is new. */
    fun learn(i: Item, b: Bitmap, then: () -> Unit) { if (known.containsKey(i.path)) return; Reader.later { val s = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b; val q = Bitmap.createScaledBitmap(s, 1, 1, true); known[i.path] = q.getPixel(0, 0) or (255 shl 24); Reader.main.post(then) } }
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
