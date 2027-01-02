package com.cerniera.schedario

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.text
import com.cerniera.kit.text.ink
import com.cerniera.kit.withAlpha
import kotlin.math.abs
import kotlin.math.exp

fun View.tick() = performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
val still get() = !android.animation.ValueAnimator.areAnimatorsEnabled()
/** The largest these words can be, up to [size] sp, and still be whole in [room]. */
fun Context.whole(s: String, size: Float, room: Float, colour: Int, weight: Int = 400, display: Boolean = false, least: Float = 10f): android.text.TextPaint { var k = size; while (true) { val p = ink(sp(k), colour, weight, display); if (k <= least || p.measureText(s) <= room) return p; k -= .5f } }
private fun Paint.fresh() { reset(); isAntiAlias = true }
private fun glass(c: Canvas, r: RectF, q: Float, p: Paint, d: Float, fill: Int = Tint.glass, lift: Float = 0f) {
    p.fresh(); p.color = fill; if (lift > 0) p.setShadowLayer(lift * d, 0f, lift * .4f * d, 0x77000000); c.drawRoundRect(r, q, q, p); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = d; val i = d / 2
    p.shader = LinearGradient(0f, r.top, 0f, r.bottom, withAlpha(-1, if (Kit.dark) .30f else .9f), Tint.line, Shader.TileMode.CLAMP); c.drawRoundRect(r.left + i, r.top + i, r.right - i, r.bottom - i, q, q, p)
}

/** A button with words on it. */
class Pill(c: Context, words: String, private val icon: Ico? = null, private val how: How, private val tall: Int = 50, private val size: Float = 15.5f, tap: () -> Unit) : View(c) {
    enum class How { FOIL, GLASS, GOLD, PLAIN, /** On a folder's own material, whatever the light. */ OVER }
    private val d = resources.displayMetrics.density; private val p = Paint(); private val r = RectF()
    var words = words; set(v) { if (field != v) { field = v; contentDescription = v; requestLayout(); invalidate() } }
    /** What it would give back, in the green that means space; left out where there's no room to say it whole. */
    var gain = ""; set(v) { if (field != v) { field = v; stateDescription = if (v.isEmpty()) null else "${v.removePrefix("+")} easy to let go"; requestLayout(); invalidate() } }
    private val more get() = if (gain.isEmpty()) 0f else context.ink(context.sp(size), 0, 500).measureText(gain) + 9 * d
    /** Lit a little, because now is when it's wanted. */
    var glow = false; set(v) { if (field != v) { field = v; invalidate() } }
    init { contentDescription = words; isClickable = true; isFocusable = true; setOnClickListener { tick(); tap() } }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    private val end get() = icon == Ico.GO || icon == Ico.DOWN
    private val side get() = when (how) { How.PLAIN, How.OVER -> 10f; else -> if (icon == null) 22f else 17f } * d
    override fun onMeasure(w: Int, h: Int) { val need = (context.ink(context.sp(size), 0, 500).measureText(words) + 2 * side + if (icon != null) 28 * d else 0f).toInt().plus(1).coerceAtLeast(context.px(48)).let { n -> val m = (n + more).toInt() + 1; if (gain.isNotEmpty() && (MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED || m <= MeasureSpec.getSize(w))) m else n }; setMeasuredDimension(resolveSize(need, w), maxOf(context.px(tall), (context.sp(size) * 1.9f).toInt())) }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); r.set(0f, 0f, w, h); if (isPressed) c.scale(.97f, .97f, w / 2, h / 2)
        val ink = when (how) { How.FOIL -> { p.fresh(); val f = Tint.foil; p.shader = LinearGradient(0f, 0f, 0f, h, f[0], f[1], Shader.TileMode.CLAMP); if (glow) p.setShadowLayer(16 * d, 0f, 0f, withAlpha(0xFFFFD98A.toInt(), .9f)) else p.setShadowLayer(9 * d, 0f, 4 * d, 0x55000000); c.drawRoundRect(r, h / 2, h / 2, p); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = d; p.shader = LinearGradient(0f, 0f, 0f, h * .5f, 0x90FFFFFF.toInt(), 0, Shader.TileMode.CLAMP); c.drawRoundRect(d / 2, d / 2, w - d / 2, h - d / 2, h / 2, h / 2, p); Tint.onFoil }
            How.GLASS -> { glass(c, r, h / 2, p, d); Tint.mute }
            How.GOLD -> { glass(c, r, h / 2, p, d, com.cerniera.kit.blendOpaque(Tint.glass or (255 shl 24), Tint.champ, .20f), 8f); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = withAlpha(Tint.champ, .75f); c.drawRoundRect(d, d, w - d, h - d, h / 2, h / 2, p); Tint.ink }
            How.OVER -> -1; else -> Tint.champ }
        if (isFocused) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Tint.champ; c.drawRoundRect(d, d, w - d, h - d, h / 2, h / 2, p) }
        val room = w - 2 * side - if (icon != null) 28 * d else 0f; val t = context.whole(words, size, room + 1, ink, 500); val tw = t.measureText(words); val all = tw + if (icon != null) 28 * d else 0f; var x = if (how == How.PLAIN || how == How.OVER) w - side - all else (w - all) / 2; val y = h / 2
        if (how == How.OVER) t.setShadowLayer(4 * d, 0f, d, 0xB0000000.toInt()) else if (glow && how == How.PLAIN) { p.fresh(); p.shader = RadialGradient(x + all / 2, y, all * .62f, withAlpha(Tint.champ, .26f), 0, Shader.TileMode.CLAMP); c.save(); c.scale(1f, .5f, 0f, y); c.drawCircle(x + all / 2, y, all * .62f, p); c.restore() }
        if (icon != null && !end) { Ico.draw(c, icon, x + 10 * d, y, 22 * d, if (how == How.FOIL) ink else if (how == How.GLASS) Tint.mute else Tint.champ, p); x += 28 * d }
        if (gain.isNotEmpty() && x - side >= more - d) { val g = context.ink(context.sp(size), Tint.lime, 500); c.drawText(gain, x - more, y - (g.ascent() + g.descent()) / 2, g) }
        c.drawText(words, x, y - (t.ascent() + t.descent()) / 2, t); t.clearShadowLayer(); if (icon != null && end) Ico.draw(c, icon, x + tw + 15 * d, y + if (icon == Ico.DOWN) d else 0f, 19 * d, ink, p)
    }
}

/** A round button with only a mark. */
class Knob(c: Context, private val icon: Ico, says: String, private val glass: Boolean = true, private val ink: Int? = null, tap: () -> Unit) : View(c) {
    private val d = resources.displayMetrics.density; private val p = Paint()
    init { contentDescription = says; isClickable = true; isFocusable = true; setOnClickListener { tick(); tap() } }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(context.px(50), w), resolveSize(context.px(50), h))
    override fun onDraw(c: Canvas) {
        val m = minOf(width, height).toFloat(); val r = RectF((width - m) / 2, (height - m) / 2, (width + m) / 2, (height + m) / 2); if (isPressed) c.scale(.95f, .95f, width / 2f, height / 2f)
        if (glass) glass(c, r, m / 2, p, d) else if (isPressed) { p.fresh(); p.color = 0x28FFFFFF; c.drawCircle(width / 2f, height / 2f, m / 2, p) }; if (isFocused) { p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Tint.champ; c.drawCircle(width / 2f, height / 2f, m / 2 - d, p) }
        if (ink != null) Ico.draw(c, icon, width / 2f, height / 2f + d, 25 * d, 0x90000000.toInt(), p); Ico.draw(c, icon, width / 2f, height / 2f, 25 * d, ink ?: Tint.ink, p)
    }
}

/**
 * The bar at the foot of a panel. Slim until the hand reaches for it: it leans to the thumb, says what's under it, and
 * can be slid along. Choosing files, it grows to hold what can be done with them; renaming, it becomes the name.
 */
class Dock(ctx: Context, private val calls: Calls) : ViewGroup(ctx) {
    enum class Do(val icon: Ico, val word: String, val says: String) {
        HOME(Ico.HOME, "Home", "Home"), FIND(Ico.FIND, "Search", "Search"), OTHER(Ico.PAIR, "Panel", "The other panel"), SPLIT(Ico.PAIR, "Two panels", "Two panels"), CHOOSE(Ico.SELECT, "Select", "Select files"), KEPT(Ico.STAR, "Favourites", "Favourites"), NEW(Ico.PLUS, "New", "New folder or file"),
        RENAME(Ico.PEN, "Rename", "Rename"), MOVE(Ico.MOVE, "Move", "Move"), COPY(Ico.COPY, "Copy", "Copy"), SHARE(Ico.SHARE, "Share", "Share"), MORE(Ico.MORE, "More", "More about these"), BIN(Ico.BIN, "Bin", "Move to the bin"), BACK(Ico.UNDO, "Put back", "Put back where it was"), GONE(Ico.BIN, "Delete", "Delete for good"),
        ALL(Ico.TICK, "All", "Choose all"), DONE(Ico.TICK, "Done", "Done choosing"), PUT(Ico.TICK, "Put here", "Put them here"), CANCEL(Ico.CLOSE, "Cancel", "Cancel"), PREVIEW(Ico.TICK, "Preview", "Preview the new names"),
        LAST(Ico.LAST, "Last folder", "Back to the last folder"), SORT(Ico.SORT, "Sort", "Order, headings and columns"), UNPICK(Ico.CLOSE, "None", "Choose none"), CLEAR(Ico.BIN, "Move to the bin", "Move to the bin"), UNCLEAR(Ico.UNDO, "Undo", "Undo"), FREE(Ico.TICK, "Free it now", "Free it now")
    }
    interface Calls { fun did(a: Do); fun named(s: String) }
    enum class Mode { REST, CHOOSE, HOLD, NAME, ROOM }
    private val d = resources.displayMetrics.density; private val p = Paint(); private val r = RectF()
    var mode = Mode.REST; private set
    /** 0 at rest, 1 grown. */
    private var grown = 0f; private var anim: android.animation.ValueAnimator? = null
    val slim get() = context.px(66); private val deep get() = context.px(66) + maxOf(context.px(58), (context.sp(17f) * 1.5f).toInt() + context.px(30))

    /** One of the bar's own: a mark that lifts towards the thumb, and its word. */
    inner class Key(val a: Do, private val spoken: Boolean) : View(context) {
        private val z = Paint(); var lean = 0f; var lit = false; set(v) { if (field != v) { field = v; isSelected = v; invalidate() } }; var red = false; var half = -1
        var word = a.word; set(v) { if (field != v) { field = v; invalidate() } }
        /** One of those there now: beside the rail, Home and Search give their places to the last folder and the order. */
        var there = a != Do.LAST && a != Do.SORT; private val named = a == Do.LAST
        init { contentDescription = a.says; isClickable = true; isFocusable = true; if (spoken) tag = "act2"; setOnClickListener { tick(); calls.did(a) } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val on = isEnabled; val k = maxOf(lean, if (isPressed) .8f else 0f); val gold = lit || spoken; val ink = withAlpha(if (red) Tint.red else if (gold) Tint.champ else Tint.ink, if (on) 1f else .34f); val y = h / 2 - (if (spoken || named) 9 else 0) * d - (if (named) 2 else 7) * d * k; val s = 26 * d * (1 + .20f * k)
            if (lit) { z.fresh(); z.shader = RadialGradient(w / 2, y, 26 * d, withAlpha(Tint.champ, .26f), 0, Shader.TileMode.CLAMP); c.drawCircle(w / 2, y, 26 * d, z) }
            if (half >= 0) { z.fresh(); z.color = withAlpha(ink, .85f); val u = s / 24; val x = w / 2 + (if (half == 0) -7f else 1.6f) * u; c.drawRoundRect(x, y - 5 * u, x + 5.4f * u, y + 5 * u, 1.5f * u, 1.5f * u, z) }
            Ico.draw(c, a.icon, w / 2, y, s, ink, z)
            val show = if (spoken || named) 1f else k; if (show > .05f) { val t = context.whole(word, 13f, w - 2 * d, if (red) Tint.red else if (spoken) Tint.ink else if (named && k < .3f) Tint.mute else Tint.champ, 500, least = if (named) 12f else 10f); val word = if (named) android.text.TextUtils.ellipsize(word, t, w - 2 * d, android.text.TextUtils.TruncateAt.END).toString() else word; t.alpha = ((if (on) 1f else .34f) * show * 255).toInt(); c.drawText(word, (w - t.measureText(word)) / 2, h - 9 * d - t.descent(), t); t.alpha = 255 }
            if (isFocused) { z.fresh(); z.style = Paint.Style.STROKE; z.strokeWidth = 2 * d; z.color = Tint.champ; c.drawRoundRect(2 * d, 6 * d, w - 2 * d, h - 6 * d, 16 * d, 16 * d, z) }
        }
    }
    private val rest = listOf(Do.HOME, Do.LAST, Do.SORT, Do.FIND, Do.OTHER, Do.CHOOSE, Do.KEPT, Do.NEW).map { Key(it, false) }
    private var acts: List<Key> = emptyList()
    /** The upper line, while something is chosen or in hand. */
    private val count = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; visibility = GONE }
    private val big = ctx.text("", 17f, Kit.INK, 500).apply { isSingleLine = true }; 
    /** What they weigh: there where there's room to say it whole. */
    private val say = object : View(ctx) { var text = ""; override fun onDraw(c: Canvas) { val t = context.ink(context.sp(15f), Tint.mute); if (t.measureText(text) <= width - 8 * d) c.drawText(text, 8 * d, height / 2f - (t.ascent() + t.descent()) / 2, t) } }
    private val disc = object : View(ctx) { val z = Paint(); init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }; override fun onDraw(c: Canvas) { val m = width / 2f; z.fresh(); z.shader = LinearGradient(0f, 0f, 0f, 2 * m, 0xFF2F7A55.toInt(), 0xFF123B29.toInt(), Shader.TileMode.CLAMP); c.drawCircle(m, m, m, z); z.fresh(); z.style = Paint.Style.STROKE; z.strokeWidth = 1.3f * d; z.color = 0xFF9FD6B0.toInt(); c.drawCircle(m, m, m - d, z); Ico.draw(c, Ico.TICK, m, m, 20 * d, -1, z) } }
    /** The name being given. */
    val field = EditText(ctx).apply { background = null; isSingleLine = true; textSize = 17f; typeface = Kit.sans(ctx, 400); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI; setPadding(ctx.px(18), 0, 0, 0); contentDescription = "New name"
        addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun afterTextChanged(s: android.text.Editable?) { if (mode == Mode.NAME && !quiet) calls.named(s.toString()) } }); setOnEditorActionListener { _, _, _ -> calls.did(Do.PREVIEW); true } }
    private var quiet = false
    private val naming = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; visibility = GONE; setPadding(ctx.px(8), 0, ctx.px(8), 0) }
    private val well = object : LinearLayout(ctx) { val z = Paint(); init { gravity = Gravity.CENTER_VERTICAL; setWillNotDraw(false) }; override fun onDraw(c: Canvas) { r.set(0f, 0f, width.toFloat(), height.toFloat()); glass(c, r, height / 2f, z, d, Tint.ground) } }

    /** Making room: how much is chosen, in the leaf's green, and what can be done with it. */
    private val going = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; visibility = GONE; setPadding(ctx.px(8), 0, ctx.px(8), 0) }; private var gone = ""
    private val much = object : View(ctx) { var a = ""; var b = ""; override fun onDraw(c: Canvas) { val s = context.whole(b, 14f, width - 4 * d, Tint.mute); if (a.isEmpty()) { c.drawText(b, 0f, height / 2f - (s.ascent() + s.descent()) / 2, s); return }; val t = context.whole(a, 25f, width - 4 * d, Tint.lime, display = true, least = 18f); val all = t.descent() - t.ascent() * .8f + s.descent() - s.ascent(); var y = (height - all) / 2 - t.ascent() * .8f; c.drawText(a, 0f, y, t); y += t.descent() - s.ascent(); c.drawText(b, 0f, y, s) } }
    /** [no]: a way to choose none, at the start; [ends]: what can be done, the last of them in foil. */
    fun making(a: String, b: String, no: Boolean, ends: List<Do>) {
        much.a = a; much.b = b; much.contentDescription = if (a.isEmpty()) b else "$a, $b"; much.invalidate(); val small = width > 0 && width < 350 * d; val k = "$no|$ends|$small|$foiled"
        if (k != gone) { gone = k; going.removeAllViews(); if (no) going.addView(Knob(context, Ico.CLOSE, Do.UNPICK.says, false) { calls.did(Do.UNPICK) }, LinearLayout.LayoutParams(context.px(48), context.px(50))); going.addView(much, LinearLayout.LayoutParams(0, context.px(60), 1f).apply { marginStart = context.px(if (no) 4 else 14) })
            ends.forEach { e -> val foil = e == Do.CLEAR || e == Do.FREE; going.addView(Pill(context, if (small && e == Do.CLEAR) "Bin" else if (small && e == Do.FREE) "Free it" else e.word, null, if (foil) Pill.How.FOIL else Pill.How.PLAIN, 50) { calls.did(e) }.apply { contentDescription = e.says }, LinearLayout.LayoutParams(-2, -2)) } }; go(Mode.ROOM)
    }
    private val foiled get() = Kit.dark

    init {
        setWillNotDraw(false); clipChildren = false; isClickable = true; isMotionEventSplittingEnabled = false; elevation = 14 * d; outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 33 * d); o.alpha = 0f } }; count.clipChildren = false; naming.clipChildren = false; rest.forEach(::addView); addView(count); well.addView(field, LinearLayout.LayoutParams(0, -1, 1f)); well.addView(Knob(ctx, Ico.CLOSE, "Cancel the new name", false) { calls.did(Do.CANCEL) }, LinearLayout.LayoutParams(ctx.px(48), ctx.px(48))); naming.addView(well, LinearLayout.LayoutParams(0, ctx.px(50), 1f)); addView(naming); going.clipChildren = false; addView(going); rest.forEach { if (!it.there) it.visibility = GONE }
    }

    fun dress() { listOf(big, field).forEach { it.setTextColor(Tint.ink) }; say.invalidate(); field.setHintTextColor(Tint.mute); field.highlightColor = withAlpha(Tint.champ, .4f); (rest + acts).forEach { it.invalidate() }; well.invalidate(); much.invalidate(); for (i in 0 until going.childCount) going.getChildAt(i).invalidate(); invalidate() }
    /** What's lit at rest, and what the third key is for: the other panel on the cover, both panels on the main screen. */
    fun tell(here: Do?, wide: Boolean, split: Boolean, side: Int, free: Boolean, rail: Boolean, lone: Boolean, last: String?, sort: Boolean) {
        // [lone]: on the turned cover Home has no search of its own, so the dock keeps it
        var moved = false; rest.forEach { k -> val on = when (k.a) { Do.HOME -> !rail; Do.FIND -> !rail || lone; Do.LAST -> last != null; Do.SORT -> sort; else -> true }; if (k.a == Do.LAST && last != null) { k.word = last; k.contentDescription = "Back to $last" }; if (k.there != on) { k.there = on; moved = true; k.animate().cancel(); k.alpha = 1f; k.translationY = 0f; k.visibility = if (on && (mode == Mode.REST || mode == Mode.HOLD)) VISIBLE else GONE } }; if (moved) requestLayout()
        rest.forEach { k -> k.lit = k.a == here || k.a == Do.OTHER && wide && split; if (k.a == Do.OTHER) { k.half = if (wide) (if (split) 2 else 0) else side; if (k.half == 2) k.half = -1; k.word = if (wide) (if (split) "One panel" else "Two panels") else "Panel ${2 - side}"; k.contentDescription = if (wide) (if (split) "One panel" else "Two panels") else "The other panel" }; if (k.a == Do.CHOOSE) k.isEnabled = free; k.invalidate() }
    }

    private fun line(first: View?, words: String, more: String, vararg ends: Pair<Do, Boolean>) {
        count.removeAllViews(); count.setPadding(context.px(16), context.px(6), context.px(8), 0); if (first != null) count.addView(first, LinearLayout.LayoutParams(context.px(34), context.px(34)).apply { marginEnd = context.px(12) })
        big.text = words; say.text = more; say.invalidate(); big.contentDescription = if (more.isEmpty()) words else "$words, $more"; say.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; count.addView(big); count.addView(say, LinearLayout.LayoutParams(0, context.px(48), 1f))
        ends.forEach { (a, foil) -> count.addView(Pill(context, a.word, null, if (foil) Pill.How.FOIL else Pill.How.PLAIN, 48) { calls.did(a) }.apply { contentDescription = a.word }) }
    }
    /** Something is chosen, or about to be. */
    fun choosing(words: String, more: String, keys: List<Do>, able: (Do) -> Boolean, all: Boolean) {
        if (acts.map { it.a } != keys) { acts.forEach { removeView(it) }; acts = keys.map { Key(it, true).apply { red = it == Do.BIN || it == Do.GONE } }; acts.forEach(::addView) }
        acts.forEach { it.isEnabled = able(it.a); it.invalidate() }; line(disc, words, more, Do.ALL to false, Do.DONE to false); (count.getChildAt(3) as? Pill)?.let { it.words = if (all) "None" else "All" }; go(Mode.CHOOSE)
    }
    /** Files in hand, on the way to where they'll be put. */
    fun holding(words: String, more: String, here: Boolean) { if (here) { line(null, words, more, Do.CANCEL to false, Do.PUT to true); (count.getChildAt(count.childCount - 1) as? Pill)?.glow = true } else line(null, words, more, Do.CANCEL to false); go(Mode.HOLD) }
    fun naming(text: String, hint: String, many: Boolean) { while (naming.childCount > 1) naming.removeViewAt(1); naming.addView(Pill(context, if (many) "Preview" else "Save", null, Pill.How.FOIL, 50) { calls.did(Do.PREVIEW) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.px(8) }); field.hint = hint; quiet = true; field.setText(text); field.setSelection(0, text.length); quiet = false; go(Mode.NAME) }
    fun resting() = go(Mode.REST)

    private fun go(m: Mode) {
        val was = mode; mode = m; val to = if (m == Mode.CHOOSE || m == Mode.HOLD) 1f else 0f
        if (was != m || acts.any { it.visibility != VISIBLE } && m == Mode.CHOOSE) {
            fun see(v: View, on: Boolean) { v.animate().cancel(); if (on) { if (v.visibility != VISIBLE) { v.visibility = VISIBLE; if (still) v.alpha = 1f else { v.alpha = 0f; v.translationY = 12 * d } }; if (!still) v.animate().alpha(1f).translationY(0f).setDuration(200).start() } else if (v.visibility == VISIBLE) { v.visibility = GONE; v.alpha = 1f; v.translationY = 0f } }
            rest.forEach { see(it, it.there && (m == Mode.REST || m == Mode.HOLD)) }; see(going, m == Mode.ROOM); acts.forEach { see(it, m == Mode.CHOOSE) }; see(count, to == 1f); see(naming, m == Mode.NAME)
        }
        anim?.cancel(); if (still || width == 0) { grown = to; requestLayout() } else if (grown != to) anim = android.animation.ValueAnimator.ofFloat(grown, to).setDuration(Kit.GLIDE).apply { interpolator = Kit.ease; addUpdateListener { grown = it.animatedValue as Float; requestLayout() }; start() } else requestLayout()
    }
    /** How high it will be once it has settled, so what's behind it can make room at once. */
    val room get() = if (mode == Mode.CHOOSE || mode == Mode.HOLD) deep else slim

    // Something is being carried: the whole bar is the bin's own mouth
    var called = false; set(v) { if (field != v) { field = v; (rest + acts + listOf(count, naming, going)).forEach { it.animate().alpha(if (v) 0f else 1f).setDuration(if (still) 0 else 140).start() }; invalidate() } }
    var offered = false; set(v) { if (field != v) { field = v; if (v) tick(); invalidate() } }

    /** The keys stand clear of the curve at either end, as far as each can still be 48 dp wide. */
    private fun pad(w: Int) = ((w - maxOf(rest.count { it.there } * context.px(48) + (if (rest.any { it.there && it.a == Do.LAST }) context.px(42) else 0), acts.size * context.px(48))) / 2).coerceIn(context.px(4), context.px(11))
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); setMeasuredDimension(w, (slim + (deep - slim) * grown).toInt()); fun View.at(a: Int, b: Int) = measure(MeasureSpec.makeMeasureSpec(a, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY))
        val n = rest.count { it.there }; val inner = w - 2 * pad(w); val named = rest.any { it.there && it.a == Do.LAST }; val k = if (named && inner / (n + .35) >= context.px(48)) 1.35 else 1.0; val one = inner / (n + if (named) k - 1 else 0.0); rest.forEach { it.at(if (it.there) (one * if (it.a == Do.LAST) k else 1.0).toInt() else 0, slim) }; if (acts.isNotEmpty()) acts.forEach { it.at(inner / acts.size, slim) }; count.at(w, deep - slim); naming.at(w, slim); going.at(w, slim)
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, rr: Int, b: Int) {
        val h = b - t; val x0 = pad(rr - l); fun row(k: List<Key>) { var x = x0; k.forEach { v -> v.layout(x, h - slim, x + v.measuredWidth, h); x += v.measuredWidth } }
        row(rest); row(acts); count.layout(0, 0, rr - l, count.measuredHeight); naming.layout(0, h - slim, rr - l, h); going.layout(0, h - slim, rr - l, h)
    }

    private var tx = 0f; private var live = 0f; private var from: Key? = null; private var over: Key? = null; private var touching = false; private var y0 = 0f
    private val row get() = if (mode == Mode.CHOOSE) acts else rest.filter { it.there }; private val slides get() = mode != Mode.NAME && mode != Mode.ROOM
    override fun onInterceptTouchEvent(e: MotionEvent) = e.actionMasked == MotionEvent.ACTION_DOWN && slides && !called && e.y >= height - slim
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (called) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (slides && e.y >= height - slim) { parent?.requestDisallowInterceptTouchEvent(true); touching = true; y0 = e.y; from = under(e.x); over = from; lean(e.x, 1f) }
            MotionEvent.ACTION_MOVE -> if (touching) { if (e.y < -60 * d) { touching = false; lean(tx, 0f) } else { val k = under(e.x); if (k !== over) { over = k; tick() }; lean(e.x, 1f) } }
            // Lifted over another than the one first touched, it's the one under the finger that's meant
            MotionEvent.ACTION_UP -> if (touching) { touching = false; val k = under(e.x); lean(tx, 0f); if (k != null && k.isEnabled) k.performClick() }
            MotionEvent.ACTION_CANCEL -> { touching = false; lean(tx, 0f) }
        }
        return true
    }
    private fun under(x: Float) = row.firstOrNull { x >= it.left && x < it.right }
    private var ebb: android.animation.ValueAnimator? = null
    private fun lean(x: Float, to: Float) { tx = x; ebb?.cancel(); if (to > 0 || still) set(to) else ebb = android.animation.ValueAnimator.ofFloat(live, 0f).setDuration(180).apply { addUpdateListener { set(it.animatedValue as Float) }; start() } }
    private fun set(k: Float) { live = k; for (v in row) { val u = (tx - (v.left + v.width / 2f)) / (54 * d); val a = k * exp(-u * u); if (abs(a - v.lean) > .004f) { v.lean = a; v.invalidate() } }; invalidate() }

    /** How far the page goes on, either side: there the dock draws out into the line of light it is a swelling of. */
    private var near = 0f; private var far = 0f
    fun reach(a: Int, b: Int) { val x = minOf(a + 8 * d, 74 * d); val y = minOf(b + 8 * d, 74 * d); if (x != near || y != far) { near = x; far = y; cast = ""; invalidate() } }
    private val body = Path(); private var cast = ""
    /** Its outline: a swell, as the leaf is, that eases at either end into the line it came from; risen a little under the thumb. Grown, its upper corners fill out to hold the line of words. */
    private fun body(w: Float, h: Float): Path {
        val k = "$w|$h|$live|${if (live > 0) tx else 0f}|$near|$far"; if (k == cast) return body; cast = k; body.rewind(); val q = 38 * d; val cy = h - slim / 2f; val g = ((h - slim) / maxOf(1f, (deep - slim).toFloat())).coerceIn(0f, 1f); fun mix(a: Float, b: Float) = a + (b - a) * g
        // One S from the top edge to the point, halved, so that grown the two halves can become a corner and a side
        fun s(x: Float, y: Float) = x to y
        fun half(a: Pair<Float, Float>, b: Pair<Float, Float>) = (a.first + b.first) / 2 to (a.second + b.second) / 2
        class End(far: Float) { val a = s(-q, 0f); val b = s(-3 * d, 0f); val c = s(-2 * d + far * .05f, cy); val e = s(far, cy); val ab = half(a, b); val bc = half(b, c); val ce = half(c, e); val abc = half(ab, bc); val bce = half(bc, ce); val m = half(abc, bce) }
        val r = End(far); val l = End(near); val u = 33 * d
        body.moveTo(q, 0f); var x = q; while (x < w - q) { val z = (x - tx) / (40 * d); body.lineTo(x, -5.5f * d * live * exp(-z * z) * minOf(1f, minOf(x - q, w - q - x) / (26 * d))); x += 4 * d }; body.lineTo(w - q, 0f)
        r.run { body.cubicTo(w + mix(ab.first, -u * .5f), mix(ab.second, 0f), w + mix(abc.first, 0f), mix(abc.second, u * .5f), w + mix(m.first, 0f), mix(m.second, u)); body.cubicTo(w + mix(bce.first, 0f), mix(bce.second, cy - 8 * d), w + mix(ce.first, 5 * d), mix(ce.second, cy), w + e.first, cy)
            body.cubicTo(w + c.first, cy, w + b.first, h, w - q, h) }
        body.lineTo(q, h); l.run { body.cubicTo(-b.first, h, -c.first, cy, -e.first, cy)
            body.cubicTo(-mix(ce.first, 5 * d), mix(ce.second, cy), -mix(bce.first, 0f), mix(bce.second, cy - 8 * d), -mix(m.first, 0f), mix(m.second, u)); body.cubicTo(-mix(abc.first, 0f), mix(abc.second, u * .5f), -mix(ab.first, -u * .5f), mix(ab.second, 0f), q, 0f) }
        body.close(); return body
    }
    private fun rim(w: Float, colour: Int? = null, fat: Float = 1.3f) {
        val n = Kit.dark; val g = colour ?: if (n) 0xFFA9DCB4.toInt() else 0xFF4F7A5A.toInt(); val s = colour ?: if (n) 0xFFF6DEA6.toInt() else 0xFF8A6A34.toInt(); val a = -near; val all = w + near + far
        // Its light gathers where he is: over the page that's lit, or under the thumb
        val on = rest.firstOrNull { it.lit && it.there && it.visibility == VISIBLE }; val home = if (on != null) on.left + on.width / 2f else w / 2; val at = ((home + (tx - home) * live - a) / all).coerceIn(.12f, .88f); val calm = if (on == null && live < .1f) .62f else .95f
        p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = fat * d; p.strokeJoin = Paint.Join.ROUND
        p.shader = LinearGradient(a, 0f, a + all, 0f, intArrayOf(withAlpha(g, 0f), withAlpha(g, if (n) .55f else .6f), withAlpha(s, calm), withAlpha(g, if (n) .55f else .6f), withAlpha(g, 0f)), floatArrayOf(0f, at * .45f, at, 1 - (1 - at) * .45f, 1f), Shader.TileMode.CLAMP); p.setShadowLayer((if (n) 7 else 3) * d, 0f, 0f, withAlpha(s, if (n) .5f else .25f))
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val f = body(w, h); p.fresh(); p.color = Tint.glass; p.setShadowLayer(12 * d, 0f, 5 * d, if (Kit.dark) 0x99000000.toInt() else 0x55000000); c.drawPath(f, p); p.clearShadowLayer()
        if (live > .01f && !called) { c.save(); c.clipPath(f); p.fresh(); p.shader = RadialGradient(tx, h, 74 * d, withAlpha(Tint.champ, .38f * live), 0, Shader.TileMode.CLAMP); c.drawRect(-near, -8 * d, w + far, h, p); c.restore() }
        if (called && offered) { p.fresh(); p.color = withAlpha(Tint.red, .20f); c.drawPath(f, p) }
        if (called) rim(w, withAlpha(Tint.red, 1f), if (offered) 2f else 1.3f) else if (mode == Mode.ROOM) rim(w, Tint.lime) else rim(w); c.drawPath(f, p)
        // Under what's lit the rim itself is gold, along its own curve
        if (!called && (mode == Mode.REST || mode == Mode.HOLD)) rest.forEach { k -> if (k.lit && k.there && k.visibility == VISIBLE) { val x = k.left + k.width / 2f; val e = 27 * d; c.save(); c.clipRect(x - e, h - slim / 2f, x + e, h + 12 * d); p.fresh(); p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.shader = LinearGradient(x - e, 0f, x + e, 0f, intArrayOf(withAlpha(Tint.champ, 0f), Tint.champ, Tint.champ, withAlpha(Tint.champ, 0f)), floatArrayOf(0f, .25f, .75f, 1f), Shader.TileMode.CLAMP); p.setShadowLayer(7 * d, 0f, 0f, withAlpha(Tint.champ, .6f)); c.drawPath(f, p); c.restore() } }
        if (called) { val s = if (offered) "Let go for the bin" else "Bin"; val t = context.whole(s, 16.5f, w - 80 * d, Tint.ink, 500); val tw = t.measureText(s) + 34 * d; val x = (w - tw) / 2; Ico.draw(c, Ico.BIN, x + 12 * d, h / 2, 26 * d, Tint.red, p); c.drawText(s, x + 34 * d, h / 2 - (t.ascent() + t.descent()) / 2, t) }
    }
}

/** The main screen's rail: where he can go, and the bin. On the turned cover, a shorter one. */
class Side(ctx: Context, private val calls: Calls) : ViewGroup(ctx) {
    interface Calls { fun go(to: String); fun settings(); fun empty() }
    private val d = resources.displayMetrics.density; private val p = Paint(); private val r = RectF(); private var low = false; private var here = ""; private var safe = android.graphics.Rect()
    private inner class Line(val to: String, val icon: Ico, val word: String) : View(context) {
        val z = Paint(); init { contentDescription = word; isClickable = true; isFocusable = true; setOnClickListener { tick(); if (to.isEmpty()) calls.settings() else calls.go(to) } }
        override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
        override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val on = here == to; isSelected = on; r.set(d, d, w - d, h - d); if (to == Sets.ROOM && !on && Phone.tight) { z.fresh(); z.shader = RadialGradient(26 * d, h / 2, w * .62f, withAlpha(Tint.champ, .30f), 0, Shader.TileMode.CLAMP); c.drawRoundRect(r, h / 2, h / 2, z) }; if (on || isPressed) { z.fresh(); z.shader = LinearGradient(0f, 0f, w, 0f, withAlpha(Tint.champ, if (on) .34f else .16f), withAlpha(Tint.champ, .07f), Shader.TileMode.CLAMP); if (on) z.setShadowLayer(12 * d, 0f, 0f, withAlpha(Tint.champ, .22f)); c.drawRoundRect(r, h / 2, h / 2, z) }
            if (on || isFocused) { z.fresh(); z.style = Paint.Style.STROKE; z.strokeWidth = (if (isFocused) 2f else 1f) * d; z.color = withAlpha(Tint.champ, .6f); c.drawRoundRect(r, h / 2, h / 2, z) }
            Ico.draw(c, icon, 26 * d, h / 2, 24 * d, Tint.ink, z); val t = context.whole(word, 16f, w - 66 * d, Tint.ink); val g = if (to == Sets.ROOM && Phone.easy > 0 && h >= context.sp(37f) + 6 * d) "+${Words.size(Phone.easy)}" else ""
            if (g.isEmpty()) { stateDescription = null; c.drawText(word, 50 * d, h / 2 - (t.ascent() + t.descent()) / 2, t) } else { stateDescription = "${g.drop(1)} easy to let go"; val u = context.whole(g, 13f, w - 66 * d, Tint.lime, 500); val all = t.descent() - t.ascent() + u.descent() - u.ascent(); val y = (h - all) / 2 - t.ascent(); c.drawText(word, 50 * d, y, t); c.drawText(g, 50 * d, y + t.descent() - u.ascent(), u) }
        }
    }
    private val lines = listOf(Line(Pane.START, Ico.HOME, "Home"), Line(Sets.RECENT, Ico.CLOCK, "Recent"), Line(Reader.HOME.path, Ico.FOLDER, "Folders"), Line(Sets.ROOM, Ico.SPARK, "Make room"))
    private val bin = Line(Pane.BIN, Ico.BIN, "Bin"); private val gear = Line("", Ico.GEAR, "Settings")
    private val name = ctx.text("Schedario", 23f, Kit.INK, displayFace = true).apply { isSingleLine = true; gravity = Gravity.CENTER; includeFontPadding = false }
    val glass = Basin(ctx) { calls.go(Pane.BIN) }
    private val empty = Pill(ctx, "Empty", null, Pill.How.FOIL, 48) { calls.empty() }

    init { clipChildren = false; (listOf(name) + lines + listOf(bin, glass, empty, gear)).forEach { addView(it) } }
    fun shape(short: Boolean, edge: android.graphics.Rect) { if (low != short || safe != edge) { low = short; safe = android.graphics.Rect(edge); requestLayout() } }
    fun dress() { name.setTextColor(Tint.ink); (lines + listOf(bin, gear, glass, empty)).forEach { it.invalidate() }; tell(here) }
    fun tell(at: String) { val to = if (at.startsWith(Sets.CLEAR) || at == Sets.COPIES) Sets.ROOM else if (at.startsWith(Reader.HOME.path)) Reader.HOME.path else at; here = to; (lines + bin).forEach { it.invalidate() }; val e = if (Phone.binned.isEmpty() || low) GONE else VISIBLE; if (empty.visibility != e) { empty.visibility = e; requestLayout() }; glass.tell() }
    private fun View.see(on: Boolean) { val v = if (on) VISIBLE else GONE; if (visibility != v) visibility = v }
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs); setMeasuredDimension(w, h); val inn = w - safe.left - context.px(14); fun View.at(a: Int, b: Int) = measure(MeasureSpec.makeMeasureSpec(a, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY))
        bin.see(low); name.textSize = if (low) 21f else 23f; name.at(inn, (context.sp(26f) * 1.1f).toInt()); (lines + listOf(bin, gear)).forEach { it.at(inn, context.px(if (low) 48 else 52)) }
        empty.measure(MeasureSpec.makeMeasureSpec(inn, MeasureSpec.AT_MOST), 0); val left = h - safe.top - safe.bottom - context.px(26 + 28 + 4 * 54 + 52 + 20) - name.measuredHeight; val g = minOf(context.px(116), inn); val whole = left > g + context.px(50) + context.px(62); glass.see(!low && whole); bin.see(low || !whole); if (!whole) empty.visibility = GONE; glass.measure(MeasureSpec.makeMeasureSpec(inn, MeasureSpec.EXACTLY), 0)
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, rr: Int, b: Int) {
        val x = safe.left + context.px(14); val inn = measuredWidth - x; fun View.put(px: Int, py: Int) = layout(px, py, px + measuredWidth, py + measuredHeight)
        var y = safe.top + context.px(if (low) 10 else 22)
        name.put(x - context.px(5), y); y += name.measuredHeight + context.px(if (low) 4 else 26); lines.forEach { it.put(x, y); y += it.measuredHeight + context.px(if (low) 0 else 2) }; if (bin.visibility == VISIBLE) bin.put(x, y)
        var z = b - t - safe.bottom - context.px(if (low) 6 else 18); gear.put(x, z - gear.measuredHeight); z -= gear.measuredHeight + context.px(8); if (empty.visibility == VISIBLE) { empty.put(x + (inn - empty.measuredWidth) / 2 - context.px(5), z - empty.measuredHeight); z -= empty.measuredHeight + context.px(6) }; if (glass.visibility == VISIBLE) glass.put(x - context.px(5), z - glass.measuredHeight)
    }
    fun overBin(x: Float, y: Float): Boolean { val v = if (glass.visibility == VISIBLE) glass else bin; return x >= 0 && x < width && y >= v.top - 10 * d && y < v.bottom + 10 * d }
}

/** The bin and what it holds, on its own. It sinks as things come to lie in it, and springs back when they're gone. */
class Basin(c: Context, private val small: Boolean = false, tap: () -> Unit) : View(c) {
    private val d = resources.displayMetrics.density; private val p = Paint(); private var inks: List<Int> = emptyList(); private var sag = -1f; private var to = 0f; private var anim: android.animation.ValueAnimator? = null
    /** Something is held over it: it gives a little, before it's let go. */
    var offered = false; set(v) { if (field != v) { field = v; if (v) tick(); settle() } }
    init { isClickable = !small; isFocusable = !small; if (small) importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO else setOnClickListener { tick(); tap() } }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    /** Where the basin is, in the view; dust rises from it. */
    private val box get() = width.toFloat().let { w -> val g = minOf(w, 116 * d); RectF((w - g) / 2, -g * TRIM, (w + g) / 2, g * (1 - TRIM)) }
    private val under get() = Phone.binned.let { if (it.isEmpty()) "Empty" else "${Words.size(Phone.binSize)}, ${Words.count(it.size, "item")}" }
    fun tell() {
        val by = HashMap<Int, Long>(); Phone.binned.forEach { val k = Hollow.ink(if (it.file.isDirectory) Kind.FOLDER else Kind.of(it.file.name)); by[k] = (by[k] ?: 0L) + maxOf(1L, Phone.binWeights[it.id] ?: 0L) }
        // Emptied, it keeps its colours while it rises, so they drain rather than vanish
        if (by.isNotEmpty()) inks = by.entries.sortedBy { it.value }.takeLast(4).map { it.key }; val n = Phone.binSize; to = if (by.isEmpty()) 0f else Hollow.depth((n.toDouble() / maxOf(1L, n + Phone.free())).toFloat()); if (!small) contentDescription = "Recycle Bin, $under"; settle()
    }
    private companion object { /** The square it's drawn in has room to spare above and below. */ const val TRIM = .10f }
    private fun settle() {
        val go = if (offered) minOf(1f, to + .16f) else to; if (sag < 0f || still || !isShown) { anim?.cancel(); sag = go; invalidate(); return }; if (abs(go - sag) < .002f) { invalidate(); return }
        val from = sag; anim?.cancel(); anim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(if (offered) 240 else 760).apply { interpolator = android.view.animation.OvershootInterpolator(if (offered) 0f else 1.5f); addUpdateListener { sag = (from + (go - from) * (it.animatedValue as Float)).coerceIn(0f, 1.06f); invalidate() }; start() }
    }
    /** What lies in it now, as pieces to be blown to dust, in the view's own measure. */
    fun pieces(): List<Pair<android.graphics.Bitmap, RectF>> = if (Phone.binned.isEmpty() && to <= 0f) emptyList() else box.let { b -> Hollow.slices(b.width() / d, maxOf(0f, sag), inks, !small).map { (i, r) -> i to RectF(b.left + r.left * d, b.top + r.top * d, b.left + r.right * d, b.top + r.bottom * d) } }
    override fun onMeasure(w: Int, h: Int) { val a = MeasureSpec.getSize(w); setMeasuredDimension(a, if (small) a else (minOf(a.toFloat(), 116 * d) * (1 - TRIM * 1.6f) + context.sp(20f) * 1.1f + context.sp(13.5f) * 1.5f + 4 * d).toInt()) }
    override fun onDraw(c: Canvas) {
        val q = if (small) RectF(0f, 0f, width.toFloat(), width.toFloat()) else box
        if (isPressed || isFocused) { p.fresh(); p.shader = RadialGradient(q.centerX(), q.centerY(), q.width() * .6f, withAlpha(Tint.champ, .34f), 0, Shader.TileMode.CLAMP); c.drawCircle(q.centerX(), q.centerY(), q.width() * .6f, p) }
        c.save(); c.translate(q.left, q.top); c.scale(d, d); Hollow.draw(c, q.width() / d, maxOf(0f, sag), inks, Kit.dark, !small, offered); c.restore(); if (small) return
        val a = context.whole("Recycle Bin", 20f, width - 4 * d, Tint.ink, display = true); var y = q.bottom - q.width() * TRIM * .6f - a.ascent(); c.drawText("Recycle Bin", (width - a.measureText("Recycle Bin")) / 2, y, a); val t = context.whole(under, 13.5f, width - 4 * d, Tint.mute); y += a.descent() - t.ascent() + 2 * d; c.drawText(under, (width - t.measureText(under)) / 2, y, t)
    }
}
