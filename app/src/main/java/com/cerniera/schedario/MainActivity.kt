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
 * A card index, which is what the name means: every folder is a pack of cards seen from its edge, as thick as what
 * it holds, in a drawer the size of the phone. Two panels, each with its own order for each folder, and a swipe
 * between them on the cover. Files stay on the phone: the app has no internet permission. Every move, copy and bin goes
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
        light(); build(s != null)
        if (!BuildConfig.DEBUG) return
        opened(intent)
    }
    override fun onDestroy() { walking = false; super.onDestroy() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); if (BuildConfig.DEBUG) opened(i) }

    override fun onResume() {
        super.onResume()
        if (!::host.isInitialized) return
        if (allowed != (panes != null)) build(false) else if (!asked && panes != null) { panes?.panes?.forEach { it.wake() }; Phone.read(); if (lodgers) { lodgers = false; Phone.apps() } }
        asked = false
    }
    override fun onPause() {
        super.onPause(); viewer?.pause()
        panes?.let { p -> prefs.edit().putString("left", p.left.path).putString("right", p.right.path).putInt("now", p.now).putInt("depths", p.left.depth.coerceAtMost(1) + 2 * p.right.depth.coerceAtMost(1)).apply(); p.panes.forEach { it.rest() } }
    }

    /** Folding, turning and resizing are laid out in place; only a change of light builds the page again. */
    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (!::host.isInitialized) return
        val was = Kit.dark; light()
        if (was != Kit.dark || c.fontScale != scale) rebuild() else host.requestLayout()
    }
    private var scale = 0f
    /** He has been to another app's settings, or Android's, on the apps' account: weigh them again when he's back. */
    private var lodgers = false

    private fun light() {
        scale = resources.configuration.fontScale
        when (ground) { "day" -> Kit.dark = false; "night" -> Kit.dark = true; else -> Kit.follow(this) }
        host.setBackgroundColor(Kit.GROUND)
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (Kit.dark || viewer != null) 0 else bars, bars)
    }

    private fun rebuild() { val v = viewer; panes?.let { p -> prefs.edit().putString("left", p.left.path).putString("right", p.right.path).putInt("now", p.now).putInt("depths", p.left.depth.coerceAtMost(1) + 2 * p.right.depth.coerceAtMost(1)).apply(); p.panes.forEach { it.rest() } }; build(true); if (v != null) { host.removeView(v); host.addView(v) } }

    /** [asWas] false: opened afresh, the panel he sees first is Home; after a fold, a change of light or Android's own tidying, everything is as he left it. */
    private fun build(asWas: Boolean) {
        panes?.let { host.removeView(it) }; panes = null; host.findViewWithTag<View>("ask")?.let { host.removeView(it) }
        note = null
        if (!allowed) { host.addView(ask(), 0, FrameLayout.LayoutParams(-1, -1)); host.requestApplyInsets(); return }
        val p = Panes(this, this, this); panes = p
        p.said = { say(it) }; strip = null; p.split = prefs.getBoolean("split", false)
        host.addView(p, 0, FrameLayout.LayoutParams(-1, -1))
        fun kept(k: String) = prefs.getString(k, null)?.takeIf { it == Pane.BIN || it == Pane.TWINS || Sets.has(it) || File(it).isDirectory } ?: Reader.HOME.path
        Phone.start(this, hands, binAt); p.panes.forEach { it.wake() }; val deep = prefs.getInt("depths", 1); val wide = resources.configuration.let { it.screenWidthDp >= 600 && it.screenHeightDp >= 480 }
        // Home greets him on the cover's first panel; on the main screen it takes the left, with the folders beside it
        listOf(p.left to "left", p.right to "right").forEach { (q, k) ->
            val first = q === (if (wide) p.left else p.right); val at = kept(k)
            if (first && !asWas) q.pull(false, false) else if (at != Reader.HOME.path) q.go(at, false) else q.pull(if (asWas) deep and (if (q.side == 0) 1 else 2) != 0 else true, false)
        }
        if (asWas && prefs.getInt("now", 1) == 0) p.settle(0)
        p.requestApplyInsets(); bars(); backs()
        Phone.heard = { panes?.panes?.forEach { it.heard() }; record() }; Phone.read()
        // Halves of any copy the phone cut short last time; the originals still stand
        working.execute { p.panes.map { File(it.path) }.distinct().forEach(hands::tidy) }
    }

    /** The first open: what is needed, why, and what is never done with it. */
    private fun ask(): View {
        val wide = resources.configuration.let { it.screenWidthDp >= 600 && it.screenHeightDp < 480 }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(28), px(20), px(28), px(20)) }
        val drawer = object : View(this) { override fun onDraw(c: Canvas) { val d = resources.displayMetrics.density; Pack.sample(c, RectF(0f, height * .34f, width.toFloat(), height - 2 * d), front, d) } }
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
    /** Back closes what is open, then what is chosen, then climbs a folder, then shuts the drawer; only then does it leave. */
    private fun canGoBack() = viewer != null || sheet != null || chosen.isNotEmpty() || panes?.here?.let { it.depth > 0 || it.seek != null } == true
    private fun goBack(): Boolean {
        sheet?.let { it.dismiss(); return true }; viewer?.let { it.close(); return true }
        if (chosen.isNotEmpty()) { clear(); return true }
        val p = panes?.here ?: return false; if (p.depth == 0 && p.seek == null) return false; up(p); return true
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
    override fun look(p: Pane, path: String) = if (path == Pane.BIN) Look() else if (path == Sets.CLEAR) Look(By.SIZE) else looks.of(p.side, path) ?: Look.first(path, Reader.HOME.path)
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
    private fun pool(p: Pane) = if (p.home && p.seek == null) p.deck.rows.filter { it.sort == Deck.Sort.FOLDER || it.sort == Deck.Sort.FILE }.map { it.item } else p.items

    override fun opened(p: Pane, i: Item) {
        if (i.path.startsWith(Apps.AT)) { lodger(i, p.path == Sets.CACHE); return }
        if (chosen(p).isNotEmpty() || p.path == Pane.BIN && p.seek == null) { choose(p, i); return }
        when {
            i.dir -> p.go(i.path)
            i.kind.plays -> play(p, i)
            else -> openElsewhere(i)
        }
    }
    /** The menu comes up while the finger is still down, and stays when it lifts (Mechack, 28 Dec 2026). Moving on from there carries it. */
    override fun held(p: Pane, i: Item, x: Float, y: Float) {
        if (p.path == Pane.TWINS || Sets.isApps(p.path)) return
        if (i.path !in chosen(p)) take(p, chosen(p) + i.path); p.reveal(i.path)
        panes?.lift(pool(p).filter { it.path in chosen }.sortedBy { it.path != i.path }, p, x, y)
    }
    override fun hush(p: Pane, yes: Boolean) { if (chosenIn === p) p.hush(yes) }
    override fun together(p: Pane, l: List<Item>) { val s = l.map { it.path }.toSet(); val was = chosen(p); take(p, if (was.containsAll(s)) was - s else was + s) }
    override fun stays(what: List<Item>) = if (what.any { it.from != null }) "Use Put back to take things out of the bin" else what.firstOrNull { ours(it.path) }?.let { "${it.name} is one of the phone's own folders, so it stays where it is" }
    override fun swapped(copy: Item) = Phone.prefer(copy.path)
    override fun setCols(p: Pane, n: Int) = keep(p, look(p, p.path).copy(cols = n), deep(p))
    private fun deep(p: Pane) = looks.own(p.side, p.path)?.second == true
    /** This folder, in this panel. The other panel keeps its own. */
    private fun keep(p: Pane, l: Look, deep: Boolean, at: String = spot(p)) {
        val e = looked.edit()
        if (deep && !p.home) looked.all.keys.filter { it.startsWith(Looks.key(p.side, at) + "/") }.forEach(e::remove)
        e.putString(Looks.key(p.side, at), l.save(deep)).apply(); p.again(); record()
    }
    /** What a panel's order belongs to: the folder it's in, or how its drawer is cut. */
    private fun spot(p: Pane) = if (p.home && p.deck.cut == Deck.Cut.TYPES) Sets.TYPES else p.path

    /** One of the newest, from Home: the others he has are a swipe away, the newest first. */
    override fun seen(p: Pane, i: Item) { val all = (Phone.lots[Sets.PHOTOS]?.all.orEmpty() + Phone.lots[Sets.FILMS]?.all.orEmpty()).filter { !it.path.contains("/Android/") }.sortedByDescending { it.date }.map { it.item() }.ifEmpty { listOf(i) }; play(p, i, all) }
    private fun play(p: Pane, i: Item, of: List<Item> = pool(p)) {
        val l = Order.played(of); val n = l.indexOfFirst { it.path == i.path }; if (n < 0) return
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

    private fun openElsewhere(i: Item, ask: Boolean = false) {
        val go = Intent(Intent.ACTION_VIEW).setDataAndType(Lend.link(this, File(i.path)), Lend.mime(i.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(if (ask) Intent.createChooser(go, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) else go) }.onFailure { say("No app on this phone opens ${i.name}") }
    }
    override fun share(i: Item) = shareAll(listOf(i))
    override fun details(i: Item) = details(listOf(i))
    /** What else can be done with what's open (Mechack, 28 Dec 2026: as Samsung's and Solid Explorer's viewers offer). */
    override fun more(i: Item) = open(i.name) { s ->
        fun go(f: () -> Unit) = { s.dismiss(); host.postDelayed(f, Kit.QUICK + 30); Unit }
        s.body.addView(Card(this).apply {
            row(Row(this@MainActivity, "Rename", onTap = go { rename(i) })); row(Row(this@MainActivity, "Move to a folder", onTap = go { where(listOf(i), null, Hands.Did.MOVED) })); row(Row(this@MainActivity, "Copy to a folder", onTap = go { where(listOf(i), null, Hands.Did.COPIED) }))
            if (i.kind == Kind.IMAGE) { row(Row(this@MainActivity, "Copy the picture", "To paste into a message or a note", onTap = go { clip(i) })); row(Row(this@MainActivity, "Print", onTap = go { Paper.print(this@MainActivity, i) })) }
            row(Row(this@MainActivity, "Open with another app", onTap = go { openElsewhere(i, true) }))
        })
    }
    override fun wall(i: Item) {
        val u = Lend.link(this, File(i.path)); val go = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(u, Lend.mime(i.name)).putExtra("mimeType", Lend.mime(i.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(Intent.createChooser(go, "Use as").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { say("Nothing on this phone sets a wallpaper") }
    }
    private fun clip(i: Item) { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newUri(contentResolver, i.name, Lend.link(this, File(i.path)))); if (Build.VERSION.SDK_INT < 33) say("${i.name} copied, ready to paste") }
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
        val p = panes ?: return; p.low.removeAllViews(); strip?.let { p.low.addView(it, FrameLayout.LayoutParams(-1, -2)) }
        if (strip == null) note?.let { n ->
            p.low.addView(LinearLayout(this).apply {
                tag = "note"; gravity = Gravity.CENTER_VERTICAL; background = rounded(Kit.INK, px(3).toFloat()); setPadding(px(16), 0, px(6), 0); minimumHeight = px(52); elevation = px(6).toFloat()
                addView(text(n.words, 15f, Kit.GROUND, 500).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(0, px(8), 0, px(8)) }, LinearLayout.LayoutParams(0, -2, 1f))
                n.acts.forEach { (w, f) -> addView(text(w, 15f, if (Kit.dark) 0xFF745829.toInt() else 0xFFE2C48E.toInt(), 600).apply { gravity = Gravity.CENTER; setPadding(px(12), 0, px(12), 0); tag = "act"; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); note = null; bars(); f() } }, LinearLayout.LayoutParams(-2, px(48))) }
            }, FrameLayout.LayoutParams(-1, -2))
        }
        p.panes.forEach { q ->
            val on = chosenIn === q; q.bar.removeAllViews(); if (!on) { q.bar.animate().cancel(); q.bar.alpha = 1f }; if (on) q.bar.addView(acts(q), FrameLayout.LayoutParams(-1, -2))
            val v = if (on) View.VISIBLE else View.GONE; if (q.bar.visibility != v) { q.bar.visibility = v; q.withFoot(!on) }; q.requestLayout()
        }
    }

    /** Name, kind, size and date at once; then everything that can be done, with Bin set apart. */
    private fun acts(q: Pane) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = rounded(Kit.SURFACE, px(4).toFloat(), Kit.HAIRLINE, px(1)); elevation = px(8).toFloat(); setPadding(px(4), px(4), px(4), px(6)); isClickable = true
        val l = picked(); val one = l.singleOrNull(); val own = l.any { ours(it.path) }; val all = pool(q).size == l.size; val total = l.sumOf { it.size }; val inBin = q.path == Pane.BIN && q.seek == null
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), 0, 0, 0)
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL
                addView(text(one?.name ?: "${l.size} chosen", 16f, Kit.INK, 500).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                addView(text(if (one != null) listOfNotNull(Words.kind(one), Words.size(one.size).takeIf { one.size > 0 || !one.dir }, if (one.dir) (if (one.count < 0) null else Words.count(one.count, "item")) else Words.day(one.date)).joinToString(", ") else "${Words.size(total)} together", 14f, Kit.MUTED).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(MarkView(context, Mark.CLOSE, "Let go of what's chosen") { clear() }, LinearLayout.LayoutParams(px(50), px(50)))
        })
        fun act(m: Mark, w: String, says: String, red: Boolean = false, on: Boolean = true, flat: Boolean = false, f: () -> Unit) = LinearLayout(context).apply {
            val ink = if (red) Pack.red else Kit.INK; orientation = if (flat) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true; contentDescription = says; alpha = if (on) 1f else .3f
            foreground = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Kit.HAIRLINE), null, rounded(-1, px(2).toFloat()))
            // One that can't be done says why, rather than only looking faint
            setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); if (on) f() else say(stays(l).takeIf { m != Mark.SHARE } ?: "Folders can't be shared, only the files in them") }
            addView(object : View(context) { val z = Paint(); val h = android.graphics.Path(); override fun onDraw(c: Canvas) = MarkView.draw(c, m, width / 2f, height / 2f, 23f * resources.displayMetrics.density, ink, z, h) }, LinearLayout.LayoutParams(px(27), px(26)))
            addView(text(w, 13f, ink, 500).apply { isSingleLine = true; setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP); gravity = Gravity.CENTER; if (flat) setPadding(px(8), 0, 0, 0) }, LinearLayout.LayoutParams(if (flat) -2 else -1, (sp(13f) * 1.45f).toInt()))
        }
        val main = listOfNotNull(
            act(Mark.ALL, if (all) "None" else "All", if (all) "Choose none" else "Choose all") { take(q, if (all) emptySet() else pool(q).map { it.path }.toSet()) },
            if (inBin) act(Mark.HOME, "Put back", "Put back where it was") { val s = picked().map { it.path }.toSet(); clear(); job { hands.putBack(hands.binned().filter { it.file.path in s }) } } else null,
            if (!inBin) act(Mark.MOVE, "Move", "Move to a folder", on = !own) { where(l, q, Hands.Did.MOVED) } else null,
            if (!inBin) act(Mark.COPY, "Copy", "Copy to a folder") { where(l, q, Hands.Did.COPIED) } else null,
            if (!inBin) act(Mark.SHARE, "Share", "Share", on = l.any { !it.dir }) { shareAll(l) } else null,
            act(Mark.INFO, "Details", "Details") { details(l) })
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

    /**
     * What is being done, how far it has got, how long is left, and Stop (Mechack, 28 Dec 2026). Only shown once it
     * has taken long enough to wonder: a move within the phone is over before anyone could read it.
     */
    private inner class Doing(val words: String, val total: Long, val canStop: Boolean = true) : Hands.Watch {
        @Volatile private var over = false; @Volatile private var gone = 0L; @Volatile private var n = 0; @Volatile private var of = 0; @Volatile private var name = ""; private val began = android.os.SystemClock.uptimeMillis(); private var share = 0f
        override val stop get() = stopping
        override fun at(index: Int, of: Int, name: String) { n = index; this.of = of; this.name = name }
        override fun moved(b: Long) { gone += b }
        private val what = text("", 16f, Kit.INK, 500).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }; private val far = text("", 14.5f, Kit.MUTED).apply { isSingleLine = true; fontFeatureSettings = "tnum"; ellipsize = android.text.TextUtils.TruncateAt.END }
        private val line = object : View(this@MainActivity) { val p = Paint(); override fun onDraw(c: Canvas) { p.color = Kit.HAIRLINE; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p); p.color = Kit.CHAMPAGNE; if (total > 0 || of > 1) c.drawRect(0f, 0f, width * share, height.toFloat(), p) else { val t = (android.os.SystemClock.uptimeMillis() % 1400) / 1400f; c.drawRect(width * (t * 1.3f - .3f), 0f, width * t * 1.3f, height.toFloat(), p); postInvalidateOnAnimation() } } }
        val view = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(Kit.SURFACE, px(4).toFloat(), Kit.HAIRLINE, px(1)); elevation = px(9).toFloat(); isClickable = true; clipToOutline = true; tag = "job"
            addView(LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(8), px(4), px(8)); addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(what); addView(far.apply { setPadding(0, px(2), 0, 0) }) }, LinearLayout.LayoutParams(0, -2, 1f)); if (canStop) addView(text("Stop", 15.5f, Kit.CHAMPAGNE, 600).apply { gravity = Gravity.CENTER; setPadding(px(14), 0, px(14), 0); tag = "act"; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); stopping = true; tell() } }, LinearLayout.LayoutParams(-2, px(48))) }); addView(line, LinearLayout.LayoutParams(-1, px(3)))
        }
        private val beat = object : Runnable { override fun run() { if (over) return; if (strip !== view) { strip = view; bars() }; tell(); Reader.main.postDelayed(this, 120) } }
        init { stopping = false; Reader.main.postDelayed(beat, 450) }
        private fun tell() {
            val t = android.os.SystemClock.uptimeMillis() - began; val b = if (total > 0) (gone.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f; val c = if (of > 1) (n.toFloat() / of).coerceIn(0f, 1f) else 0f; share = maxOf(share, if (total > 0) maxOf(b, if (gone == 0L) c else 0f) else c)
            what.text = if (of > 1) "$words ${n + 1} of $of" else words; val left = if (share > .02f && t > 900) ", " + Words.left((t / share * (1 - share)).toLong()) else ""
            far.text = if (stopping) "Stopping" else if (total > 0) "${Words.size(minOf(gone, total))} of ${Words.size(total)}$left" else if (of > 1) name else "Nearly there"; line.invalidate(); record()
        }
        fun done() { over = true; Reader.main.removeCallbacks(beat); if (strip === view) { strip = null; bars() } }
    }
    private var strip: View? = null

    /** Something quick, done off the main thread. */
    private fun job(words: String = "Putting back", f: () -> Hands.Done) { val w = Doing(words, 0, false); working.execute { val r = runCatching(f).getOrElse { Hands.Done(Hands.Did.MOVED, emptyList(), it.message ?: "That couldn't be done") }; runOnUiThread { w.done(); done(r) } } }
    /** Deletes for good, file by file, so it can be seen and stopped. What's left can still be put back. */
    private fun forget(paths: Set<String>?) {
        val total = if (paths == null) Phone.binSize else panes?.panes?.firstOrNull { it.path == Pane.BIN }?.items?.filter { it.path in paths }?.sumOf { it.size } ?: 0L; val w = Doing(if (paths == null) "Emptying the bin" else "Deleting", total)
        working.execute { val b = hands.binned().filter { paths == null || it.file.path in paths }; val was = Phone.free(); hands.forget(b, w); val back = maxOf(0, Phone.free() - was); val cut = stopping; runOnUiThread { w.done(); Phone.after(emptyList()); panes?.panes?.forEach { it.reload() }; say((if (back > 1000) "${Words.size(back)} given back" else if (cut) "Stopped" else "Deleted") + if (cut && back > 1000) ", then stopped" else "") } }
    }

    /** Android, DCIM, Download and the like: other apps look for them by name, so they're never moved, renamed or binned. */
    private fun ours(path: String) = File(path).let { it.parent == Reader.HOME.path && it.name in OWN }

    @Volatile private var stopping = false
    private fun work(did: Hands.Did, what: List<Item>, into: String?, keepers: List<File>? = null) {
        if (what.isEmpty()) return
        if (did != Hands.Did.COPIED) what.firstOrNull { ours(it.path) }?.let { say("${it.name} is one of the phone's own folders, so it stays where it is"); return }
        val files = what.map { File(it.path) }
        val doing = when (did) { Hands.Did.COPIED -> "Copying"; Hands.Did.BINNED -> if (keepers != null) "Checking copies" else "Binning"; else -> "Moving" }; val name = if (what.size == 1) " ${what[0].name}" else ""
        val watch = Doing(doing + name, what.sumOf { it.size })
        working.execute {
            val r = runCatching { if (keepers != null) hands.binCopies(keepers.zip(files), watch) else when (did) { Hands.Did.COPIED -> hands.copy(files, File(into!!), watch); Hands.Did.BINNED -> hands.bin(files, watch); else -> hands.move(files, File(into!!), watch) } }.getOrElse { Hands.Done(did, emptyList(), it.message ?: "That couldn't be done") }
            runOnUiThread { watch.done(); finished(r, into); if (r.steps.isNotEmpty()) panes?.flow(if (did == Hands.Did.BINNED) Pane.BIN else into!!) }
        }
    }

    private fun finished(r: Hands.Done, into: String?) {
        tellPhone(r); if (r.did != Hands.Did.COPIED) carryLooks(r.steps); Phone.after(r.steps)
        // A new name keeps its place in the viewer; what has left the folder leaves the viewer too
        viewer?.let { v -> r.steps.forEach { (f, to) -> v.list.firstOrNull { it.path == f.path }?.let { i -> if (r.did == Hands.Did.RENAMED) v.swap(i, i.copy(path = to.path, name = to.name)) else if (r.did != Hands.Did.COPIED) v.gone(i) } } }
        if (r.did != Hands.Did.COPIED) r.steps.map { it.first.path }.toSet().let { g -> panes?.panes?.forEach { it.without(g) } }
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
        open(if (p.home) p.deck.cut.word else Reader.title(p.path)) { s ->
            val spot = spot(p); fun look() = look(p, spot)
            fun draw() {
                s.body.removeAllViews(); val l = look(); val dp = deep(p)
                s.body.addView(text("Only in the $side panel. The other keeps its own.", 14.5f, Kit.MUTED))
                val bys = if (p.home) listOf(By.NAME, By.DATE, By.SIZE) else listOfNotNull(By.NAME, By.DATE, By.TAKEN.takeIf { p.items.any { it.taken > 0 } || l.by == By.TAKEN }, By.SIZE, By.TYPE)
                val short = mapOf(By.NAME to "Name", By.DATE to if (By.TAKEN in bys) "Changed" else "Date", By.TAKEN to "Taken", By.SIZE to "Size", By.TYPE to "Type")
                s.body.part("Sort by", Segmented(this, bys.map { short.getValue(it) }, bys.indexOf(l.by).coerceAtLeast(0)) { keep(p, look().copy(by = bys[it], up = Look.natural(bys[it])), deep(p)); draw() })
                val ends = when (l.by) { By.NAME, By.TYPE -> "A to Z" to "Z to A"; By.SIZE -> "Smallest first" to "Largest first"; else -> "Oldest first" to "Newest first" }
                s.body.part("Order", Segmented(this, listOf(ends.first, ends.second), if (l.up) 0 else 1) { keep(p, look().copy(up = it == 0), deep(p)) })
                if (!p.home) s.body.part("Headings", Segmented(this, listOf("By " + when (l.by) { By.NAME -> "letter"; By.SIZE -> "size"; By.TYPE -> "type"; else -> "date" }, "None"), if (l.group) 0 else 1) { keep(p, look().copy(group = it == 0), deep(p)) })
                if (!p.home) s.body.part("Columns, or pinch with two fingers", Segmented(this, (1..Look.MOST).map { if (it > 1) "$it" else "List" }, p.across.coerceIn(1, Look.MOST) - 1) { setCols(p, it + 1) })
                s.body.addView(Card(this).apply {
                    if (!p.home && p.real) row(Row(this@MainActivity, "Use for the folders inside too", "In this panel", Toggle(this@MainActivity, dp) { keep(p, look(), it) }))
                    row(Row(this@MainActivity, "Show hidden files and folders", "Faintly, among the others", Toggle(this@MainActivity, hidden) { hide(!it) }))
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20) })
            }
            draw()
        }
    }
    private fun hide(yes: Boolean) { prefs.edit().putBoolean("hidden", !yes).apply(); panes?.panes?.forEach { it.reload() }; record() }

    /** New, in the folder being looked at; from the first page, the bin or a search, on the phone itself. */
    override fun make(p: Pane) {
        val into = if (!p.real || p.seek != null) Reader.HOME.path else p.path; var file = false
        ask("New", "", "Make it", above = { b -> b.addView(text("In ${Reader.title(into)}", 14.5f, Kit.MUTED).apply { setPadding(0, 0, 0, px(12)) }); b.addView(Segmented(this, listOf("Folder", "Text file"), 0) { file = it == 1 }, LinearLayout.LayoutParams(-1, -2)) }) { n ->
            val r = if (file) hands.note(File(into), n) else hands.make(File(into), n); done(r); r.steps.firstOrNull()?.let { (_, f) -> panes?.postDelayed({ if (p.home) { if (p.depth == 0) p.pull(true); p.took(f.path) } else p.bring(f.path) }, 420) }
        }
    }

    /** The bin's and the copies' own button, at their head. */
    override fun headAct(p: Pane) {
        if (p.path == Pane.BIN) sure("Empty the bin for good?") { clear(); forget(null) }
        else if (p.path == Sets.CACHE) { was = Phone.free(); @Suppress("DEPRECATION") runCatching { startActivityForResult(Intent(android.os.storage.StorageManager.ACTION_CLEAR_APP_CACHE), CACHE) }.onFailure { say("This phone doesn't let a file app clear it. Tap an app to clear its own") } }
        else Phone.twins.flatMap { g -> g.drop(1).map { g[0] to it } }.let { l -> work(Hands.Did.BINNED, l.map { it.second.item() }, null, l.map { File(it.first.path) }) }
    }
    private var was = 0L
    @Deprecated("Android's own answer") override fun onActivityResult(ask: Int, answer: Int, i: Intent?) { @Suppress("DEPRECATION") super.onActivityResult(ask, answer, i); if (ask == CACHE && answer == RESULT_OK) { val back = maxOf(0L, Phone.free() - was); Phone.apps(); panes?.panes?.forEach { it.reload() }; say(if (back > 1_000_000) "${Words.size(back)} given back" else "Cleared. It was already nearly empty") } }

    /** Before any app can be weighed: what's asked for, why, and where. */
    override fun allow() = open("Weigh the apps") { s ->
        s.body.addView(text("To show each app's cache, and which ones you no longer open, Schedario needs Android's \"Usage access\". It's used for nothing else, and nothing leaves the phone.", 16f, Kit.INK).apply { setPadding(0, 0, 0, px(10)) })
        s.body.addView(text("If Schedario is greyed out there, open its App info, tap the three dots and choose \"Allow restricted settings\" first.", 14.5f, Kit.MUTED).apply { setPadding(0, 0, 0, px(18)) })
        s.body.addView(primary("Allow access") { s.dismiss(); lodgers = true; runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName"))) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } } })
    }
    /** One app from Clear out. Android itself asks before removing anything. */
    private fun lodger(i: Item, cache: Boolean) {
        val pkg = i.path.removePrefix(Apps.AT); val a = Apps.all.firstOrNull { it.pkg == pkg } ?: return; val at = Uri.parse("package:$pkg")
        fun info() { lodgers = true; runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, at)) } }
        if (cache) { info(); return }
        open(a.name) { s ->
            listOf("Size" to "${Words.size(a.size)}, ${Phone.share(a.size)} of the phone", "Cache" to Words.size(a.cache), "Last opened" to (if (a.used > 0) Words.day(a.used) else "No record of it"), "Installed" to Words.day(a.since)).forEach { (k, v) -> s.body.fact(k, v) }
            s.body.addView(LinearLayout(this).apply { addView(primary("App info", filled = false) { s.dismiss(); info() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) }); addView((primary("Uninstall", filled = false) { s.dismiss(); lodgers = true; runCatching { startActivity(Intent(Intent.ACTION_DELETE, at)) } } as android.widget.TextView).apply { setTextColor(Pack.red) }, LinearLayout.LayoutParams(0, -2, 1f)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        }
    }
    private fun LinearLayout.fact(a: String, b: String) { addView(LinearLayout(context).apply { setPadding(0, px(11), 0, px(11)); addView(text(a, 15.5f, Kit.MUTED), LinearLayout.LayoutParams(px(96), -2)); addView(text(b, 15.5f, Kit.INK).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f)) }); addView(View(context).apply { setBackgroundColor(Kit.HAIRLINE) }, LinearLayout.LayoutParams(-1, px(1))) }

    /** The one thing here that can't be undone is asked about in so many words. */
    private fun sure(what: String, then: () -> Unit) = open(what) { s ->
        s.body.addView(text("This can't be undone.", 16f, Kit.MUTED).apply { setPadding(0, 0, 0, px(18)) })
        s.body.addView(LinearLayout(this).apply {
            addView(primary("Keep", filled = false) { s.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) })
            addView((primary("Delete", filled = false) { s.dismiss(); then() } as android.widget.TextView).apply { setTextColor(Pack.red) }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    /** Where to: the other panel's folder in one tap, or any folder on the phone a step at a time. */
    private fun where(l: List<Item>, q: Pane?, did: Hands.Did) {
        val not = l.map { it.path }.toSet(); val word = if (did == Hands.Did.COPIED) "Copy" else "Move"; var at = Reader.HOME.path
        val other = panes?.panes?.firstOrNull { it !== q }?.takeIf { !it.home && it.real && it.path != l[0].path.substringBeforeLast('/') && not.none { n -> it.path == n || it.path.startsWith("$n/") } }?.path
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
    private fun details(l: List<Item>) {
        if (l.isEmpty()) return; val one = l.singleOrNull(); val s = Phone.snap; val inside = l.flatMap { i -> if (i.dir) s?.under(i.path).orEmpty().map { it.item() } else listOf(i) }; val total = l.sumOf { it.size }
        val r = ArrayList<Pair<String, String>>()
        if (one != null) {
            r += "Type" to Words.kind(one) + Kind.ending(one.name).let { if (one.dir || it.isEmpty() || one.kind == Kind.PDF) "" else " (${it.uppercase()})" }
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
            r.forEach { (a, b) -> sh.body.fact(a, b) }
            if (l.none { it.from != null }) sh.body.addView(LinearLayout(this).apply {
                val still = l.none { ours(it.path) }; if (still) l.all { it.hidden }.let { h -> addView(primary(if (h) "Show" else "Hide", filled = false) { sh.dismiss(); clear(); val f = l.map { File(it.path) }; job(if (h) "Showing" else "Hiding") { if (h) hands.show(f) else hands.hide(f) } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) }) }
                if (one != null && still) addView(primary("Rename", filled = false) { sh.dismiss(); host.postDelayed({ rename(one) }, Kit.QUICK + 30) }, LinearLayout.LayoutParams(0, -2, 1f))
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
                        gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, px(10)); addView(How(context, k, front), LinearLayout.LayoutParams(px(104), px(78)))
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
                    row(Row(this@MainActivity, "Show hidden files and folders", "Names that start with a dot, mostly the phone's own", Toggle(this@MainActivity, hidden) { hide(!it) }))
                    row(Row(this@MainActivity, "Both panels on the turned cover", "Side by side when the phone is folded and on its side", Toggle(this@MainActivity, prefs.getBoolean("split", false)) { prefs.edit().putBoolean("split", it).apply(); panes?.split = it }))
                })
            }
            draw()
        }
    }

    /** The finishes, A to Z, each as a pack of cards. */
    private fun finishes(then: () -> Unit) = LinearLayout(this).apply {
        val d = resources.displayMetrics.density
        Front.entries.sortedBy { it.word }.forEachIndexed { k, f ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; isFocusable = true; contentDescription = f.word + if (f == front) ", in use" else ""
                addView(object : View(context) { override fun onDraw(c: Canvas) = Pack.sample(c, RectF(0f, 4 * d, width.toFloat(), 52 * d), f, d) }, LinearLayout.LayoutParams(-1, px(60)))
                addView(text(f.word, 14.5f, if (f == front) Kit.CHAMPAGNE else Kit.INK, if (f == front) 600 else 500).apply { isSingleLine = true; setPadding(0, px(4), 0, px(6)) }, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); prefs.edit().putString("front", f.name).apply(); wear(); then() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (k > 0) marginStart = px(8) })
        }
    }
    private fun wear() { panes?.panes?.forEach { it.dress() }; record() }

    /** The five gestures, drawn in the app's own cards. */
    private class How(c: android.content.Context, val n: Int, val f: Front) : View(c) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val q = android.graphics.Path(); private val l = listOf(0xFF6FA0BE, 0xFFF0BE84, 0xFFA9C4B6).map { Layer(.3f, it.toInt()) }
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            c.save(); c.scale(width / 104f, height / 78f); c.clipRect(0f, 0f, 104f, 78f); p.style = Paint.Style.FILL; p.color = Kit.GROUND; c.drawRect(0f, 0f, 104f, 78f, p)
            fun pack(y: Float, t: Float, dip: Float = 0f) { Pack.body(c, 0f, 92f, y, t, "how", f, l, 1f, 1f, dip); Pack.edge(c, 0f, 92f, y, 1f, Kit.CHAMPAGNE, 1f, dip) }
            fun finger(x: Float, y: Float, r: Float = 9f) { p.style = Paint.Style.FILL; p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .34f); c.drawCircle(x, y, r, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = Kit.CHAMPAGNE; c.drawCircle(x, y, r, p) }
            fun stroke(vararg v: Float) { q.rewind(); q.moveTo(v[0], v[1]); for (i in 2 until v.size step 2) q.lineTo(v[i], v[i + 1]); p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = Kit.CHAMPAGNE; c.drawPath(q, p) }
            when (n) {
                0 -> { pack(34f, 18f); pack(56f, 9f); pack(68f, 5f); finger(46f, 26f); stroke(66f, 26f, 66f, 10f); stroke(61f, 15f, 66f, 10f, 71f, 15f) }
                1 -> { pack(22f, 24f); Pack.lights(c, 92f, 22f, 3, 1f, 1f); pack(62f, 5f); Pack.lights(c, 92f, 62f, 1, 1f, 1f) }
                2 -> { pack(20f, 3f); pack(40f, 3f); finger(36f, 38f, 11f); p.style = Paint.Style.FILL; p.color = Kit.SURFACE; c.drawRect(8f, 56f, 96f, 74f, p); p.color = Kit.CHAMPAGNE; for (x in 0..3) c.drawRect(16f + x * 16, 63f, 24f + x * 16, 65f, p); p.color = Pack.red; c.drawRect(82f, 63f, 90f, 65f, p) }
                3 -> { pack(50f, 16f, 9f); p.style = Paint.Style.FILL; p.color = Kit.CHAMPAGNE; c.save(); c.rotate(-6f, 46f, 24f); c.drawRect(35f, 13f, 57f, 35f, p); c.restore(); stroke(46f, 40f, 46f, 52f) }
                else -> { p.style = Paint.Style.FILL; p.color = Kit.CHAMPAGNE; c.drawRect(10f, 14f, 24f, 16f, p); c.drawRect(10f, 45f, 24f, 47f, p); p.color = com.cerniera.kit.withAlpha(Kit.CHAMPAGNE, .24f); for (y in 0..1) for (x in 0..2) c.drawRect(10f + x * 25, 20f + y * 31, 33f + x * 25, 40f + y * 31, p); for (y in 0..4) { p.color = Kit.CHAMPAGNE; c.drawRect(92f, 26f + y * 5, 100f, 27.5f + y * 5, p) } }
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
        fun at(k: String) = i?.getStringExtra(k)?.let { when (it) { "home", "folders" -> Reader.HOME.path; "bin" -> Pane.BIN; "copies" -> Pane.TWINS; else -> if (Sets.has(it)) it else File(Reader.HOME, it).path } }
        listOf("left" to panes?.left, "right" to panes?.right).forEach { (k, q) -> at(k)?.let { w -> q?.go(w, false); if (i?.getStringExtra(k) == "home") q?.pull(false, false) }; i?.getStringExtra("$k-cut")?.let { c -> q?.go(Reader.HOME.path, false); q?.cut(Deck.Cut.valueOf(c)); q?.pull(true, false) } }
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
                    .put("viewer", viewer?.item?.name ?: "").put("acts", org.json.JSONObject().also { a -> fun look(v: View) { if (v.tag == "act") a.put((v as android.widget.TextView).text.toString(), box(v)); if (v is android.view.ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k)) }; look(p.low) }).put("job", strip != null).put("menu", p.panes.any { it.bar.visibility == View.VISIBLE && it.bar.alpha > .9f })
                o.put("panes", org.json.JSONArray(p.panes.map { q -> val at = IntArray(2); q.getLocationInWindow(at); val b = q.listBox
                    val seen = if (q.openNow) q.cells().mapNotNull { c -> c.item?.name?.let { it to box(c) } } else if (q.depth == 0) emptyList() else q.deck.rows.indices.mapNotNull { k -> q.deck.getChildAt(k)?.let { q.deck.rows[k].item.name to box(it) } }
                    org.json.JSONObject().put("path", q.path.removePrefix(Reader.HOME.path)).put("way", if (q.home && q.seek == null) "CARDS" else q.way().name).put("depth", q.depth).put("cut", q.deck.cut.name).put("heads", org.json.JSONArray(q.groups.orEmpty().map { it.name })).put("tray", box(q.tray)).put("bin", q.tray.isOn).put("cols", q.across).put("by", (if (q.home) look(q, spot(q)) else q.look).by.name).put("box", box(q)).put("open", q.openNow)
                        .put("list", org.json.JSONArray(listOf(at[0] + b.left, at[1] + b.top, at[0] + b.right, at[1] + b.bottom))).put("items", org.json.JSONArray(pool(q).take(120).map { it.name })).put("cells", org.json.JSONArray(seen.map { (n, x) -> org.json.JSONObject().put("name", n).put("box", x) })) }))
                // Every word and button to be seen, the topmost last, so a tap goes where a finger would
                val says = org.json.JSONObject(); val small = org.json.JSONArray()
                fun read(v: View) { if (v.visibility != View.VISIBLE || v.alpha < .05f || v.width == 0) return; val t = v.contentDescription?.toString() ?: (v as? android.widget.TextView)?.text?.toString(); if (!t.isNullOrEmpty()) { says.put(t, box(v)); if (v.isClickable && v.isShown && (v.width < px(48) || v.height < px(48))) small.put("$t ${(v.width / resources.displayMetrics.density).toInt()}x${(v.height / resources.displayMetrics.density).toInt()}") }; if (v is android.view.ViewGroup) for (k in 0 until v.childCount) read(v.getChildAt(k)) }
                read(window.decorView); o.put("says", says).put("small", small).put("faults", faults())
                val f = File(filesDir, "layout.json.new"); f.writeText(o.toString()); f.renameTo(File(filesDir, "layout.json"))
            }
        }, wait)
    }

    /** Words cut short, squeezed or running off what holds them, found from the page itself and not by eye (claude/every-phone.md). Names of files may be shortened; the app's own words never. */
    private fun faults(): org.json.JSONArray {
        val out = org.json.JSONArray(); val names = panes?.panes?.flatMap { q -> pool(q).map { it.name } + Reader.title(q.path) }.orEmpty().toSet()
        fun look(v: View, rolls: Boolean) {
            if (v.visibility != View.VISIBLE || v.alpha < .3f || v.width == 0) return
            if (v is android.widget.TextView && v !is android.widget.EditText && !v.text.isNullOrEmpty() && v.text.toString() !in names) {
                val l = v.layout; val t = v.text.toString().take(30); if (l != null) { if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) out.put("$t is cut short"); if (l.lineCount == 1 && l.getLineWidth(0) > v.width - v.paddingLeft - v.paddingRight + 2) out.put("$t is wider than its place"); if (l.height + v.paddingTop + v.paddingBottom > v.height + 3) out.put("$t is taller than its place") }
                val r = android.graphics.Rect(); if (!rolls && (!v.getGlobalVisibleRect(r) || r.width() < v.width - 2 || r.height() < v.height - 2)) out.put("$t is partly hidden")
            }
            if (v is android.view.ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k), rolls || v is android.widget.ScrollView || v is android.widget.AbsListView)
        }
        look(window.decorView, false); panes?.panes?.forEach { if (it.visibility == View.VISIBLE && it.crowded) out.put("Home runs under the bin"); if (it.visibility == View.VISIBLE && it.touching) out.put("The cuts run into the finish") }; return out
    }

    companion object {
        private val HOW = listOf(
            "Pull the drawer up" to "Your folders spread out. Run a finger down them, or along the handle, and each parts to show what's inside. Push an open one's edge back up to shut it.",
            "Read the edges" to "A pack is as thick as what it holds, all on one scale. Its lights say how lately it changed: four for today, three this week, two this month, one this season.",
            "Hold for the menu" to "It's there while you hold and stays when you let go. Details is where you rename and hide.",
            "Carry it to a folder" to "Hold, then move. Wait over a folder and it opens. The outer edge goes up a folder, the inner one to the other panel, and the bin comes up to meet you.",
            "Find your place" to "Headings follow the order: tap one to choose all under it. Hold the handle at the side to run through. Pinch for columns.")
        private val OWN = setOf("Android", Environment.DIRECTORY_ALARMS, Environment.DIRECTORY_AUDIOBOOKS, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_NOTIFICATIONS, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_PODCASTS, Environment.DIRECTORY_RECORDINGS, Environment.DIRECTORY_RINGTONES)
        private const val CACHE = 41
        private val working = Executors.newSingleThreadExecutor { Thread(it, "hands") }
    }
}
