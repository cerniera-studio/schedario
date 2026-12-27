package com.cerniera.schedario

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.cerniera.kit.Card
import com.cerniera.kit.Crash
import com.cerniera.kit.Fold
import com.cerniera.kit.Kit
import com.cerniera.kit.Row
import com.cerniera.kit.Segmented
import com.cerniera.kit.SettingsOrder
import com.cerniera.kit.Sheet
import com.cerniera.kit.Tier
import com.cerniera.kit.Toggle
import com.cerniera.kit.endValue
import com.cerniera.kit.eyebrow
import com.cerniera.kit.field
import com.cerniera.kit.primary
import com.cerniera.kit.px
import com.cerniera.kit.rounded
import com.cerniera.kit.text
import java.io.File
import java.util.concurrent.Executors

class SchedarioApp : Application() {
    override fun onCreate() { super.onCreate(); Kit.deepDay = true; Crash.install(this, "Schedario") }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_BACKGROUND) { Reader.quieten() } }
}

/**
 * Schedario, the studio's file explorer (Mechack, 26 to 27 Dec 2026), in place of Solid Explorer.
 *
 * Every folder is a line hung from the crease: how far it sags is what it holds, how far it is alight is how
 * lately it changed (Catena). Two panels, each with its own order for each folder, and a swipe between them on
 * the cover. Files stay on the phone: the app has no internet permission. Every move, copy and bin goes
 * through [Hands] and can be undone.
 */
class MainActivity : Activity(), Pane.Host, Panes.Calls, Viewer.Calls {
    private val prefs by lazy { getSharedPreferences("schedario", MODE_PRIVATE) }
    private val looked by lazy { getSharedPreferences("looks", MODE_PRIVATE) }
    private val looks by lazy { Looks(Reader.HOME.path) { looked.getString(it, null) } }
    private val binAt get() = File(Reader.HOME, ".Schedario/bin")
    private val hands by lazy { Hands(binAt) }

    private lateinit var host: FrameLayout
    private var panes: Panes? = null
    private var viewer: Viewer? = null; private var viewedIn: Pane? = null
    private var sheet: Sheet? = null
    private var asked = false

    override val hidden get() = prefs.getBoolean("hidden", false)
    private var chosen: Set<String> = emptySet()
    /** Choosing belongs to one panel, so the other is still free to be walked to where things are going. */
    private var chosenIn: Pane? = null; private var chosenAt = ""
    private var ground: String get() = prefs.getString("ground", "") ?: ""; set(v) { prefs.edit().putString("ground", v).apply() }
    override val front: Front get() = Front.of(prefs.getString("front", null)) ?: if (Kit.dark) Front.VISCONTI else Front.AVORIO

    private val allowed get() = Environment.isExternalStorageManager()

    // ---- Coming and going -------------------------------------------------------------------------

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Crash.show(this, "Schedario")) return
        window.setDecorFitsSystemWindows(false)
        host = FrameLayout(this); setContentView(host)
        light(); build()
        if (!BuildConfig.DEBUG) return
        opened(intent)
    }
    override fun onDestroy() { walking = false; super.onDestroy() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); if (BuildConfig.DEBUG) opened(i) }

    override fun onResume() {
        super.onResume()
        if (!::host.isInitialized) return
        if (allowed != (panes != null)) build() else if (!asked && panes != null) { panes?.panes?.forEach { it.wake() }; Phone.read() }
        asked = false
    }
    override fun onPause() {
        super.onPause(); viewer?.pause()
        panes?.let { p -> prefs.edit().putString("left", p.left.path).putString("right", p.right.path).putInt("now", p.now).apply(); p.panes.forEach { it.rest() } }
    }

    /** Folding, turning and resizing are laid out in place; only a change of light builds the page again. */
    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (!::host.isInitialized) return
        val was = Kit.dark; light()
        if (was != Kit.dark || c.fontScale != scale) rebuild() else host.requestLayout()
    }
    private var scale = 0f

    private fun light() {
        scale = resources.configuration.fontScale
        when (ground) { "day" -> Kit.dark = false; "night" -> Kit.dark = true; else -> Kit.follow(this) }
        host.setBackgroundColor(Kit.GROUND)
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (Kit.dark || viewer != null) 0 else bars, bars)
    }

    private fun rebuild() { val v = viewer; panes?.let { p -> prefs.edit().putString("left", p.left.path).putString("right", p.right.path).putInt("now", p.now).apply(); p.panes.forEach { it.rest() } }; build(); if (v != null) { host.removeView(v); host.addView(v) } }

    private fun build() {
        panes?.let { host.removeView(it) }; panes = null; host.findViewWithTag<View>("ask")?.let { host.removeView(it) }
        note = null
        if (!allowed) { host.addView(ask(), 0, FrameLayout.LayoutParams(-1, -1)); host.requestApplyInsets(); return }
        val p = Panes(this, this, this); panes = p
        p.said = { say(it) }; p.split = prefs.getBoolean("split", false)
        host.addView(p, 0, FrameLayout.LayoutParams(-1, -1))
        fun kept(k: String, or: File) = prefs.getString(k, null)?.let(::File)?.takeIf { it.isDirectory } ?: or
        p.panes.forEach { it.wake() }; p.left.go(kept("left", Reader.HOME).path, false); p.right.go(kept("right", Reader.HOME).path, false)
        if (prefs.getInt("now", 1) == 0) p.settle(0)
        p.requestApplyInsets(); bars(); backs()
        Phone.start(this, hands, binAt); Phone.heard = { panes?.panes?.forEach { it.heard() }; record() }; Phone.read()
        // Halves of any copy the phone cut short last time; the originals still stand
        working.execute { p.panes.map { File(it.path) }.distinct().forEach(hands::tidy) }
    }

    /** The first open: what is needed, why, and what is never done with it. */
    private fun ask(): View {
        val wide = resources.configuration.let { it.screenWidthDp >= 600 && it.screenHeightDp < 480 }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(28), px(20), px(28), px(20)) }
        val drawer = object : View(this) { override fun onDraw(c: Canvas) { val d = resources.displayMetrics.density; Skin.sample(c, RectF(2 * d, 4 * d, width - 2 * d, height - 14 * d), front, d) } }
        if (!wide) col.addView(drawer, LinearLayout.LayoutParams(-1, px(118)).apply { bottomMargin = px(30) })
        col.addView(text("Schedario", 44f, Kit.INK, displayFace = true))
        col.addView(text("To show and move your files, it needs Android's \"All files access\". Turn it on for Schedario on the next screen, then come back.", 17f, Kit.INK), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
        col.addView(text("Your files stay on this phone. Schedario has no access to the internet.", 15f, Kit.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10); bottomMargin = px(26) })
        col.addView(primary("Allow access") { asked = true; runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } } })
        return android.widget.ScrollView(this).apply {
            tag = "ask"; isFillViewport = true
            addView(FrameLayout(context).apply { addView(col, FrameLayout.LayoutParams(minOf(px(460), resources.displayMetrics.widthPixels), -2, Gravity.CENTER)) })
            setOnApplyWindowInsetsListener { v, i -> val b = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()); v.setPadding(b.left, b.top, b.right, b.bottom); i }
        }
    }

    // ---- Back ----------------------------------------------------------------------------------------

    private var back: OnBackInvokedCallback? = null
    /** Back closes what is open, then what is chosen, then climbs a folder; only then does it leave. */
    private fun canGoBack() = viewer != null || sheet != null || chosen.isNotEmpty() || panes?.here?.let { !it.home || it.seek != null } == true
    private fun goBack(): Boolean {
        sheet?.let { it.dismiss(); return true }; viewer?.let { it.close(); return true }
        if (chosen.isNotEmpty()) { clear(); return true }
        val p = panes?.here ?: return false; if (p.home && p.seek == null) return false; up(p); return true
    }
    private fun backs() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = canGoBack()
        if (want && back == null) back = OnBackInvokedCallback { goBack(); backs() }.also { onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        else if (!want) back?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it); back = null }
    }
    @Deprecated("Android 12 and earlier") @Suppress("DEPRECATION", "GestureBackNavigation")
    override fun onBackPressed() { if (!goBack()) super.onBackPressed() }

    // ---- What the panels ask -----------------------------------------------------------------------------

    override fun chosen(p: Pane) = if (chosenIn === p) chosen else emptySet()
    override fun look(p: Pane, path: String) = looks.of(p.side, path)
    override fun need() { panes?.need() }
    override fun to(side: Int) { panes?.settle(side) }
    override fun changed(p: Pane) {
        // What was chosen in a folder is let go of when the folder is left
        if (chosenIn === p && chosenAt != p.path + p.seek) clear()
        panes?.let { q -> q.tell(); q.panes.forEach { x -> x.light(q.panes.firstOrNull { it !== x && it.seek != null }?.found) } }; backs(); record()
    }
    override fun turned() { panes?.tell(); backs(); record() }
    override fun up(p: Pane) { if (p.seek != null) p.endFind() else p.up() }

    /** What can be chosen in a panel, in the order it's shown. */
    private fun pool(p: Pane) = if (p.home && p.seek == null) p.lines.rows.filter { !it.bin }.map { it.item } else p.items

    override fun opened(p: Pane, i: Item) {
        if (chosen(p).isNotEmpty() || p.path == Pane.BIN && p.seek == null) { choose(p, i); return }
        when {
            i.dir -> p.go(i.path)
            i.kind.plays -> play(p, i)
            else -> openElsewhere(i)
        }
    }
    override fun held(p: Pane, i: Item, x: Float, y: Float) {
        if (i.path == Pane.BIN) return
        panes?.lift(if (i.path in chosen(p)) pool(p).filter { it.path in chosen }.sortedBy { it.path != i.path } else listOf(i), p, x, y)
    }
    override fun stays(what: List<Item>) = if (what.any { it.from != null }) "Use Put back to take things out of the bin" else what.firstOrNull { ours(it.path) }?.let { "${it.name} is one of the phone's own folders, so it stays where it is" }
    override fun swapped(copy: Item) = Phone.prefer(copy.path)
    override fun setCols(p: Pane, n: Int) = keep(p, (looks.of(p.side, p.path) ?: Look()).copy(cols = n), deep(p))
    private fun deep(p: Pane) = looks.own(p.side, p.path)?.second == true
    /** This folder, in this panel. The other panel keeps its own. */
    private fun keep(p: Pane, l: Look, deep: Boolean) {
        val e = looked.edit()
        if (deep && !p.home) looked.all.keys.filter { it.startsWith(Looks.key(p.side, p.path) + "/") }.forEach(e::remove)
        e.putString(Looks.key(p.side, p.path), l.save(deep)).apply(); p.again(); record()
    }

    private fun play(p: Pane, i: Item) {
        val l = Order.played(pool(p)); val n = l.indexOfFirst { it.path == i.path }; if (n < 0) return
        viewedIn = p
        viewer = Viewer(this, l, n, this).also { v ->
            host.addView(v, FrameLayout.LayoutParams(-1, -1)); v.requestApplyInsets(); v.alpha = 0f; v.animate().alpha(1f).setDuration(Kit.QUICK).start(); v.isFocusableInTouchMode = true; v.requestFocus()
        }
        panes?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        light(); backs(); record()
    }
    override fun shown(i: Item) = record()
    override fun closed(last: Item?) {
        val v = viewer ?: return; viewer = null
        panes?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        last?.let { viewedIn?.bring(it.path) }
        v.animate().alpha(0f).setDuration(160).withEndAction { host.removeView(v) }.start(); light(); backs(); record()
    }

    private fun openElsewhere(i: Item) {
        val go = Intent(Intent.ACTION_VIEW).setDataAndType(Lend.link(this, File(i.path)), Lend.mime(i.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(go) }.onFailure { say("No app on this phone opens ${i.name}") }
    }
    override fun share(i: Item) = shareAll(listOf(i))
    private fun shareAll(l: List<Item>) {
        val files = l.filter { !it.dir }; if (files.isEmpty()) { say("Folders can't be shared, only the files in them"); return }
        val links = ArrayList(files.map { Lend.link(this, File(it.path)) }); val kinds = files.map { Lend.mime(it.name) }.distinct()
        val type = if (kinds.size == 1) kinds[0] else kinds.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val go = (if (links.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, links[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, links))
            .setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri("", links[0]).also { c -> links.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } } }
        runCatching { startActivity(Intent.createChooser(go, null)) }
    }

    // ---- Choosing several -----------------------------------------------------------------------------------

    override fun choose(p: Pane, i: Item) { if (p.path == Pane.TWINS) return; take(p, if (i.path in chosen(p)) chosen(p) - i.path else chosen(p) + i.path) }
    private fun take(p: Pane, set: Set<String>) { val was = chosenIn; chosen = set; chosenIn = if (set.isEmpty()) null else p; chosenAt = p.path + p.seek; if (was != null && was !== p) was.refresh(); showChosen() }
    private fun clear() { if (chosenIn == null) return; val p = chosenIn!!; chosen = emptySet(); chosenIn = null; p.refresh(); bars(); backs(); record() }
    private fun showChosen() { panes?.panes?.forEach { it.refresh() }; bars(); backs(); record() }
    private fun picked() = chosenIn?.let { p -> pool(p).filter { it.path in chosen } }.orEmpty()

    // ---- The bars at the foot ----------------------------------------------------------------------------------

    private class Note(val words: String, val acts: List<Pair<String, () -> Unit>>)
    private var note: Note? = null; private var said = ""
    /** The message goes by itself; what's below it is left exactly as it is, so a tap on it is never lost. */
    private val fade = Runnable {
        note = null; val low = panes?.low; val row = low?.findViewWithTag<View>("note")
        if (row != null) { low.removeAllViews(); record() }
    }

    private fun say(words: String, vararg acts: Pair<String, () -> Unit>, stay: Long = if (acts.isEmpty()) 3600L else 10000L) {
        // Longer for anyone who has asked Android for more time to read
        val long = if (stay > 0) getSystemService(android.view.accessibility.AccessibilityManager::class.java).getRecommendedTimeoutMillis(stay.toInt(), android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT).toLong() else 0L
        said = words; note = Note(words, acts.toList()); Reader.main.removeCallbacks(fade); if (long > 0) Reader.main.postDelayed(fade, long); bars(); record()
    }

    /** What was just done, with its way back; and in the panel it was chosen in, what is chosen and what can be done with it. */
    private fun bars() {
        val p = panes ?: return; p.low.removeAllViews()
        note?.let { n ->
            p.low.addView(LinearLayout(this).apply {
                tag = "note"; gravity = Gravity.CENTER_VERTICAL; background = rounded(Kit.INK, px(26).toFloat()); setPadding(px(20), 0, px(8), 0); minimumHeight = px(52); elevation = px(6).toFloat()
                addView(text(n.words, 15f, Kit.GROUND, 500).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(0, px(8), 0, px(8)) }, LinearLayout.LayoutParams(0, -2, 1f))
                n.acts.forEach { (w, f) -> addView(text(w, 15f, if (Kit.dark) 0xFF745829.toInt() else 0xFFE2C48E.toInt(), 600).apply { gravity = Gravity.CENTER; setPadding(px(12), 0, px(12), 0); tag = "act"; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); note = null; bars(); f() } }, LinearLayout.LayoutParams(-2, px(48))) }
            }, FrameLayout.LayoutParams(-1, -2))
        }
        p.panes.forEach { q ->
            val on = chosenIn === q; q.bar.removeAllViews(); if (on) q.bar.addView(acts(q), FrameLayout.LayoutParams(-1, -2))
            val v = if (on) View.VISIBLE else View.GONE; if (q.bar.visibility != v) { q.bar.visibility = v; q.withFoot(!on) }; q.requestLayout()
        }
    }

    /** Name, kind, size and date at once; then everything that can be done, with Bin set apart. */
    private fun acts(q: Pane) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = rounded(Kit.SURFACE, px(24).toFloat(), Kit.HAIRLINE, px(1)); elevation = px(8).toFloat(); setPadding(px(6), px(4), px(6), px(6)); isClickable = true
        val l = picked(); val one = l.singleOrNull(); val own = l.any { ours(it.path) }; val all = pool(q).size == l.size; val total = l.sumOf { it.size }; val inBin = q.path == Pane.BIN && q.seek == null
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), 0, 0, 0)
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL
                addView(text(one?.name ?: "${l.size} chosen", 16f, Kit.INK, 500).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                addView(text(if (one != null) listOfNotNull(Words.kind(one), Words.size(one.size).takeIf { one.size > 0 || !one.dir }, if (one.dir) (if (one.count < 0) null else Words.count(one.count, "item")) else Words.day(one.date)).joinToString(", ") else "${Words.size(total)} together", 14f, Kit.MUTED).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(MarkView(context, Mark.CLOSE, "Let go of what's chosen") { clear() }, LinearLayout.LayoutParams(px(50), px(50)))
        })
        fun act(m: Mark, w: String, says: String, red: Boolean = false, on: Boolean = true, flat: Boolean = false, f: () -> Unit) = LinearLayout(context).apply {
            val ink = if (red) Kit.ROSSO else Kit.INK; orientation = if (flat) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true; contentDescription = says; alpha = if (on) 1f else .3f
            foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Kit.HAIRLINE), null, rounded(-1, px(16).toFloat()))
            // One that can't be done says why, rather than only looking faint
            setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); if (on) f() else stays(l)?.let { say(it) } }
            addView(object : View(context) { val z = Paint(); val h = android.graphics.Path(); override fun onDraw(c: Canvas) = MarkView.draw(c, m, width / 2f, height / 2f, 23f * resources.displayMetrics.density, ink, z, h) }, LinearLayout.LayoutParams(px(27), px(26)))
            addView(text(w, 13f, ink, 500).apply { isSingleLine = true; if (flat) setPadding(px(8), 0, 0, 0) }, LinearLayout.LayoutParams(-2, -2))
        }
        val main = listOfNotNull(
            act(Mark.ALL, if (all) "None" else "All", if (all) "Choose none" else "Choose all") { take(q, if (all) emptySet() else pool(q).map { it.path }.toSet()) },
            if (inBin) act(Mark.HOME, "Put back", "Put back where it was") { val s = picked().map { it.path }.toSet(); clear(); job { hands.putBack(hands.binned().filter { it.file.path in s }) } } else null,
            if (!inBin) act(Mark.MOVE, "Move", "Move to a folder", on = !own) { where(q, Hands.Did.MOVED) } else null,
            if (!inBin) act(Mark.COPY, "Copy", "Copy to a folder") { where(q, Hands.Did.COPIED) } else null,
            if (!inBin) l.all { it.hidden }.let { h -> act(if (h) Mark.SHOW else Mark.HIDE, if (h) "Show" else "Hide", if (h) "Show again" else "Hide", on = !own) { val f = l.map { File(it.path) }; clear(); job { if (h) hands.show(f) else hands.hide(f) } } } else null,
            act(Mark.INFO, "Details", "Details") { details(q) })
        val gone = if (inBin) act(Mark.BIN, "Delete", "Delete for good", true, flat = q.aside) { sure("Delete ${if (one != null) one.name else Words.count(l.size, "thing")} for good?") { val s = l.map { it.path }.toSet(); clear(); forget(s) } }
            else act(Mark.BIN, "Bin", "Move to the bin", true, !own, q.aside) { clear(); work(Hands.Did.BINNED, l, null) }
        // Bin stands apart from the rest, across a line, where a thumb after Details won't find it
        if (q.aside) {
            main.chunked(3).forEach { c -> addView(LinearLayout(context).apply { c.forEach { addView(it, LinearLayout.LayoutParams(0, px(56), 1f)) } }) }
            addView(View(context).apply { setBackgroundColor(Kit.HAIRLINE) }, LinearLayout.LayoutParams(-1, px(1)).apply { topMargin = px(3); bottomMargin = px(2) }); addView(gone, LinearLayout.LayoutParams(-1, px(48)))
        } else addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; main.forEach { addView(it, LinearLayout.LayoutParams(0, px(58), 1f)) }
            addView(View(context).apply { setBackgroundColor(Kit.HAIRLINE) }, LinearLayout.LayoutParams(px(1), px(38)).apply { marginStart = px(6); marginEnd = px(4) }); addView(gone, LinearLayout.LayoutParams(0, px(58), 1f))
        })
    }

    // ---- Doing it -------------------------------------------------------------------------------------------------

    /** Let go over a folder: moved, as a file carried across would be, with a copy one tap away instead. */
    override fun drop(what: List<Item>, into: String) { clear(); if (into == Pane.BIN) work(Hands.Did.BINNED, what, null) else work(Hands.Did.MOVED, what, into) }
    override fun bin(i: Item) = work(Hands.Did.BINNED, listOf(i), null)

    /** Something quick, done off the main thread. */
    private fun job(f: () -> Hands.Done) = working.execute { val r = runCatching(f).getOrElse { Hands.Done(Hands.Did.MOVED, emptyList(), it.message ?: "That couldn't be done") }; runOnUiThread { done(r) } }
    private fun forget(paths: Set<String>?) = working.execute { val b = hands.binned().filter { paths == null || it.file.path in paths }; val was = Phone.free(); hands.forget(b); val back = maxOf(0, Phone.free() - was); runOnUiThread { Phone.read(true); panes?.panes?.forEach { it.reload() }; say(if (back > 1000) "${Words.size(back)} given back" else "Deleted") } }

    /** Android, DCIM, Download and the like: other apps look for them by name, so they're never moved, renamed or binned. */
    private fun ours(path: String) = File(path).let { it.parent == Reader.HOME.path && it.name in OWN }

    @Volatile private var stopping = false
    private fun work(did: Hands.Did, what: List<Item>, into: String?, keepers: List<File>? = null) {
        if (what.isEmpty()) return
        if (did != Hands.Did.COPIED) what.firstOrNull { ours(it.path) }?.let { say("${it.name} is one of the phone's own folders, so it stays where it is"); return }
        val files = what.map { File(it.path) }; stopping = false; val from = panes?.let { q -> q.panes.firstOrNull { x -> pool(x).any { it.path == what[0].path } } }
        val doing = when (did) { Hands.Did.COPIED -> "Copying"; Hands.Did.BINNED -> "Binning"; else -> "Moving" }
        // Only said when it takes long enough to wonder
        var over = false; val slow = Runnable { if (!over) say("$doing ${what[0].name}", "Stop" to { stopping = true }, stay = 0) }; Reader.main.postDelayed(slow, 450)
        val watch = object : Hands.Watch {
            override val stop get() = stopping
            override fun at(index: Int, of: Int, name: String) { if (of > 1) Reader.main.post { if (!over && note?.acts?.firstOrNull()?.first == "Stop") say("$doing ${index + 1} of $of", "Stop" to { stopping = true }, stay = 0) } }
        }
        working.execute {
            val r = runCatching { if (keepers != null) hands.binCopies(keepers.zip(files), watch) else when (did) { Hands.Did.COPIED -> hands.copy(files, File(into!!), watch); Hands.Did.BINNED -> hands.bin(files, watch); else -> hands.move(files, File(into!!), watch) } }.getOrElse { Hands.Done(did, emptyList(), it.message ?: "That couldn't be done") }
            runOnUiThread { over = true; Reader.main.removeCallbacks(slow); finished(r, into); if (r.steps.isNotEmpty() && from != null) panes?.flow(from, null, if (did == Hands.Did.BINNED) Pane.BIN else into!!) }
        }
    }

    private fun finished(r: Hands.Done, into: String?) {
        tellPhone(r); if (r.did != Hands.Did.COPIED) carryLooks(r.steps); Phone.after(r.steps)
        viewer?.let { v -> r.steps.forEach { (f, _) -> v.list.firstOrNull { it.path == f.path }?.let(v::gone) } }
        panes?.panes?.forEach { it.reload() }
        val n = r.steps.size; val where = into?.let(Reader::title)
        val what = if (n == 1) r.steps[0].second.name else Words.count(n, "thing")
        val undo = "Undo" to { undo(r) }
        when {
            r.problem != null && n == 0 -> say(if (r.problem == "Stopped") "Stopped. Nothing was changed" else r.problem)
            r.problem != null -> say("${r.problem}. ${Words.count(n, "thing")} done before that", undo)
            n == 0 -> say(if (into == null) "Nothing to do" else "Already in $where")
            r.did == Hands.Did.MOVED -> say("$what moved to $where", "Copy instead" to { copyInstead(r, into!!) }, undo)
            r.did == Hands.Did.COPIED -> say("$what copied to $where", undo)
            r.did == Hands.Did.BINNED -> say("$what in the bin", undo)
            r.did == Hands.Did.RENAMED -> say("Now called ${r.steps[0].second.name}", undo)
            r.did == Hands.Did.HIDDEN -> say("$what is hidden".let { if (n > 1) it.replace(" is ", " are ") else it.replace(r.steps[0].second.name, r.steps[0].first.name) }, undo)
            r.did == Hands.Did.SHOWN -> say("$what shown again", undo)
            r.did == Hands.Did.RESTORED -> say(if (n == 1) "$what is back in ${Reader.title(r.steps[0].second.parent!!)}" else "$what put back", undo)
            r.did == Hands.Did.MADE -> say("${r.steps[0].second.name} made", undo)
        }
        record()
    }

    private fun undo(r: Hands.Done, then: (() -> Unit)? = null) = working.execute {
        val left = runCatching { hands.undo(r) }.getOrElse { it.message ?: "That couldn't be put back" }
        runOnUiThread { tellPhone(r); if (r.did in listOf(Hands.Did.MOVED, Hands.Did.RENAMED, Hands.Did.HIDDEN, Hands.Did.SHOWN)) carryLooks(r.steps.map { (a, b) -> b to a }); Phone.after(r.steps.map { (a, b) -> b to a }); panes?.panes?.forEach { it.reload() }; if (left != null) say(left) else if (then != null) then() else say(if (r.did == Hands.Did.COPIED) "The copy is in the bin" else "Put back") }
    }
    private fun copyInstead(r: Hands.Done, into: String) = undo(r) { work(Hands.Did.COPIED, r.steps.map { (f, _) -> Item(f.path, f.name, f.isDirectory, f.length(), f.lastModified()) }, into) }

    /** The gallery and music apps hear of every change at once. */
    private fun tellPhone(r: Hands.Done) {
        val all = r.steps.flatMap { (a, b) -> listOf(a, b) }.filter { !it.path.contains("/.Schedario/") }.map { it.path }.distinct()
        if (all.isNotEmpty()) MediaScannerConnection.scanFile(applicationContext, all.toTypedArray(), null, null)
    }
    /** A folder that moves or changes its name keeps how it was shown. */
    private fun carryLooks(steps: List<Pair<File, File>>) {
        val all = looked.all; val e = looked.edit(); var any = false
        for ((a, b) in steps) for ((k, v) in all) { val bare = k.substringAfter('|'); if (bare == a.path || bare.startsWith(a.path + "/")) { e.putString(k.removeSuffix(bare) + b.path + bare.removePrefix(a.path), v as String).remove(k); any = true } }
        if (any) e.apply()
    }

    // ---- Sheets -----------------------------------------------------------------------------------------------------

    private fun open(title: String, action: Pair<String, (Sheet) -> Unit>? = null, build: (Sheet) -> Unit) {
        sheet = Sheet.show(this, title, onClose = { sheet = null; hush(); backs(); record() }, action = action, build = build); backs(); record()
    }
    private fun hush() { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(host.windowToken, 0) }
    private fun LinearLayout.part(title: String, v: View) { addView(text(title, 14f, Kit.MUTED).apply { setPadding(px(2), px(16), 0, px(8)) }); addView(v, LinearLayout.LayoutParams(-1, -2)) }

    /** The order and the columns, for one folder in one panel. */
    override fun sort(p: Pane) {
        val side = if (panes?.mode == Panes.Mode.STACK) (if (p.side == 0) "upper" else "lower") else if (p.side == 0) "left" else "right"
        open(Reader.title(p.path)) { s ->
            fun look() = looks.of(p.side, p.path) ?: Look()
            fun draw() {
                s.body.removeAllViews(); val l = look(); val dp = deep(p)
                s.body.addView(text("Only in the $side panel. The other keeps its own.", 14.5f, Kit.MUTED))
                val bys = if (p.home) listOf(By.NAME, By.DATE, By.SIZE) else listOfNotNull(By.NAME, By.DATE, By.TAKEN.takeIf { p.items.any { it.taken > 0 } || l.by == By.TAKEN }, By.SIZE, By.TYPE)
                val short = mapOf(By.NAME to "Name", By.DATE to if (By.TAKEN in bys) "Changed" else "Date", By.TAKEN to "Taken", By.SIZE to "Size", By.TYPE to "Kind")
                s.body.part("Sort by", Segmented(this, bys.map { short.getValue(it) }, bys.indexOf(l.by).coerceAtLeast(0)) { keep(p, look().copy(by = bys[it], up = Look.natural(bys[it])), deep(p)); draw() })
                val ends = when (l.by) { By.NAME, By.TYPE -> "A to Z" to "Z to A"; By.SIZE -> "Smallest first" to "Largest first"; else -> "Oldest first" to "Newest first" }
                s.body.part("Order", Segmented(this, listOf(ends.first, ends.second), if (l.up) 0 else 1) { keep(p, look().copy(up = it == 0), deep(p)) })
                val most = if (p.home) p.lines.most() else Look.MOST
                s.body.part("Columns, or pinch with two fingers", Segmented(this, (1..most).map { if (it > 1) "$it" else if (p.home) "One" else "List" }.let { w -> if (p.home) w.map { mapOf("2" to "Two", "3" to "Three")[it] ?: it } else w }, p.across.coerceIn(1, most) - 1) { setCols(p, it + 1) })
                s.body.addView(Card(this).apply {
                    if (!p.home) row(Row(this@MainActivity, "Use for the folders inside too", "In this panel", Toggle(this@MainActivity, dp) { keep(p, look(), it) }))
                    row(Row(this@MainActivity, "Show hidden files and folders", "Faintly, among the others", Toggle(this@MainActivity, hidden) { hide(!it) }))
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20) })
            }
            draw()
        }
    }
    private fun hide(yes: Boolean) { prefs.edit().putBoolean("hidden", !yes).apply(); panes?.panes?.forEach { it.reload() }; record() }

    /** New, in the folder being looked at; from the first page, the bin or a search, on the phone itself. */
    override fun make(p: Pane) {
        val into = if (p.path == Pane.BIN || p.path == Pane.TWINS || p.seek != null) Reader.HOME.path else p.path; var file = false
        ask("New", "", "Make it", above = { b -> b.addView(text("In ${Reader.title(into)}", 14.5f, Kit.MUTED).apply { setPadding(0, 0, 0, px(12)) }); b.addView(Segmented(this, listOf("Folder", "Text file"), 0) { file = it == 1 }, LinearLayout.LayoutParams(-1, -2)) }) { n ->
            val r = if (file) hands.note(File(into), n) else hands.make(File(into), n); done(r); r.steps.firstOrNull()?.let { (_, f) -> panes?.postDelayed({ if (p.home) { p.run(f.path, .5f, null, 600); p.ring(f.path) } else p.bring(f.path) }, 420) }
        }
    }

    /** The bin's and the copies' own button, at their head. */
    override fun headAct(p: Pane) {
        if (p.path == Pane.BIN) sure("Empty the bin for good?") { clear(); forget(null) }
        else Phone.twins.flatMap { g -> g.drop(1).map { g[0] to it } }.let { l -> work(Hands.Did.BINNED, l.map { it.second.item() }, null, l.map { File(it.first.path) }) }
    }
    /** The one thing here that can't be undone is asked about in so many words. */
    private fun sure(what: String, then: () -> Unit) = open(what) { s ->
        s.body.addView(text("This can't be undone.", 16f, Kit.MUTED).apply { setPadding(0, 0, 0, px(18)) })
        s.body.addView(LinearLayout(this).apply {
            addView(primary("Keep", filled = false) { s.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) })
            addView((primary("Delete", filled = false) { s.dismiss(); then() } as android.widget.TextView).apply { setTextColor(Kit.ROSSO) }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    /** Where to: the other panel's folder in one tap, or any folder on the phone a step at a time. */
    private fun where(q: Pane, did: Hands.Did) {
        val l = picked(); val not = l.map { it.path }.toSet(); val word = if (did == Hands.Did.COPIED) "Copy" else "Move"; var at = Reader.HOME.path
        val other = panes?.panes?.firstOrNull { it !== q }?.takeIf { !it.home && it.path.startsWith("/") && it.path != q.path && not.none { n -> it.path == n || it.path.startsWith("$n/") } }?.path
        fun send(s: Sheet, to: String) { s.dismiss(); clear(); work(did, l, to) }
        open("$word to", "$word here" to { s -> send(s, at) }) { s ->
            fun draw() {
                s.body.removeAllViews()
                if (at == Reader.HOME.path && other != null) s.body.addView(Card(this).apply { row(Row(this@MainActivity, Reader.title(other), "Open in the other panel", endValue(word, Kit.CHAMPAGNE)) { send(s, other) }) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(16) })
                s.body.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL; if (at != Reader.HOME.path) addView(MarkView(context, Mark.BACK, "One folder up") { at = File(at).parent!!; draw() }, LinearLayout.LayoutParams(px(48), px(48)).apply { marginStart = px(-12) })
                    addView(text(place(at), 15.5f, Kit.INK, 500), LinearLayout.LayoutParams(0, -2, 1f)); minimumHeight = px(48)
                })
                val here = Reader.list(File(at), hidden).orEmpty().filter { it.dir && it.path !in not }.sortedWith { a, b -> Order.names(a.name, b.name) }
                if (here.isEmpty()) s.body.addView(text("No folders in here.", 15f, Kit.MUTED).apply { setPadding(0, px(6), 0, px(14)) })
                else s.body.addView(Card(this).apply { here.forEach { f -> row(Row(this@MainActivity, f.name, Phone.total(f.path)?.let { Words.size(it.size) } ?: Words.count(maxOf(0, f.count), "item"), endValue("Open", Kit.MUTED)) { at = f.path; draw() }) } })
            }
            draw()
        }
    }
    private fun place(path: String) = if (path == Reader.HOME.path) "Phone" else "Phone / " + path.removePrefix(Reader.HOME.path + "/").replace("/", " / ")

    /** Everything known about what's chosen, in plain words. */
    private fun details(q: Pane) {
        val l = picked(); if (l.isEmpty()) return; val one = l.singleOrNull(); val s = Phone.snap; val inside = l.flatMap { i -> if (i.dir) s?.under(i.path).orEmpty().map { it.item() } else listOf(i) }; val total = l.sumOf { it.size }
        val r = ArrayList<Pair<String, String>>()
        if (one != null) {
            r += "Kind" to Words.kind(one) + Kind.ending(one.name).let { if (one.dir || it.isEmpty() || one.kind == Kind.PDF) "" else " (${it.uppercase()})" }
            r += "Size" to if (one.size == 0L && one.dir) (if (Phone.read) "Empty" else "Still being weighed") else "${Words.size(one.size)}, ${Phone.share(one.size)} of the phone"
            r += "Changed" to Words.moment(one.fresh); if (one.taken > 0) r += "Taken" to Words.moment(one.taken)
            if (one.from != null) r += "Came from" to place(File(one.from).parent ?: "") else r += "Kept in" to place(File(one.path).parent ?: "")
            if (one.kind == Kind.IMAGE) { val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeFile(one.path, o); if (o.outWidth > 0) r += "Measures" to "%,d × %,d".format(java.util.Locale.UK, o.outWidth, o.outHeight) }
            if (one.dir) { r += "Holds" to Words.count(inside.size, "file"); inside.maxByOrNull { it.size }?.let { r += "Heaviest" to "${it.name}, ${Words.size(it.size)}" } }
            else if (one.from == null) Phone.twins.firstOrNull { g -> g.any { it.path == one.path } }?.let { g -> r += "Copies" to "${g.size - 1} more, in ${g.filter { it.path != one.path }.map { Reader.title(it.path.substringBeforeLast('/')) }.distinct().joinToString(" and ")}" }
            if (one.hidden) r += "Hidden" to "Yes"
        } else {
            r += "Together" to "${Words.size(total)}, ${Phone.share(total)} of the phone"; r += "Files" to "${inside.size}"
            if (inside.isNotEmpty()) { r += "Made up of" to inside.groupingBy { it.kind }.eachCount().entries.sortedByDescending { it.value }.joinToString(", ") { (k, n) -> Words.count(n, k.word.let { if (it == "PDF") it else it.lowercase() }) }; r += "Newest" to Words.moment(inside.maxOf { it.date }); r += "Oldest" to Words.moment(inside.minOf { it.date }) }
        }
        open(one?.name ?: "${l.size} chosen") { sh ->
            r.forEach { (a, b) -> sh.body.addView(LinearLayout(this).apply { setPadding(0, px(11), 0, px(11)); addView(text(a, 15.5f, Kit.MUTED), LinearLayout.LayoutParams(px(96), -2)); addView(text(b, 15.5f, Kit.INK).apply { gravity = Gravity.END; setTextIsSelectable(false) }, LinearLayout.LayoutParams(0, -2, 1f)) }); sh.body.addView(View(this).apply { setBackgroundColor(Kit.HAIRLINE) }, LinearLayout.LayoutParams(-1, px(1))) }
            if (l.none { it.from != null }) sh.body.addView(LinearLayout(this).apply {
                if (one != null && !ours(one.path)) addView(primary("Rename", filled = false) { sh.dismiss(); host.postDelayed({ rename(one) }, Kit.QUICK + 30) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) })
                if (l.any { !it.dir }) addView(primary("Share", filled = false) { shareAll(l) }, LinearLayout.LayoutParams(0, -2, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        }
    }

    /** A name, asked for. What's wrong with one is said beside it, not after. */
    private fun ask(title: String, now: String, button: String, above: ((LinearLayout) -> Unit)? = null, act: (String) -> Unit) {
        val f = field("Name", now); val bad = text("", 14f, Kit.ROSSO).apply { visibility = View.GONE }
        fun save(s: Sheet) { if (s.closing) return; val w = hands.wrong(f.text.toString().trim()); if (w != null) { bad.text = w; bad.visibility = View.VISIBLE } else { s.dismiss(); act(f.text.toString()) } }
        open(title, button to ::save) { s ->
            // The keyboard's own tick does the same as the button
            f.setOnEditorActionListener { _, k, _ -> if (k == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { save(s); true } else false }
            above?.invoke(s.body); s.body.addView(f, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }); s.body.addView(bad, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            // The sheet stands on the keyboard, never behind it, and draws its foot in to fit the turned cover
            s.body.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    val panel = s.body.parent.parent as View
                    fun stand(up: Int) {
                        val at = panel.layoutParams as FrameLayout.LayoutParams
                        s.body.setPadding(0, 0, 0, px(if (up > 0) 14 else 28)); if (at.bottomMargin != up) { at.bottomMargin = up; panel.layoutParams = at }
                    }
                    // Up at once; down only when the keyboard has truly gone, not while Android is still making up its mind
                    val sink = Runnable { stand(0) }
                    fun heard(i: android.view.WindowInsets?) {
                        val up = i?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
                        if (up > 0) { panel.removeCallbacks(sink); panel.post { stand(up) } } else if ((panel.layoutParams as FrameLayout.LayoutParams).bottomMargin > 0) { panel.removeCallbacks(sink); panel.postDelayed(sink, 260) }
                    }
                    panel.setOnApplyWindowInsetsListener { _, i -> heard(i); i }; heard(panel.rootWindowInsets); panel.requestApplyInsets()
                }
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
        f.requestFocus(); val end = Kind.ending(now).let { if (it.isEmpty()) now.length else now.length - it.length - 1 }
        runCatching { f.setSelection(0, end) }; f.postDelayed({ getSystemService(InputMethodManager::class.java).showSoftInput(f, 0) }, Kit.GLIDE)
    }
    private fun rename(i: Item) = ask("Rename", i.name, "Save") { n: String -> clear(); done(hands.rename(File(i.path), n)) }
    private fun done(r: Hands.Done) { if (r.problem == null && r.steps.isEmpty()) return; finished(r, null) }

    override fun settings(p: Pane) {
        open("Schedario") { s ->
            fun draw() {
                s.body.removeAllViews(); val order = SettingsOrder.Check.of(this, Tier.LOOK)
                fun section(t: String, tier: Tier) { order.at(t, tier); s.body.addView(eyebrow(t)) }
                s.body.addView(Fold(this, "How it works", "Five gestures, and what's kept safe").apply {
                    HOW.forEachIndexed { k, (a, b) -> body.addView(LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, px(10)); addView(How(context, k), LinearLayout.LayoutParams(px(104), px(78)))
                        addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), 0, 0, 0); addView(text(a, 16f, Kit.INK, 500)); addView(text(b, 14.5f, Kit.MUTED).apply { setPadding(0, px(3), 0, 0) }) }, LinearLayout.LayoutParams(0, -2, 1f))
                    }) }
                    body.addView(text("Kept safe", 16f, Kit.INK, 500).apply { setPadding(0, px(10), 0, px(3)) }); body.addView(text("Nothing is ever written over. Copies are checked against the original before they count. The bin keeps things until you empty it, and Undo puts back whatever was just done.", 14.5f, Kit.MUTED))
                })
                section("Look", Tier.LOOK)
                s.body.addView(finishes { draw() })
                s.body.part("Finish follows", Segmented(this, listOf("Day and night", "My choice"), if (prefs.contains("front")) 1 else 0) { if (it == 0) prefs.edit().remove("front").apply() else prefs.edit().putString("front", front.name).apply(); wear(); draw() })
                s.body.part("Background", Segmented(this, listOf("Automatic", "Day", "Night"), when (ground) { "day" -> 1; "night" -> 2; else -> 0 }) { ground = listOf("", "day", "night")[it]; s.dismiss(); host.postDelayed({ light(); rebuild() }, Kit.QUICK + 30) })
                section("Files", Tier.APP)
                s.body.addView(Card(this).apply {
                    row(Row(this@MainActivity, "Bin", if (Phone.binned.isEmpty()) "Empty" else "${Words.count(Phone.binned.size, "thing")}, ${Words.size(Phone.binSize)}, kept until you empty it", endValue("Open", Kit.CHAMPAGNE)) { s.dismiss(); p.go(Pane.BIN) })
                    row(Row(this@MainActivity, "Copies", if (Phone.twins.isEmpty()) (if (Phone.looking) "Looking for them" else "None found") else "${Words.count(Phone.twins.sumOf { it.size - 1 }, "file")} you have more than once", endValue("Open", Kit.CHAMPAGNE)) { s.dismiss(); p.go(Pane.TWINS); Phone.copies(true) })
                    row(Row(this@MainActivity, "Show hidden files and folders", "Names that start with a dot, mostly the phone's own", Toggle(this@MainActivity, hidden) { hide(!it) }))
                    row(Row(this@MainActivity, "Both panels on the turned cover", "Side by side when the phone is folded and on its side", Toggle(this@MainActivity, prefs.getBoolean("split", false)) { prefs.edit().putBoolean("split", it).apply(); panes?.split = it }))
                })
            }
            draw()
        }
    }

    /** The finishes, A to Z, each as a line of its own. */
    private fun finishes(then: () -> Unit) = LinearLayout(this).apply {
        val d = resources.displayMetrics.density
        Front.entries.sortedBy { it.word }.forEachIndexed { k, f ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; isFocusable = true; contentDescription = f.word + if (f == front) ", in use" else ""
                addView(object : View(context) { override fun onDraw(c: Canvas) = Skin.sample(c, RectF(2 * d, 6 * d, width - 2 * d, 52 * d), f, d) }, LinearLayout.LayoutParams(-1, px(60)))
                addView(text(f.word, 14.5f, if (f == front) Kit.CHAMPAGNE else Kit.INK, if (f == front) 600 else 500).apply { isSingleLine = true; setPadding(0, px(4), 0, px(6)) }, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); prefs.edit().putString("front", f.name).apply(); wear(); then() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (k > 0) marginStart = px(8) })
        }
    }
    private fun wear() { panes?.panes?.forEach { it.dress() }; record() }

    /** The five gestures, drawn in the app's own line. */
    private class How(c: android.content.Context, val n: Int) : View(c) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val s = Strand(); val q = android.graphics.Path()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            c.save(); c.scale(width / 104f, height / 78f); p.style = Paint.Style.FILL; p.color = Kit.GROUND; c.drawRoundRect(0f, 0f, 104f, 78f, 12f, 12f, p)
            fun line(y: Float, sag: Float, soft: Boolean = false) { s.x0 = 10f; s.x1 = 94f; s.y0 = y; s.y1 = y; s.sag = sag; q.rewind(); s.trace(q); if (sag > 12f) { p.style = Paint.Style.FILL; p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .16f); c.drawPath(q, p) }; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, if (soft) .4f else 1f); c.drawPath(q, p) }
            fun finger(x: Float, y: Float, r: Float = 9f) { p.style = Paint.Style.FILL; p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .34f); c.drawCircle(x, y, r, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = Kit.CHAMPAGNE; c.drawCircle(x, y, r, p) }
            fun stroke(vararg v: Float) { q.rewind(); q.moveTo(v[0], v[1]); for (i in 2 until v.size step 2) q.lineTo(v[i], v[i + 1]); p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.strokeCap = Paint.Cap.ROUND; p.color = Kit.CHAMPAGNE; c.drawPath(q, p) }
            when (n) {
                0 -> { line(20f, 36f); finger(52f, 52f) }
                1 -> { line(16f, 5f); line(36f, 28f); Skin.lamp(c, s, 1f, .6f) }
                2 -> { line(20f, 0f, true); line(39f, 0f, true); line(58f, 0f, true); finger(30f, 39f, 11f); stroke(25f, 39f, 29f, 43f, 36f, 35f) }
                3 -> { line(46f, 20f); p.style = Paint.Style.FILL; p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .34f); c.save(); c.rotate(-6f, 52f, 22f); c.drawRoundRect(41f, 11f, 63f, 33f, 3f, 3f, p); c.restore(); stroke(52f, 38f, 52f, 54f); stroke(47f, 49f, 52f, 54f, 57f, 49f) }
                else -> { p.style = Paint.Style.FILL; p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .22f); for (y in 0..1) for (x in 0..2) c.drawRoundRect(14f + x * 27, 14f + y * 27, 37f + x * 27, 37f + y * 27, 2f, 2f, p); finger(36f, 52f, 8f); finger(70f, 27f, 8f) }
            }
            c.restore()
        }
    }

    // ---- For the emulator's walk (debug builds only) --------------------------------------------------------------------

    private var walking = false
    private val again = object : Runnable { override fun run() { record(0); if (walking) Reader.main.postDelayed(this, 700) } }

    private fun opened(i: Intent?) {
        // Only the walk asks for this; in the hand nothing is ever written down
        if (i?.getBooleanExtra("walk", false) == true && !walking) { walking = true; Reader.main.postDelayed(again, 700) }
        val p = panes ?: return
        i?.getStringExtra("front")?.let { f -> if (f.isEmpty()) prefs.edit().remove("front").apply() else prefs.edit().putString("front", f).apply(); wear() }
        i?.getStringExtra("ground")?.let { g -> ground = g; light(); rebuild() }
        if (i?.hasExtra("split") == true) { val v = i.getBooleanExtra("split", false); prefs.edit().putBoolean("split", v).apply(); panes?.split = v }
        fun at(k: String) = i?.getStringExtra(k)?.let { when (it) { "home" -> Reader.HOME.path; "bin" -> Pane.BIN; "copies" -> Pane.TWINS; else -> File(Reader.HOME, it).path } }
        at("left")?.let { panes?.left?.go(it, false) }; at("right")?.let { panes?.right?.go(it, false) }
        i?.getIntExtra("now", -1)?.takeIf { it in 0..1 }?.let { panes?.settle(it) }
        i?.getIntExtra("cols", -1)?.takeIf { it > 0 }?.let { n -> panes?.right?.let { setCols(it, n) } }
        if (i?.hasExtra("hidden") == true) hide(!i.getBooleanExtra("hidden", false))
        when (i?.getStringExtra("open")) { "settings" -> p.postDelayed({ panes?.let { settings(it.here) } }, 500); "sort" -> p.postDelayed({ panes?.let { sort(it.here) } }, 900) }
    }

    /** What is on screen and where, for the tests to read. */
    private fun record(wait: Long = 260) {
        if (!walking) return; val p = panes ?: return
        p.postDelayed({
            runCatching {
                fun box(v: View) = IntArray(2).let { v.getLocationInWindow(it); org.json.JSONArray(listOf(it[0], it[1], it[0] + v.width, it[1] + v.height)) }
                val o = org.json.JSONObject().put("mode", p.mode.name).put("short", p.short).put("now", p.now).put("front", front.name).put("dark", Kit.dark).put("density", resources.displayMetrics.density.toDouble()).put("read", Phone.read).put("copies", Phone.twins.sumOf { it.size - 1 })
                    .put("rotation", display?.rotation ?: 0).put("view", org.json.JSONArray(listOf(p.width, p.height))).put("sheet", sheet != null).put("chosen", chosen.size).put("note", note?.words ?: "").put("said", said)
                    .put("viewer", viewer?.item?.name ?: "").put("acts", org.json.JSONObject().also { a -> fun look(v: View) { if (v.tag == "act") a.put((v as android.widget.TextView).text.toString(), box(v)); if (v is android.view.ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k)) }; look(p.low) })
                o.put("panes", org.json.JSONArray(p.panes.map { q -> val at = IntArray(2); q.getLocationInWindow(at); val b = q.listBox
                    val seen = if (q.openNow) q.cells().mapNotNull { c -> c.item?.name?.let { it to box(c) } } else q.lines.rows.indices.mapNotNull { k -> q.lines.getChildAt(k)?.let { q.lines.rows[k].item.name to box(it) } }
                    org.json.JSONObject().put("path", q.path.removePrefix(Reader.HOME.path)).put("way", if (q.home && q.seek == null) "LINES" else q.way().name).put("cols", q.across).put("by", (if (q.home) looks.of(q.side, q.path) ?: Look() else q.look).by.name).put("box", box(q)).put("open", q.openNow)
                        .put("list", org.json.JSONArray(listOf(at[0] + b.left, at[1] + b.top, at[0] + b.right, at[1] + b.bottom))).put("items", org.json.JSONArray(pool(q).take(120).map { it.name })).put("cells", org.json.JSONArray(seen.map { (n, x) -> org.json.JSONObject().put("name", n).put("box", x) })) }))
                // Every word and button to be seen, the topmost last, so a tap goes where a finger would
                val says = org.json.JSONObject(); val small = org.json.JSONArray()
                fun read(v: View) { if (v.visibility != View.VISIBLE || v.alpha < .05f || v.width == 0) return; val t = v.contentDescription?.toString() ?: (v as? android.widget.TextView)?.text?.toString(); if (!t.isNullOrEmpty()) { says.put(t, box(v)); if (v.isClickable && v.isShown && (v.width < px(48) || v.height < px(48))) small.put("$t ${(v.width / resources.displayMetrics.density).toInt()}x${(v.height / resources.displayMetrics.density).toInt()}") }; if (v is android.view.ViewGroup) for (k in 0 until v.childCount) read(v.getChildAt(k)) }
                read(window.decorView); o.put("says", says).put("small", small)
                val f = File(filesDir, "layout.json.new"); f.writeText(o.toString()); f.renameTo(File(filesDir, "layout.json"))
            }
        }, wait)
    }

    companion object {
        private val HOW = listOf(
            "Pull a line, or tap it" to "What it holds comes out. Push the line at the foot back up to shut it.",
            "Read the weight and the light" to "The deeper it hangs, the more it holds. The brighter it glows, the more recently it changed.",
            "Hold to choose" to "Details show at once in the bar, with All, Move, Copy, Hide and Bin.",
            "Carry it to a line" to "Hold, then move. Lines give way as you come near; wait over one and it opens. On the cover, carry to the edge for the other panel.",
            "Pinch for columns" to "Closer together for more in a row, apart for fewer. Each panel remembers its own.")
        private val OWN = setOf("Android", Environment.DIRECTORY_ALARMS, Environment.DIRECTORY_AUDIOBOOKS, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_NOTIFICATIONS, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_PODCASTS, Environment.DIRECTORY_RECORDINGS, Environment.DIRECTORY_RINGTONES)
        private val working = Executors.newSingleThreadExecutor { Thread(it, "hands") }
    }
}
