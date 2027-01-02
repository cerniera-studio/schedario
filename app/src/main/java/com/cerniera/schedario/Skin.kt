package com.cerniera.schedario

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.cerniera.kit.Kit
import com.cerniera.kit.withAlpha
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** The colours of the page, by night and by day. Kit's own sheets rise over them. */
object Tint {
    private fun pick(night: Long, day: Long) = (if (Kit.dark) night else day).toInt()
    val ground get() = pick(0xFF050907, 0xFFEAE4D7)
    val ink get() = pick(0xFFF6F1E6, 0xFF1D1B19)
    val mute get() = pick(0xFFB2B2A6, 0xFF5C5548)
    val champ get() = pick(0xFFE3C68F, 0xFF76531F)
    val line get() = pick(0x2EF6F1E6, 0x2E1D1B19)
    val glass get() = pick(0xFC131B17, 0xFCFAF6EC)
    /** Space, and only space: what would be free. Everything he can press is gold (Mechack, 1 Jan 2027). */
    val lime get() = pick(0xFFBEDE80, 0xFF2F6434)
    /** The same, on a folder's own dark. */
    const val LIME = 0xFFBEDE80.toInt()
    val red get() = pick(0xFFF2747A, 0xFFA5161E)
    val foil get() = if (Kit.dark) intArrayOf(0xFFF3D795.toInt(), 0xFFC9A052.toInt()) else intArrayOf(0xFFA97C3A.toInt(), 0xFF76531F.toInt())
    val onFoil get() = pick(0xFF1B1509, 0xFFFFF8EA)
    const val PALE = 0xFFFFE9B8.toInt()
}

/** A mark written the way SVG writes one, so the app draws exactly the outlines that were approved. */
object Trace {
    fun of(s: String): Path {
        val p = Path(); var i = 0; var x = 0f; var y = 0f; var sx = 0f; var sy = 0f; var op = 'M'; var hx = 0f; var hy = 0f
        fun more(): Boolean { while (i < s.length && (s[i] == ' ' || s[i] == ',')) i++; return i < s.length && (s[i].isDigit() || s[i] == '-' || s[i] == '.') }
        fun n(): Float { more(); val a = i; if (s[i] == '-') i++; var dot = false; while (i < s.length && (s[i].isDigit() || s[i] == '.' && !dot)) { if (s[i] == '.') dot = true; i++ }; return s.substring(a, i).toFloat() }
        // An arc's two switches may be written with nothing between them
        fun flag(): Boolean { more(); return s[i++] == '1' }
        while (i < s.length) {
            if (!more()) { if (i >= s.length) break; op = s[i++] }
            val r = op.isLowerCase(); val ox = if (r) x else 0f; val oy = if (r) y else 0f
            when (op.uppercaseChar()) {
                'M' -> { x = ox + n(); y = oy + n(); p.moveTo(x, y); sx = x; sy = y; op = if (r) 'l' else 'L' }
                'L' -> { x = ox + n(); y = oy + n(); p.lineTo(x, y) }
                'H' -> { x = ox + n(); p.lineTo(x, y) }
                'V' -> { y = oy + n(); p.lineTo(x, y) }
                'Q' -> { val a = ox + n(); val b = oy + n(); x = ox + n(); y = oy + n(); p.quadTo(a, b, x, y) }
                'C' -> { val a = ox + n(); val b = oy + n(); val c = ox + n(); val e = oy + n(); x = ox + n(); y = oy + n(); p.cubicTo(a, b, c, e, x, y); hx = 2 * x - c; hy = 2 * y - e }
                // Carries on from the curve before, as smoothly as it left it
                'S' -> { val c = ox + n(); val e = oy + n(); x = ox + n(); y = oy + n(); p.cubicTo(hx, hy, c, e, x, y); hx = 2 * x - c; hy = 2 * y - e }
                'A' -> { val rx = n(); val ry = n(); n(); val big = flag(); val way = flag(); val tx = ox + n(); val ty = oy + n(); arc(p, x, y, rx, ry, big, way, tx, ty); x = tx; y = ty }
                'Z' -> { p.close(); x = sx; y = sy }
                else -> return p
            }
        }
        return p
    }
    private fun arc(p: Path, x0: Float, y0: Float, rx0: Float, ry0: Float, big: Boolean, way: Boolean, x1: Float, y1: Float) {
        val a = (x0 - x1) / 2; val b = (y0 - y1) / 2; var rx = rx0; var ry = ry0; val l = a * a / (rx * rx) + b * b / (ry * ry); if (l > 1) { rx *= sqrt(l); ry *= sqrt(l) }
        val k = sqrt(maxOf(0f, (rx * rx * ry * ry - rx * rx * b * b - ry * ry * a * a) / (rx * rx * b * b + ry * ry * a * a))) * if (big == way) -1 else 1
        val cx = k * rx * b / ry; val cy = -k * ry * a / rx; val mx = cx + (x0 + x1) / 2; val my = cy + (y0 + y1) / 2
        val from = atan2((b - cy) / ry, (a - cx) / rx); var by = atan2((-b - cy) / ry, (-a - cx) / rx) - from; val whole = (2 * Math.PI).toFloat(); if (way && by < 0) by += whole; if (!way && by > 0) by -= whole
        // Two halves, so a full turn is never taken for none
        val o = RectF(mx - rx, my - ry, mx + rx, my + ry); val g = (180 / Math.PI).toFloat(); p.arcTo(o, from * g, by * g / 2, false); p.arcTo(o, (from + by / 2) * g, by * g / 2, false)
    }
}

/** The marks of the new pages, on a 24 grid in one line weight. */
enum class Ico(s: String, val fat: Float = 1.5f, val full: Boolean = false) {
    HOME("M4 11.5L12 4.500l8 7M6 10v9.500h4.500V14h3v5.500H18V10"), FIND("M10.500 4a6.500 6.500 0 100 13 6.500 6.500 0 000-13zM15.300 15.300L20 20"),
    SELECT("M4.500 12a7.500 7.500 0 1115 0 7.500 7.500 0 01-15 0zM8.500 12.200l2.500 2.500 4.700-5"), STAR("M12 4l2.400 5.100 5.600.700-4.100 3.800 1.100 5.500L12 16.400l-5 2.700 1.100-5.500L4 9.800l5.600-.700z"), PLUS("M12 5v14M5 12h14"),
    TICK("M6 12.500l4 4 8-9", 2.4f), CLOSE("M6 6l12 12M18 6L6 18"), BACK("M14.500 5l-7 7 7 7"), DOWN("M7 10l5 5 5-5"), GO("M5 12h14M13.500 6.500L19 12l-5.500 5.500"),
    PEN("M4 20h16M6 15.500l9.500-9.500 3 3L9 18.500l-4 .500z"), MOVE("M4 8v11h16V8M12 3v11M8 10l4 4 4-4"), COPY("M9 9h11v11H9zM5 15H4V4h11v1"), SHARE("M12 15V4M8 7.500L12 3.500l4 4M5 12v8h14v-8"), MORE("M5.500 12h.010M12 12h.010M18.500 12h.010", 3.4f),
    BIN("M4.500 7h15M9.500 7V4h5v3M6.300 7l1 13h9.400l1-13"), UNDO("M8 5L4 9l4 4M4 9h10a5 5 0 010 10H9"), DOTS("M12 5.500v.010M12 12v.010M12 18.500v.010", 3.4f), SPARK("M12 4c.600 5 3 7.400 8 8-5 .600-7.400 3-8 8-.600-5-3-7.400-8-8 5-.600 7.400-3 8-8z", 1.2f, true),
    CLOCK("M12 4a8 8 0 100 16 8 8 0 000-16zM12 7.500V12l3 2"), FOLDER("M3.500 18V7.500q0-2 2-2h3.200c2 0 1.800 2 3.600 2h6.200q2 0 2 2V18q0 1.500-1.500 1.500H5q-1.500 0-1.500-1.500z"), 
    GEAR("M12 9a3 3 0 100 6 3 3 0 000-6zM12 3.500l1 2.600 2.700-1 .600 2.800 2.800.600-1 2.700 2.600.800-2.600 1 1 2.700-2.800.600-.600 2.800-2.700-1-1 2.600-1-2.600-2.700 1-.600-2.800-2.800-.600 1-2.700-2.600-1 2.600-.800-1-2.700 2.800-.600.600-2.800 2.700 1z"),
    LAST("M3.500 18V7.500q0-2 2-2h3.200c2 0 1.800 2 3.600 2h6.200q2 0 2 2V18q0 1.500-1.500 1.500H5q-1.500 0-1.500-1.500zM15 13.500H9M11.300 11L8.800 13.500l2.500 2.500"), SORT("M5 7h14M5 12h9.500M5 17h5"),
    SUN("M12 8a4 4 0 100 8 4 4 0 000-8zM12 2.800v2M12 19.200v2M2.800 12h2M19.200 12h2M5.500 5.500l1.400 1.400M17.100 17.100l1.400 1.400M5.500 18.500l1.400-1.400M17.100 6.900l1.400-1.400"), SOUND("M4 9.500h3.500L12 5.500v13l-4.500-4H4zM15.500 9a4.500 4.500 0 010 6M18 6.500a8 8 0 010 11"), LOCK("M6.500 11h11v8.500h-11zM9 11V8a3 3 0 016 0v3"),
    /** The two panels as a pair, and which of them is in hand. */ PAIR("M6.500 5h11q3.500 0 3.500 3.500v7q0 3.500-3.500 3.500h-11Q3 19 3 15.500v-7Q3 5 6.500 5zM12 5v14");
    val path: Path by lazy { Trace.of(s) }

    companion object {
        fun draw(c: Canvas, path: Path, x: Float, y: Float, size: Float, colour: Int, p: Paint, fat: Float = 1.5f, full: Boolean = false) {
            c.save(); c.translate(x - size / 2, y - size / 2); c.scale(size / 24, size / 24); p.reset(); p.isAntiAlias = true; p.color = colour; p.style = if (full) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE; p.strokeWidth = fat; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; c.drawPath(path, p); c.restore()
        }
        fun draw(c: Canvas, i: Ico, x: Float, y: Float, size: Float, colour: Int, p: Paint) = draw(c, i.path, x, y, size, colour, p, i.fat, i.full)
    }
}

/** What a folder is made of: the material of whatever it mostly holds (Mechack, 31 Dec 2026, from the design he approved that day). */
enum class Skin(val word: String, private val res: Int, s: String) {
    PHOTOS("Photos", R.drawable.skin_photos, "M4.500 7q0-2.500 2.500-2.500h10q2.500 0 2.500 2.500v10q0 2.500-2.500 2.500H7Q4.500 19.500 4.500 17zM5 16.500l4.500-5 3.500 4 2.500-2.500 4 4M9 8.300v.010"),
    FILMS("Films", R.drawable.skin_films, "M7.500 5.800v12.400q0 1.700 1.500.800l9.800-6.200q1.200-.800 0-1.600L9 5q-1.500-.900-1.500.800z"),
    MUSIC("Music", R.drawable.skin_music, "M9.500 17.500V6.200l9-1.900v11.200M9.500 17.500a2.600 2.400 0 11-5.200 0 2.600 2.400 0 015.200 0zM18.500 15.500a2.600 2.400 0 11-5.200 0 2.600 2.400 0 015.200 0zM9.500 9.200l9-1.900"),
    DOCUMENTS("Documents", R.drawable.skin_documents, "M6 6.500q0-2 2-2h8q2 0 2 2v11q0 2-2 2H8q-2 0-2-2zM6 9.500h12M6 14.500h12"),
    DOWNLOADS("Downloads", R.drawable.skin_downloads, "M12 4.500v11M7.500 11.500l4.500 4.500 4.500-4.500M5 19.500h14"),
    APPS("Apps", R.drawable.skin_apps, "M12 3.800l7.300 4.100v8.200L12 20.200l-7.300-4.100V7.900zM4.700 7.900L12 12l7.300-4.100M12 12v8.200"),
    ARCHIVES("Archives", R.drawable.skin_archives, "M5 9h14v8.500q0 2-2 2H7q-2 0-2-2zM5 9l1.500-4.500h11L19 9M10 13h4"),
    SCREENSHOTS("Screenshots", R.drawable.skin_screenshots, "M7.500 4h9q1.500 0 1.500 1.500v13q0 1.500-1.500 1.500h-9Q6 20 6 18.500v-13Q6 4 7.500 4zM9.500 8.500V7h2M14.500 15.500V17h-2"),
    SYSTEM("System", R.drawable.skin_system, "M4.500 7q0-2.500 2.500-2.500h10q2.500 0 2.500 2.500v10q0 2.500-2.500 2.500H7Q4.500 19.500 4.500 17zM8.500 9.500l2.500 2.500-2.500 2.500M13 15h3");
    val path: Path by lazy { Trace.of(s) }
    /** The light this material gives: the same on its folder as in the wave, so one explains the other. */
    val lit get() = when (this) { PHOTOS, SCREENSHOTS -> 0xFFBEDE80.toInt(); FILMS -> 0xFFF6CA68.toInt(); MUSIC -> 0xFFFFB068.toInt(); DOCUMENTS, ARCHIVES -> 0xFFF0DCB4.toInt(); DOWNLOADS -> 0xFF8AD2E4.toInt(); APPS -> 0xFFBFA4E6.toInt(); SYSTEM -> 0xFFCED4D2.toInt() }
    /** The same material in deep shade, for words to stand on. */
    val dusk get() = com.cerniera.kit.blendOpaque(0xFF050A08.toInt(), lit, .10f)

    companion object {
        private val held = EnumMap<Skin, Bitmap>(Skin::class.java); private lateinit var from: Resources
        fun start(c: Context) { from = c.applicationContext.resources; Reader.later { entries.forEach(::picture) } }
        fun picture(s: Skin): Bitmap = synchronized(held) { held.getOrPut(s) { BitmapFactory.decodeResource(from, s.res, BitmapFactory.Options().apply { inScaled = false }) } }

        fun of(k: Kind) = when (k) { Kind.IMAGE -> PHOTOS; Kind.VIDEO -> FILMS; Kind.AUDIO -> MUSIC; Kind.ZIP -> ARCHIVES; Kind.APP -> APPS; Kind.PDF, Kind.TEXT, Kind.SHEET -> DOCUMENTS; else -> SYSTEM }
        private val places = mapOf(Sets.PHOTOS to PHOTOS, Sets.FILMS to FILMS, Sets.MUSIC to MUSIC, Sets.PAPERS to DOCUMENTS, Sets.INSTALLS to APPS, Sets.REST to SYSTEM, Sets.LARGE to MUSIC, Sets.OLD to FILMS, Sets.DOWNLOADS to DOWNLOADS, Sets.SHOTS to SCREENSHOTS, Sets.OLD_INSTALLS to APPS, Sets.COPIES to PHOTOS, Sets.CACHE to SYSTEM, Sets.APPS to ARCHIVES, Sets.ALL_APPS to APPS, Sets.ROOM to MUSIC, Sets.RECENT to PHOTOS, Sets.KEPT to MUSIC, Pane.BIN to SYSTEM)
        /** A folder with a known use wears it from the first; any other, whatever most of its files are. */
        fun of(path: String, home: String): Skin {
            places[path]?.let { return it }; if (path.startsWith(Sets.MONTH)) return Phone.lots[path]?.let { places[it.mostly] } ?: ARCHIVES; if (path == home) return ARCHIVES; val n = path.substringAfterLast('/')
            if (path.substringBeforeLast('/') == home) when (n) { "Download" -> return DOWNLOADS; "Android" -> return SYSTEM }
            if (n.contains("screenshot", true)) return SCREENSHOTS
            Phone.mostly(path)?.let { return of(it) }
            return when (n) { "DCIM", "Pictures", "Camera" -> PHOTOS; "Movies" -> FILMS; "Music", "Recordings", "Ringtones", "Alarms", "Notifications", "Audiobooks", "Podcasts" -> MUSIC; "Documents" -> DOCUMENTS; else -> ARCHIVES }
        }
    }
}

/**
 * How one folder's piece was cut from its material: turned, mirrored, taken from another part of the hide, a
 * shade warmer or cooler. Always the same for the same folder, so it is known by sight, and never quite another's.
 */
class Cut(id: String, s: Skin) {
    private val r = java.util.Random(id.hashCode() * 2654435761L + 97); private fun f(a: Float, b: Float) = a + (b - a) * r.nextFloat()
    private val reel = s == Skin.FILMS
    val turn = if (reel) f(-180f, 180f) else f(-24f, 24f) + if (r.nextBoolean()) 180f else 0f
    val flip = r.nextBoolean(); val near = if (reel) f(1f, 1.2f) else f(1.12f, 1.75f); val dx = if (reel) f(-.05f, .05f) else f(-.30f, .30f); val dy = if (reel) f(-.04f, .04f) else f(-.26f, .26f)
    val shade: ColorMatrixColorFilter = ColorMatrix().let { m -> val w = f(-.055f, .055f); val l = f(.92f, 1.08f); m.setSaturation(f(.90f, 1.14f)); m.postConcat(ColorMatrix().apply { setScale(l * (1 + w), l, l * (1 - w), 1f) }); ColorMatrixColorFilter(m) }

    companion object { private val known = android.util.LruCache<String, Cut>(400); fun of(id: String, s: Skin) = known["${s.name}|$id"] ?: Cut(id, s).also { known.put("${s.name}|$id", it) } }
}

/** One folder, drawn: its material, a lip that takes the light, a shadow, its mark. [k] 0 is a folder; 1, chosen, has filled its square and is lit. */
object Folder {
    private val p = Paint(); private val m = Matrix(); private val shapes = android.util.LruCache<Long, Path>(60); private val hides = android.util.LruCache<String, Shader>(80)

    /** A swell where the tab would be, a dip, a second, lower swell. */
    fun shape(w: Float, h: Float, k: Float, o: Float, out: Path = Path()): Path = out.apply {
        rewind(); val q = 1 - k; val r = minOf(26f, w * .17f); /* A tall folder's tab is no deeper than a square one's */ val t = minOf(h, w * .9f); fun y(v: Float) = o + t * v * q
        val b = h - o
        moveTo(o, y(.16f) + r); cubicTo(o, y(.03f) + r * .34f, o + w * .045f, y(0f), o + w * .19f, y(0f)); cubicTo(w * .40f, y(0f), w * .42f, y(.135f), w * .62f, y(.135f)); cubicTo(w * .76f, y(.135f), w * .76f, y(.075f), w - o - w * .13f, y(.085f)); cubicTo(w - o - w * .03f, y(.095f), w - o, y(.14f) + r * .3f, w - o, y(.18f) + r)
        lineTo(w - o, b - r); quadTo(w - o, b, w - o - r, b); lineTo(o + r, b); quadTo(o, b, o, b - r); close()
    }
    private fun kept(w: Float, h: Float, k: Float, o: Float): Path {
        // Only at rest are they kept: one that is opening is a new outline every frame
        if (k > 0f && k < 1f) return shape(w, h, k, o)
        val key = ((w * 4).toLong() shl 34) or ((h * 4).toLong() shl 16) or ((o * 10).toLong() shl 4) or k.toLong(); return shapes[key] ?: shape(w, h, k, o).also { shapes.put(key, it) }
    }
    private fun hide(s: Skin, id: String?, w: Float, h: Float): Shader {
        val key = "${s.ordinal}|$id|${w.toInt()}|${h.toInt()}"; hides[key]?.let { return it }; val b = Skin.picture(s); val iw = b.width.toFloat(); val ih = b.height.toFloat(); val z = maxOf(w / iw, h / ih); m.reset()
        if (id == null) { m.setScale(z, z); m.postTranslate((w - iw * z) / 2, (h - ih * z) * .3f) }
        else { val q = Cut.of(id, s); fun cut(near: Float, far: Float) { val j = z * near; m.setTranslate(-iw / 2, -ih / 2); m.postScale(if (q.flip) -j else j, j); m.postRotate(q.turn); m.postTranslate(w * (.5f + q.dx * far), h * ((if (s == Skin.FILMS) .52f else .5f) + q.dy * far)) }
            fun whole(): Boolean { val v = Matrix(); if (!m.invert(v)) return true; val a = floatArrayOf(0f, 0f, w, 0f, 0f, h, w, h); v.mapPoints(a); return (0 until 8 step 2).all { a[it] >= 0f && a[it] <= iw && a[it + 1] >= 0f && a[it + 1] <= ih } }
            // A cut that would run off the hide shows where it turns back on itself: it's taken nearer the middle, then closer, until it doesn't
            cut(q.near, 1f); if (s != Skin.FILMS && !whole()) run { for (k in listOf(1f, 1.12f, 1.25f, 1.4f, 1.6f)) for (f in listOf(1f, .75f, .5f, .25f, 0f)) { cut(maxOf(q.near * k, 1f), f); if (whole()) return@run } } }
        return BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply { setLocalMatrix(m) }.also { hides.put(key, it) }
    }

    /**
     * In dp, at the canvas's own corner. [id]: whose cut it is; none for the six of Home, which are the material's
     * own best view. [inner]: words will stand on it, from [words] down. [lx], [ly]: where the light is, -1 to 1, as the phone is tilted.
     */
    fun draw(c: Canvas, w: Float, h: Float, s: Skin, id: String?, k: Float = 0f, inner: Boolean = false, now: Boolean = false, lx: Float = 0f, ly: Float = 0f, shine: Float = 0f, mark: Boolean = true, shadow: Boolean = true, words: Float = h * .60f, melt: Boolean = false) {
        val f = kept(w, h, k, 0f); p.reset(); p.isAntiAlias = true
        if (shadow) { p.color = 0xFF0A0F0C.toInt(); if (k > .02f) p.setShadowLayer(17f, 0f, 0f, withAlpha(0xFFFFD98A.toInt(), .75f * k)) else p.setShadowLayer(11f, 0f, 5f, if (Kit.dark) 0xA0000000.toInt() else 0x66000000); c.drawPath(f, p); p.clearShadowLayer() }
        val skin = hide(s, id, w, h); p.shader = skin; p.isFilterBitmap = true; if (id != null) p.colorFilter = Cut.of(id, s).shade; c.drawPath(f, p); p.colorFilter = null
        fun wash(g: Shader) { p.shader = g; c.drawPath(f, p) }
        val far = maxOf(w, h) * .85f; wash(RadialGradient(w * (.45f + .22f * lx), h * (.45f + .16f * ly), far, intArrayOf(0x26FFFFFF, 0, 0x70000000), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP))
        // A tilted phone runs a band of light across: added to the material's own brightness, so threads and veins flare and the folds stay dark
        if (shine > 0f) {
            val at = .5f + .72f * lx; val x = w * at; val y = h * (.5f + .3f * ly); val a = shine.coerceAtMost(1f); val b = w * .42f
            val band = LinearGradient(x - b, y - b * .55f, x + b, y + b * .55f, intArrayOf(0, withAlpha(0xFFFFF1D2.toInt(), .34f * a), withAlpha(-1, .95f * a), withAlpha(0xFFFFF1D2.toInt(), .34f * a), 0), floatArrayOf(0f, .30f, .5f, .70f, 1f), Shader.TileMode.CLAMP)
            p.blendMode = BlendMode.PLUS; p.shader = ComposeShader(skin, band, BlendMode.MODULATE); c.drawPath(f, p); p.blendMode = null
        }
        // On Home the material melts into its own dusk, and the words stand on that (Mechack, 2 Jan 2027: a folder is one finished thing, not a picture over a caption)
        if (melt) { val g = s.dusk; val u = words / h; wash(LinearGradient(0f, 0f, 0f, h, intArrayOf(withAlpha(g, 0f), withAlpha(g, 0f), withAlpha(g, .74f), withAlpha(g, .93f), withAlpha(g, .96f)), floatArrayOf(0f, (u - .26f).coerceAtLeast(0f), (u + .01f).coerceAtMost(.9f), (u + .16f).coerceAtMost(.95f), 1f), Shader.TileMode.CLAMP)) }
        else if (inner) wash(LinearGradient(0f, h * .3f, 0f, h, intArrayOf(0x00050A08, 0xA0050A08.toInt(), 0xD8050A08.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP))
        else if (mark) wash(RadialGradient(w / 2, h * .56f, w * .34f, 0x68050A08, 0x00050A08, Shader.TileMode.CLAMP))
        if (k > 0f) { c.save(); c.clipPath(f); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f; p.color = withAlpha(0xFFFFE8B4.toInt(), .55f * k); c.drawPath(kept(w, h, 0f, 0f), p); p.style = Paint.Style.FILL; p.color = withAlpha(0xFFFFD276.toInt(), .07f * k); c.drawPath(f, p); c.restore() }
        val e = kept(w, h, k, .8f); p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f
        p.shader = LinearGradient(w * .5f * lx, h * .3f * ly, w * (.7f + .5f * lx), h * (1 + .3f * ly), intArrayOf(0xA8FFF6E4.toInt(), 0x4CFFF6E4, 0x1EFFF6E4, 0x58FFF6E4), floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP); c.drawPath(e, p); p.shader = null
        if (k > 0f) { p.color = withAlpha(0xFFFFECBE.toInt(), k); p.strokeWidth = 2.2f; p.setShadowLayer(10f, 0f, 0f, withAlpha(0xFFFFD98A.toInt(), k)); c.drawPath(e, p); p.clearShadowLayer() }
        if (mark) { val top = h * .13f; val q = if (inner) minOf(38f, w * .24f, words - top - 8).coerceAtLeast(20f) else minOf(38f, w * .31f); val y = if (inner) (top + words - 2) / 2 else h * .565f; Ico.draw(c, s.path, w / 2 + .5f, y + 1.2f, q, 0x90000000.toInt(), p, 2.6f); Ico.draw(c, s.path, w / 2, y, q, -1, p, 1.75f) }
        if (now && k < .5f) { p.reset(); p.isAntiAlias = true; p.color = Tint.PALE; p.setShadowLayer(9f, 0f, 0f, 0xFFFFD98A.toInt()); c.drawCircle(w - 17, h * .085f + 18, 4.2f, p); p.clearShadowLayer() }
    }
    fun forget() { hides.evictAll() }
}

/**
 * The phone's tilt, as a light that leans across the folders. It listens only while Home is on screen, measures from
 * however he is holding it, and once the phone is still it stops asking for frames.
 */
class Tilt(c: Context, private val turned: () -> Int, private val move: () -> Unit) : android.hardware.SensorEventListener {
    private val m = c.getSystemService(android.hardware.SensorManager::class.java); private val s = m?.let { it.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY) ?: it.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) }
    private var on = false; private var bx = 0f; private var by = 0f; private var set = false; private var last = 0L
    var x = 0f; private set; var y = 0f; private set
    /** How bright the band is: more, the further the phone has gone from how it was held. */
    val shine get() = if (held) 1f else (.26f + sqrt(x * x + y * y) * 1.1f).coerceAtMost(1f)
    /** Fixed for the emulator's pictures. */
    private var held = false
    fun hold(at: Float?) { held = at != null; x = at ?: 0f; y = 0f; move() }
    fun listen(yes: Boolean) { if (yes == on || s == null) return; on = yes; set = false; if (yes) m.registerListener(this, s, 20_000) else m.unregisterListener(this) }

    override fun onSensorChanged(e: android.hardware.SensorEvent) {
        if (held) return; val a = e.values[0] / 9.81f; val b = e.values[1] / 9.81f
        val (gx, gy) = when (turned()) { 1 -> -b to a; 2 -> -a to -b; 3 -> b to -a; else -> a to b }
        val dt = if (last == 0L) .02f else ((e.timestamp - last) / 1e9f).coerceIn(.001f, .1f); last = e.timestamp; if (!set) { bx = gx; by = gy; set = true }
        // What counts as level follows the hand slowly, so the light comes back to rest however the phone is held
        bx += (gx - bx) * dt * .45f; by += (gy - by) * dt * .45f; val tx = ((bx - gx) * 3.2f).coerceIn(-1f, 1f); val ty = ((gy - by) * 2.4f).coerceIn(-1f, 1f); val k = (dt * 9f).coerceAtMost(1f); val nx = x + (tx - x) * k; val ny = y + (ty - y) * k
        if (abs(nx - x) + abs(ny - y) > .0012f) { x = nx; y = ny; move() }
    }
    override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
}
