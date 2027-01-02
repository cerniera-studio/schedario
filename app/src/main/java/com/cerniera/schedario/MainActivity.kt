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
 * Every folder is made of what it holds: leaves for photographs, turned metal for films, paper for documents, each
 * cut its own way (from the design he approved on 31 Dec 2026). Two panels, each with its own order for each folder,
 * and a swipe between them on the cover. Files stay on the phone: the app has no internet permission. Every move,
 * copy, new name and bin goes through [Hands] and can be undone.
 */
class MainActivity : Activity(), Pane.Host, Panes.Calls, Viewer.Calls, Side.Calls {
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
    /** Choosing belongs to one panel, so the other is still free to be walked to where things are going. Set while anything is, or may be, chosen. */
    private var chosenIn: Pane? = null; private var chosenAt = ""
    /** Night first, as it was approved; Day, or as the phone, in Settings. */
    private var ground: String get() = prefs.getString("light", null) ?: "night"; set(v) { prefs.edit().putString("light", v).apply() }
    override val kept get() = prefs.getString("kept", "")!!.split("\n").filter { it.isNotEmpty() }
    private fun keepAll(l: List<String>) = prefs.edit().putString("kept", l.distinct().joinToString("\n")).apply()

    private val allowed get() = Environment.isExternalStorageManager()

    // ---- Coming and going -------------------------------------------------------------------------

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Crash.show(this, "Schedario")) return
        window.setDecorFitsSystemWindows(false)
        host = FrameLayout(this); setContentView(host)
        Skin.start(this); light(); build(s != null)
        if (!BuildConfig.DEBUG) return
        opened(intent)
    }
    override fun onDestroy() { walking = false; super.onDestroy() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); if (BuildConfig.DEBUG) opened(i) }

    override fun onResume() {
        super.onResume()
        if (!::host.isInitialized) return
        if (allowed != (panes != null)) build(false) else if (!asked && panes != null) { panes?.panes?.forEach { it.wake() }; Phone.read(); if (lodgers) { lodgers = false; Phone.apps() } }
        asked = false; up = true; lean()
    }
    override fun onPause() {
        super.onPause(); viewer?.pause(); up = false; lean()
        panes?.let { p -> places(p); p.panes.forEach { it.rest() } }
    }
    private fun places(p: Panes) = prefs.edit().putString("at0", p.left.path).putString("at1", p.right.path).putInt("now", p.now).apply()

    /** The light on the folders follows the phone, and only while Home can be seen. */
    private var up = false; private val tilt by lazy { Tilt(this, { display?.rotation ?: 0 }) { panes?.homes?.forEach { it.start.lean() } } }
    private fun lean() = tilt.listen(up && viewer == null && !still && panes?.homes?.isNotEmpty() == true)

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
        host.setBackgroundColor(Tint.ground); marks()
    }
    /** The phone's own marks at the top stay readable: a page's head is dark by day too. */
    private fun marks() {
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (Kit.dark || viewer != null || panes?.panes?.filter { it.visibility == View.VISIBLE && it.top == 0 }?.all { !it.bare } == true) 0 else bars, bars)
    }

    private fun rebuild() { val v = viewer; panes?.let { p -> places(p); p.panes.forEach { it.rest() } }; chosen = emptySet(); chosenIn = null; naming = null; build(true); if (v != null) { host.removeView(v); host.addView(v) } }

    /** [asWas] false: opened afresh, the panel he sees first is Home; after a fold, a change of light or Android's own tidying, everything is as he left it. */
    private fun build(asWas: Boolean) {
        panes?.let { host.removeView(it) }; panes = null; host.findViewWithTag<View>("ask")?.let { host.removeView(it) }
        note = null
        if (!allowed) { host.addView(ask(), 0, FrameLayout.LayoutParams(-1, -1)); host.requestApplyInsets(); return }
        val p = Panes(this, this, this, this); panes = p; p.panes.forEach { it.start.tilt = tilt }
        p.said = { say(it) }; strip = null; p.split = prefs.getBoolean("split", false); p.two = prefs.getBoolean("two", false)
        host.addView(p, 0, FrameLayout.LayoutParams(-1, -1))
        fun kept(k: String) = prefs.getString(k, null)?.takeIf { it == Pane.START || it == Pane.BIN || Sets.known(it) || File(it).isDirectory }
        Phone.start(this, hands, binAt); val wide = resources.configuration.let { it.screenWidthDp >= 600 && it.screenHeightDp >= 480 } && p.two
        // Home greets him in the panel he sees first; the other is where he left it, or among the folders
        listOf(p.left to "at0", p.right to "at1").forEach { (q, k) -> val first = q === (if (wide) p.left else p.right); val at = if (first && !asWas) Pane.START else kept(k) ?: if (first) Pane.START else Reader.HOME.path; if (at != Pane.START) q.go(at, false, false) }
        p.panes.forEach { it.wake() }; if (asWas && prefs.getInt("now", 1) == 0) p.settle(0)
        p.requestApplyInsets(); bars(); backs(); lean()
        Phone.heard = { panes?.let { q -> q.panes.forEach { it.heard() }; q.tell() }; record() }; Phone.read()
        // Halves of any copy the phone cut short last time; the originals still stand
        working.execute { p.panes.map { File(it.path) }.distinct().forEach(hands::tidy) }
    }

    /** The first open: what is needed, why, and what is never done with it. */
    private fun ask(): View {
        val wide = resources.configuration.let { it.screenWidthDp >= 600 && it.screenHeightDp < 480 }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(28), px(20), px(28), px(20)) }
        val three = object : View(this) { override fun onDraw(c: Canvas) { val d = resources.displayMetrics.density; val w = (width / d - 28) / 3; c.scale(d, d); c.translate(0f, 8f); listOf(Skin.PHOTOS, Skin.MUSIC, Skin.DOCUMENTS).forEach { Folder.draw(c, w, w * .86f, it, null); c.translate(w + 14, 0f) } } }
        if (!wide) col.addView(three, LinearLayout.LayoutParams(-1, px(126)).apply { bottomMargin = px(24) })
        col.addView(text("Schedario", 44f, Tint.ink, displayFace = true))
        col.addView(text("To show and move your files, it needs Android's \"All files access\". Turn it on for Schedario on the next screen, then come back.", 17f, Tint.ink), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
        col.addView(text("Your files stay on this phone. Schedario has no access to the internet.", 15f, Tint.mute), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10); bottomMargin = px(26) })
        col.addView(Pill(this, "Allow access", null, Pill.How.FOIL, 54, 16.5f) { asked = true; runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } } }, LinearLayout.LayoutParams(-2, -2))
        return android.widget.ScrollView(this).apply {
            tag = "ask"; isFillViewport = true
            addView(FrameLayout(context).apply { addView(col, FrameLayout.LayoutParams(minOf(px(460), resources.displayMetrics.widthPixels), -2, Gravity.CENTER)) })
            setOnApplyWindowInsetsListener { v, i -> val b = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()); v.setPadding(b.left, b.top, b.right, b.bottom); i }
        }
    }

    // ---- Back ----------------------------------------------------------------------------------------

    private var back: OnBackInvokedCallback? = null
    /** Back closes what is open, then puts down what is chosen or in hand, then goes back a page; only from Home does it leave. */
    private fun canGoBack() = viewer != null || sheet != null || chosenIn != null || clip != null || naming != null || panes?.here?.atHome == false
    private fun goBack(): Boolean {
        sheet?.let { it.dismiss(); return true }; viewer?.let { it.back(); return true }
        if (naming != null) { unname(); return true }; if (chosenIn != null) { clear(); return true }
        val p = panes?.here ?: return false; if (p.atHome) { if (clip == null) return false; clip = null; bars(); return true }; up(p); return true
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

    override fun chosen(p: Pane) = if (p.piling) pile else if (chosenIn === p) chosen else emptySet()
    override fun choosing(p: Pane) = p.piling || chosenIn === p
    override fun look(p: Pane, path: String) = if (path == Pane.BIN || path == Sets.RECENT) Look() else if (path == Sets.KEPT) Look(By.NAME, true) else if (Sets.isApps(path)) Look(By.SIZE) else looks.of(p.side, path) ?: Look.first(path, Reader.HOME.path)
    override fun changed(p: Pane) {
        // What was chosen in a folder is let go of when the folder is left
        if (chosenIn === p && chosenAt != p.path + p.seek) clear()
        // So is what was chosen to go, once neither panel is making room
        if (panes?.panes?.none { it.piling } == true) { pile = emptySet(); went = null }
        if (p.seek == null && (p.real && p.path != Reader.HOME.path || p.path.startsWith(Sets.TYPES) && p.path != Sets.ALL_APPS) && been.firstOrNull() != p.path) { been = (listOf(p.path) + been.filter { it != p.path }).take(5); prefs.edit().putString("been", been.joinToString("\n")).apply() }
        panes?.tell(); docks(); backs(); marks(); lean(); record()
    }
    private var been: List<String> by object : kotlin.properties.ReadWriteProperty<Any?, List<String>> { private var l: List<String>? = null; override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = l ?: prefs.getString("been", "")!!.split("\n").filter { it.isNotEmpty() }.also { l = it }
    override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: List<String>) { l = value } }
    override fun last(p: Pane) = been.firstOrNull { it != p.path && (Sets.known(it) || File(it).isDirectory) }

    // ---- Making room ---------------------------------------------------------------------------------------------

    /** What's chosen to go: one pile, whichever of Make room's pages it was chosen on. */
    override var pile: Set<String> = emptySet(); private set
    /** What has gone from it to the bin and can still be had back, or freed for good. */
    private class Went(val steps: List<Pair<File, File>>, val size: Long, val seen: List<android.graphics.Bitmap>)
    private var went: Went? = null
    override val just get() = went?.size ?: 0L
    private fun piled() = if (pile.isEmpty()) emptyList() else Phone.room.values.flatten().filter { it.path in pile }
    private fun heap(s: Set<String>) { pile = s; panes?.panes?.forEach { if (it.piling) it.refresh() }; docks(); record() }
    private fun making(q: Pane) {
        val l = piled(); val w = went; if (l.isNotEmpty()) q.dock.making(Words.size(l.sumOf { it.size }), "${Words.count(l.size, "file")} chosen", true, listOf(Dock.Do.CLEAR))
        else if (w != null) q.dock.making(Words.size(w.size), "in the bin, not free yet", false, listOf(Dock.Do.UNCLEAR, Dock.Do.FREE)) else q.dock.making("", "Tap or slide over what can go", false, listOf(Dock.Do.ALL))
    }
    /** To the bin. A copy goes only once it has been read against the one that's kept. */
    private fun clearOut(p: Pane) {
        val l = piled(); val ps = panes ?: return; if (l.isEmpty()) return; val kept = Phone.twins.flatMap { g -> g.drop(1).map { it.path to g[0].path } }.toMap(); val (c, o) = l.partition { it.path in kept }; val size = l.sumOf { it.size }; val a = IntArray(2); ps.getLocationInWindow(a)
        val seen = if (p.inRoom) p.den.going(a) else p.cells().filter { it.item?.path in pile }.mapNotNull { v -> Reader.near(v.item!!)?.let { b -> val z = IntArray(2); v.getLocationInWindow(z); val s = minOf(v.width, v.height).toFloat(); val x = (z[0] - a[0]).toFloat(); val y = (z[1] - a[1]).toFloat(); b to RectF(x, y, x + s, y + s) } }
        if (!still && seen.isNotEmpty()) ps.fall = Fall(seen, android.graphics.PointF(p.x + p.dock.left + p.dock.width / 2f, p.y + p.dock.top + 24 * resources.displayMetrics.density), resources.displayMetrics.density)
        val watch = Doing(if (c.isEmpty()) "Binning" else "Checking copies", size)
        working.execute {
            val r = runCatching { val x = if (c.isEmpty()) Hands.Done(Hands.Did.BINNED, emptyList()) else hands.binCopies(c.map { File(kept.getValue(it.path)) to File(it.path) }, watch); if (x.problem == "Stopped" || o.isEmpty()) x else hands.bin(o.map { File(it.path) }, watch).let { y -> Hands.Done(Hands.Did.BINNED, x.steps + y.steps, x.problem ?: y.problem) } }.getOrElse { Hands.Done(Hands.Did.BINNED, emptyList(), it.message ?: "That couldn't be done") }
            runOnUiThread {
                watch.done(); val g = r.steps.map { it.first.path }.toSet(); val was = went; if (g.isNotEmpty()) went = Went(was?.steps.orEmpty() + r.steps, just + l.filter { it.path in g }.sumOf { it.size }, (seen.map { it.first } + was?.seen.orEmpty()).take(8)); pile = pile - g
                tellPhone(r); Phone.drop(g); Phone.after(r.steps); panes?.panes?.forEach { it.without(g); it.reload() }; if (r.problem != null) say(r.problem) else { note = null; bars() }; record()
            }
        }
    }

    override fun turned() { panes?.tell(); backs(); marks(); lean(); record() }
    override fun up(p: Pane) { if (p.seek != null) p.endFind() else p.up() }

    /** What can be chosen in a panel, in the order it's shown. */
    private fun pool(p: Pane) = p.items.filter { !Sets.known(it.path) }

    override fun opened(p: Pane, i: Item) {
        if (i.path.startsWith(Apps.AT)) { lodger(i, p.path == Sets.CACHE); return }
        if (choosing(p) || p.path == Pane.BIN && p.seek == null) { choose(p, i); return }
        when {
            i.dir -> p.go(i.path)
            clip != null -> say(if (p.real) "Put them here, or open a folder" else "Open a folder to put them in")
            i.kind.plays -> play(p, i)
            else -> openElsewhere(i)
        }
    }
    /** Held, a file is chosen and what can be done with it comes up while the finger is still down. Moving on from there carries it. */
    override fun look(p: Pane, i: Item, of: List<Item>) { host.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); if (i.kind.plays) play(p, i, of) else openElsewhere(i) }
    override fun lodge(i: Item, cache: Boolean) = lodger(i, cache)
    override fun held(p: Pane, i: Item, x: Float, y: Float) {
        if (p.piling || Sets.isApps(p.path) || clip != null) return
        if (i.path !in chosen(p)) take(p, chosen(p) + i.path); p.reveal(i.path)
        panes?.lift(pool(p).filter { it.path in chosen }.sortedBy { it.path != i.path }, p, x, y)
    }
    override fun rubbed(p: Pane, s: Set<String>) = take(p, s)
    override fun together(p: Pane, l: List<Item>) { if (clip != null) return; val s = l.map { it.path }.toSet(); val was = chosen(p); take(p, if (was.containsAll(s)) was - s else was + s) }
    override fun stays(what: List<Item>) = if (what.any { it.from != null }) "Use Put back to take things out of the bin" else what.firstOrNull { ours(it.path) }?.let { "${it.name} is one of the phone's own folders, so it stays where it is" }
    override fun swapped(copy: Item) = Phone.prefer(copy.path)

    // ---- The rail, and the dock -------------------------------------------------------------------------------

    override fun go(to: String) { val p = panes?.here ?: return; clear(); p.go(to) }
    override fun settings() { panes?.here?.let { settings(it) } }
    override fun empty() = sure("Empty the bin for good?", "This frees ${Words.size(Phone.binSize)}. What's in it can't be brought back.") { clear(); forget(null) }

    override fun did(p: Pane, a: Dock.Do) {
        val l = if (chosenIn === p) picked() else emptyList()
        when (a) {
            Dock.Do.HOME -> { clear(); p.go(Pane.START) }; Dock.Do.FIND -> { clear(); p.find() }; Dock.Do.KEPT -> { clear(); p.go(Sets.KEPT) }; Dock.Do.NEW -> make(p)
            Dock.Do.OTHER, Dock.Do.SPLIT -> panes?.let { q -> if (!q.broad) q.settle(1 - p.side) else { val on = !q.two; prefs.edit().putBoolean("two", on).apply(); q.two = on; val o = q.panes[1 - p.side]; if (on && o.atHome && p.atHome) o.go(Reader.HOME.path, false) } }
            Dock.Do.CHOOSE -> if (clip != null) say("Put these down first") else { if (p.atHome) p.go(Reader.HOME.path); take(p, emptySet()) }
            Dock.Do.LAST -> last(p)?.let { clear(); p.go(it) }; Dock.Do.SORT -> sort(p)
            Dock.Do.UNPICK -> heap(emptySet()); Dock.Do.CLEAR -> clearOut(p); Dock.Do.UNCLEAR -> went?.let { w -> went = null; undo(Hands.Done(Hands.Did.BINNED, w.steps)); docks(); panes?.panes?.forEach { if (it.inRoom) it.den.marks() } }
            Dock.Do.FREE -> went?.let { w -> sure("Delete ${if (w.steps.size == 1) w.steps[0].first.name else Words.count(w.steps.size, "file")} for good?", "This frees ${Words.size(w.size)}. ${if (w.steps.size == 1) "It" else "They"} can't be brought back.") { forget(w.steps.map { it.second.path }.toSet()) } }
            Dock.Do.DONE -> clear(); Dock.Do.ALL -> if (p.piling) heap(pile + pool(p).map { it.path }) else take(p, if (pool(p).size == l.size) emptySet() else pool(p).map { it.path }.toSet())
            Dock.Do.RENAME -> if (l.any { ours(it.path) }) say(stays(l)!!) else name(p, l)
            Dock.Do.MOVE, Dock.Do.COPY -> if (a == Dock.Do.MOVE && l.any { ours(it.path) }) say(stays(l)!!) else { clip = Clip(l, a == Dock.Do.COPY); clear(); if (!p.real) p.go(Reader.HOME.path) else bars() }
            Dock.Do.SHARE -> shareAll(l); Dock.Do.MORE -> details(l)
            Dock.Do.BIN -> if (l.any { ours(it.path) }) say(stays(l)!!) else { clear(); work(Hands.Did.BINNED, l, null) }
            Dock.Do.BACK -> { val s = l.map { it.path }.toSet(); clear(); job { hands.putBack(hands.binned().filter { it.file.path in s }) } }
            Dock.Do.GONE -> sure("Delete ${if (l.size == 1) l[0].name else Words.count(l.size, "item")} for good?", "This frees ${Words.size(l.sumOf { it.size })}. ${if (l.size == 1) "It" else "They"} can't be brought back.") { val s = l.map { it.path }.toSet(); clear(); forget(s) }
            Dock.Do.PUT -> clip?.let { c -> clip = null; bars(); backs(); work(if (c.copy) Hands.Did.COPIED else Hands.Did.MOVED, c.what, p.path) }
            Dock.Do.CANCEL -> if (naming != null) unname() else { clip = null; bars(); backs() }
            Dock.Do.PREVIEW -> named()
        }
    }

    /** Files on their way to another folder, however far that is walked to: put down with one press (Mechack, 31 Dec 2026). */
    private class Clip(val what: List<Item>, val copy: Boolean)
    private var clip: Clip? = null

    // ---- New names --------------------------------------------------------------------------------------------------------

    private class Naming(val p: Pane, val l: List<Item>, var r: Names.Recipe)
    private var naming: Naming? = null
    /** The dock becomes the name, and every file chosen shows its own as it's typed. */
    private fun name(p: Pane, l: List<Item>) {
        if (l.isEmpty()) return; val one = l.singleOrNull(); naming = Naming(p, l, Names.Recipe(name = one?.let { Names.split(it.name, it.dir).first } ?: "", digits = Names.digits(l.size))); p.dock.naming(naming!!.r.name, "New name", one == null); p.requestLayout(); backs(); record()
        p.dock.field.requestFocus(); p.dock.field.postDelayed({ if (naming != null) getSystemService(InputMethodManager::class.java).showSoftInput(p.dock.field, 0) }, 80)
    }
    override fun named(p: Pane, s: String) { val n = naming ?: return; n.r = n.r.copy(how = Names.How.NEW, name = s); p.give(n.l.mapIndexed { i, x -> x.path to Names.made(n.r, i, x) }.toMap()); record() }
    private fun unname() { val n = naming ?: return; naming = null; hush(); n.p.dock.field.clearFocus(); n.p.give(emptyMap()); bars(); backs(); record() }
    private fun named() {
        val n = naming ?: return; val one = n.l.singleOrNull(); if (one != null) { val to = Names.made(n.r, 0, one); hands.wrong(to)?.let { say(it); return }; unname(); clear(); done(hands.rename(File(one.path), to)); return }
        hush(); n.p.postDelayed({ recipe(n) }, 60)
    }
    /** Everything a set of names can be made of, and each of them old and new, before anything is changed. */
    private fun recipe(n: Naming) {
        val others = HashMap<String, Set<String>>(); lateinit var list: LinearLayout; lateinit var button: Pill; lateinit var form: LinearLayout
        fun ask(hint: String, now: String, f: (String) -> Unit) = field(hint, now).apply { addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun afterTextChanged(s: android.text.Editable?) = f(s.toString()) }) }
        open("Rename ${Words.count(n.l.size, "item")}") { s ->
            fun shown() {
                val names = Names.all(n.r, n.l); val bad = Names.clashes(n.l, names, hands::wrong) { d -> others.getOrPut(d) { Names.others(d, n.l) } }; val new = names.indices.count { names[it] != n.l[it].name }; list.removeAllViews()
                val first = (bad.sorted() + n.l.indices.filter { it !in bad }).take(60); first.forEach { k -> list.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(8), 0, px(8)); addView(text(n.l[k].name, 14f, Kit.MUTED).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }); addView(text(names[k], 16.5f, if (k in bad) Kit.ROSSO else Kit.INK, 500).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE; setPadding(0, px(2), 0, 0) }) }) }
                if (n.l.size > first.size) list.addView(text("and ${n.l.size - first.size} more", 14.5f, Kit.MUTED).apply { setPadding(0, px(8), 0, px(8)) })
                button.words = if (bad.isNotEmpty()) "${Words.count(bad.size, "name")} would clash" else if (new == 0) "Nothing changes yet" else "Rename $new"; button.isEnabled = bad.isEmpty() && new > 0; button.alpha = if (button.isEnabled) 1f else .5f; record()
            }
            fun set(r: Names.Recipe) { n.r = r; shown() }
            fun draw() {
                form.removeAllViews(); val r = n.r
                when (r.how) {
                    Names.How.NEW -> { form.addView(ask("New name", r.name) { set(n.r.copy(name = it)) }, LinearLayout.LayoutParams(-1, -2)); val d = listOf(0, 1, 2, 3); form.part("Number", Segmented(this, listOf("None", "1", "01", "001"), d.indexOf(r.digits).coerceAtLeast(0)) { set(n.r.copy(digits = d[it])) })
                        form.addView(Card(this).apply { row(Row(this@MainActivity, "Keep the old name", "After the new one", Toggle(this@MainActivity, r.keep) { set(n.r.copy(keep = it)) })); row(Row(this@MainActivity, "Add the date", "When it was taken, or last changed", Toggle(this@MainActivity, r.date) { set(n.r.copy(date = it)) })) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(16) }) }
                    Names.How.SWAP -> { form.addView(ask("Find", r.find) { set(n.r.copy(find = it)) }, LinearLayout.LayoutParams(-1, -2)); form.addView(ask("Put in its place", r.to) { set(n.r.copy(to = it)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) }) }
                    Names.How.ADD -> { form.addView(ask("Before the name", r.before) { set(n.r.copy(before = it)) }, LinearLayout.LayoutParams(-1, -2)); form.addView(ask("After the name", r.after) { set(n.r.copy(after = it)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) }) }
                    Names.How.CAPS -> form.addView(Segmented(this, Names.Caps.entries.map { it.word }, r.caps.ordinal) { set(n.r.copy(caps = Names.Caps.entries[it])) }, LinearLayout.LayoutParams(-1, -2))
                }
                shown()
            }
            form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(14), 0, 0) }; list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(12), 0, 0) }
            button = Pill(this, "Rename", null, Pill.How.FOIL, 54, 16.5f) { val names = Names.all(n.r, n.l); s.dismiss(); unname(); clear(); job("Renaming") { hands.renameAll(n.l.mapIndexed { k, i -> File(i.path) to names[k] }) } }
            s.body.addView(Segmented(this, Names.How.entries.map { it.word }, n.r.how.ordinal) { n.r = n.r.copy(how = Names.How.entries[it]); draw() }, LinearLayout.LayoutParams(-1, -2)); s.body.addView(form, LinearLayout.LayoutParams(-1, -2)); s.body.addView(button, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) }); s.body.addView(list, LinearLayout.LayoutParams(-1, -2)); draw(); stands(s)
        }
    }

    override fun setCols(p: Pane, n: Int) = keep(p, look(p, p.path).copy(cols = n), deep(p))
    private fun deep(p: Pane) = looks.own(p.side, p.path)?.second == true
    /** This folder, in this panel. The other panel keeps its own. */
    private fun keep(p: Pane, l: Look, deep: Boolean, at: String = p.path) {
        val e = looked.edit()
        if (deep && p.real) looked.all.keys.filter { it.startsWith(Looks.key(p.side, at) + "/") }.forEach(e::remove)
        e.putString(Looks.key(p.side, at), l.save(deep)).apply(); p.again(); record()
    }

    private fun play(p: Pane, i: Item, of: List<Item> = pool(p)) {
        val l = Order.played(of); val n = l.indexOfFirst { it.path == i.path }; if (n < 0) return
        viewedIn = p
        viewer = Viewer(this, l, n, this).also { v ->
            host.addView(v, FrameLayout.LayoutParams(-1, -1)); v.requestApplyInsets(); v.alpha = 0f; v.animate().alpha(1f).setDuration(Kit.QUICK).start(); v.isFocusableInTouchMode = true; v.requestFocus()
        }
        panes?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        marks(); lean(); backs(); record()
    }
    override fun shown(i: Item) = record()
    override fun closed(last: Item?) {
        val v = viewer ?: return; viewer = null
        panes?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        last?.let { viewedIn?.bring(it.path) }
        v.animate().alpha(0f).setDuration(160).withEndAction { host.removeView(v) }.start(); bars(); marks(); lean(); backs(); record()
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

    override fun choose(p: Pane, i: Item) { take(p, if (i.path in chosen(p)) chosen(p) - i.path else chosen(p) + i.path) }
    private fun take(p: Pane, set: Set<String>) { if (p.piling) { heap(set); return }; if (naming != null) unname(); val was = chosenIn; chosen = set; chosenIn = p; chosenAt = p.path + p.seek; if (was != null && was !== p) was.refresh(); p.refresh(); p.tellHead(); docks(); backs(); record() }
    private fun clear() { if (naming != null) unname(); val p = chosenIn ?: return; chosen = emptySet(); chosenIn = null; p.refresh(); p.tellHead(); docks(); backs(); record() }
    private fun picked() = chosenIn?.let { p -> pool(p).filter { it.path in chosen } }.orEmpty()

    // ---- The bars at the foot ----------------------------------------------------------------------------------

    /** Messages come up over whatever is open. */
    private val low get() = viewer?.low ?: panes?.low
    private class Note(val words: String, val acts: List<Pair<String, () -> Unit>>)
    private var note: Note? = null; private var said = ""
    /** The message goes by itself; what's below it is left exactly as it is, so a tap on it is never lost. */
    private val fade = Runnable {
        note = null; val low = low; val row = low?.findViewWithTag<View>("note")
        if (row != null) { low.removeAllViews(); record() }
    }

    private fun say(words: String, vararg acts: Pair<String, () -> Unit>, stay: Long = if (acts.isEmpty()) 3600L else 10000L) {
        // Longer for anyone who has asked Android for more time to read
        val long = if (stay > 0) getSystemService(android.view.accessibility.AccessibilityManager::class.java).getRecommendedTimeoutMillis(stay.toInt(), android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT).toLong() else 0L
        said = words; note = Note(words, acts.toList()); Reader.main.removeCallbacks(fade); if (long > 0) Reader.main.postDelayed(fade, long); bars(); record()
    }

    /** What was just done, with its way back; and in the panel it was chosen in, what is chosen and what can be done with it. */
    private fun bars() {
        val p = panes ?: return; p.low.removeAllViews(); viewer?.low?.removeAllViews(); val low = low ?: return; strip?.let { low.addView(it, FrameLayout.LayoutParams(-1, -2)) }
        if (strip == null) note?.let { n ->
            low.addView(LinearLayout(this).apply {
                tag = "note"; gravity = Gravity.CENTER_VERTICAL; background = rounded(Kit.INK, px(26).toFloat()); setPadding(px(20), 0, px(8), 0); minimumHeight = px(52); elevation = px(6).toFloat()
                addView(text(n.words, 15f, Kit.GROUND, 500).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(0, px(8), 0, px(8)) }, LinearLayout.LayoutParams(0, -2, 1f))
                n.acts.forEach { (w, f) -> addView(text(w, 15f, if (Kit.dark) 0xFF745829.toInt() else 0xFFE2C48E.toInt(), 600).apply { gravity = Gravity.CENTER; setPadding(px(12), 0, px(12), 0); tag = "act"; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); note = null; bars(); f() } }, LinearLayout.LayoutParams(-2, px(48))) }
            }, FrameLayout.LayoutParams(-1, -2))
        }
        docks()
    }

    /** Each dock is for what its own panel is doing. */
    private fun docks() {
        val p = panes ?: return; val bin = listOf(Dock.Do.BACK, Dock.Do.GONE); val all = listOf(Dock.Do.RENAME, Dock.Do.MOVE, Dock.Do.COPY, Dock.Do.SHARE, Dock.Do.MORE, Dock.Do.BIN)
        p.panes.forEach { q ->
            val room = q.dock.room; val c = clip; q.carry = c?.what?.map { it.path }?.toSet(); if (naming?.p === q) return@forEach; if (q.inRoom) q.den.marks()
            if (q.piling && c == null && (!q.inRoom || pile.isNotEmpty() || went != null)) { making(q); if (q.dock.room != room) q.requestLayout(); return@forEach }
            if (chosenIn === q) { val l = picked(); q.dock.choosing(if (l.isEmpty()) "Tap or slide" else "${l.size} selected", if (l.isEmpty()) "" else Words.size(l.sumOf { it.size }), if (q.path == Pane.BIN && q.seek == null) bin else all, { a -> l.isNotEmpty() && (a != Dock.Do.SHARE || l.any { !it.dir }) }, l.isNotEmpty() && pool(q).size == l.size) }
            else if (c != null) { val open = q.real && q.seek == null; val same = open && !c.copy && c.what.all { it.path.substringBeforeLast('/') == q.path }; val inside = open && c.what.any { it.dir && (q.path == it.path || q.path.startsWith(it.path + "/")) }; q.dock.holding("${if (c.copy) "Copy" else "Move"} ${Words.count(c.what.size, "item")}", if (same) "already here" else if (inside) "not into itself" else if (open) "" else "open a folder", open && !same && !inside) }
            else q.dock.resting()
            if (q.dock.room != room) q.requestLayout()
        }; p.requestLayout()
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
            orientation = LinearLayout.VERTICAL; background = rounded(Kit.SURFACE, px(24).toFloat(), Kit.HAIRLINE, px(1)); elevation = px(9).toFloat(); isClickable = true; clipToOutline = true; tag = "job"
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
    /** Deletes for good, file by file, so it can be seen and stopped. What's left can still be put back. It goes to dust, and the leaf fills with the room it held. */
    private fun forget(paths: Set<String>?) {
        val total = Phone.binned.filter { paths == null || it.file.path in paths }.sumOf { Phone.binWeights[it.id] ?: 0L }; val w = Doing(if (paths == null) "Emptying the bin" else "Deleting", total); val t0 = android.os.SystemClock.uptimeMillis(); val leaves = panes?.leaves.orEmpty().filterIsInstance<Filling>(); val before = Phone.free(); leaves.forEach { it.shown = before }; dust(paths)
        working.execute { val b = hands.binned().filter { paths == null || it.file.path in paths }; hands.forget(b, w); val cut = stopping; val back = if (cut) maxOf(0, Phone.free() - before) else total
            runOnUiThread { w.done(); if (!cut && (paths == null || went?.steps?.any { it.second.path in paths } == true)) { went = null; docks() }; Phone.after(emptyList()); panes?.panes?.forEach { it.reload() }; host.postDelayed({ leaves.forEach { it.climb(before) } }, maxOf(0L, 900 - (android.os.SystemClock.uptimeMillis() - t0)).let { if (still) 0 else it }); say((if (back > 1000) "${Words.size(back)} given back" else if (cut) "Stopped" else "Gone for good") + if (cut && back > 1000) ", then stopped" else "") } }
    }
    private fun dust(paths: Set<String>?) {
        val p = panes ?: return; if (still) return; val o = IntArray(2); p.getLocationInWindow(o); val d = resources.displayMetrics.density
        fun at(v: View) = IntArray(2).let { v.getLocationInWindow(it); (it[0] - o[0]).toFloat() to (it[1] - o[1]).toFloat() }
        val home = p.homes.firstOrNull(); val to = p.leaves.firstOrNull()?.let { h -> val (x, y) = at(h); val (a, b) = (h as Filling).heart(); android.graphics.PointF(x + a, y + b) }; val cup = if (p.rw > 0 && p.rail.glass.visibility == View.VISIBLE) p.rail.glass else home?.start?.bin?.cup?.takeIf { it.isShown }
        val from = p.panes.firstOrNull { it.path == Pane.BIN && it.visibility == View.VISIBLE && it.seek == null }?.cells()?.filter { c -> paths == null || c.item?.path in paths }?.mapNotNull { c -> val (x, y) = at(c); c.item?.let { Reader.ready(it, (96 * d).toInt()) }?.let { b -> b to RectF(x, y + 9 * d, x + 52 * d, y + 61 * d) } }.orEmpty()
            .ifEmpty { p.panes.firstOrNull { it.inRoom && it.visibility == View.VISIBLE }?.let { q -> went?.takeIf { w -> paths != null && w.steps.any { it.second.path in paths } }?.let { w -> val (x, y) = at(q.dock); val s = 40 * d; w.seen.mapIndexed { i, b -> val a = x + q.dock.width * (i + 1f) / (w.seen.size + 1); b to RectF(a - s / 2, y + 12 * d, a + s / 2, y + 12 * d + s) } } }.orEmpty() }
            .ifEmpty { cup?.let { v -> val (x, y) = at(v); v.pieces().map { (b, r) -> r.offset(x, y); b to r } }.orEmpty() }
        if (from.isNotEmpty()) p.dust = Dust(from, to, d) {}
    }

    /** Android, DCIM, Download and the like: other apps look for them by name, so they're never moved, renamed or binned. */
    private fun ours(path: String) = File(path).let { it.parent == Reader.HOME.path && it.name in OWN }

    @Volatile private var stopping = false
    private fun work(did: Hands.Did, what: List<Item>, into: String?) {
        if (what.isEmpty()) return
        if (did != Hands.Did.COPIED) what.firstOrNull { ours(it.path) }?.let { say("${it.name} is one of the phone's own folders, so it stays where it is"); return }
        val files = what.map { File(it.path) }
        val doing = when (did) { Hands.Did.COPIED -> "Copying"; Hands.Did.BINNED -> "Binning"; else -> "Moving" }; val name = if (what.size == 1) " ${what[0].name}" else ""
        val watch = Doing(doing + name, what.sumOf { it.size })
        working.execute {
            val r = runCatching { when (did) { Hands.Did.COPIED -> hands.copy(files, File(into!!), watch); Hands.Did.BINNED -> hands.bin(files, watch); else -> hands.move(files, File(into!!), watch) } }.getOrElse { Hands.Done(did, emptyList(), it.message ?: "That couldn't be done") }
            runOnUiThread { watch.done(); finished(r, into); }
        }
    }

    private fun finished(r: Hands.Done, into: String?) {
        tellPhone(r); if (r.did != Hands.Did.COPIED && r.did != Hands.Did.ZIPPED) { carryLooks(r.steps); Phone.drop(r.steps.map { it.first.path }.toSet()) }; Phone.after(r.steps)
        // A new name keeps its place in the viewer; what has left the folder leaves the viewer too
        viewer?.let { v -> r.steps.forEach { (f, to) -> v.list.firstOrNull { it.path == f.path }?.let { i -> if (r.did == Hands.Did.RENAMED) v.swap(i, i.copy(path = to.path, name = to.name)) else if (r.did != Hands.Did.COPIED && r.did != Hands.Did.ZIPPED) v.gone(i) } } }
        if (r.did != Hands.Did.COPIED && r.did != Hands.Did.ZIPPED) r.steps.map { it.first.path }.toSet().let { g -> panes?.panes?.forEach { it.without(g) } }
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
            r.did == Hands.Did.RENAMED -> say(if (n > 1) "$n renamed" else "Now called ${r.steps[0].second.name}", undo)
            r.did == Hands.Did.ZIPPED -> say("${r.steps[0].second.name} made", undo)
            r.did == Hands.Did.HIDDEN -> say("$what is hidden".let { if (n > 1) it.replace(" is ", " are ") else it.replace(r.steps[0].second.name, r.steps[0].first.name) }, undo)
            r.did == Hands.Did.SHOWN -> say("$what shown again", undo)
            r.did == Hands.Did.RESTORED -> say(if (n == 1) "$what is back in ${Reader.title(r.steps[0].second.parent!!)}" else "$what put back", undo)
            r.did == Hands.Did.MADE -> say("${r.steps[0].second.name} made", undo)
        }
        record()
    }

    private fun undo(r: Hands.Done, then: (() -> Unit)? = null) = working.execute {
        val left = runCatching { hands.undo(r) }.getOrElse { it.message ?: "That couldn't be put back" }
        runOnUiThread { tellPhone(r); if (r.did in listOf(Hands.Did.MOVED, Hands.Did.RENAMED, Hands.Did.HIDDEN, Hands.Did.SHOWN)) carryLooks(r.steps.map { (a, b) -> b to a }); Phone.after(r.steps.map { (a, b) -> b to a }); panes?.panes?.forEach { it.reload() }; if (left != null) say(left) else if (then != null) then() else say(if (r.did == Hands.Did.COPIED || r.did == Hands.Did.ZIPPED) "The copy is in the bin" else "Put back") }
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
        // What he keeps to hand is still to hand, wherever it goes and whatever it's called
        val k = kept; val n = k.map { p -> steps.firstOrNull { (a, _) -> p == a.path || p.startsWith(a.path + "/") }?.let { (a, b) -> b.path + p.removePrefix(a.path) } ?: p }; if (n != k) keepAll(n)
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
            fun look() = look(p, p.path)
            fun draw() {
                s.body.removeAllViews(); val l = look(); val dp = deep(p)
                s.body.addView(text("Only in ${if (panes?.mode == Panes.Mode.ONE) "this" else "the $side"} panel. The other keeps its own.", 14.5f, Kit.MUTED))
                val bys = listOfNotNull(By.NAME, By.DATE, By.TAKEN.takeIf { p.items.any { it.taken > 0 } || l.by == By.TAKEN }, By.SIZE, By.TYPE)
                val short = mapOf(By.NAME to "Name", By.DATE to if (By.TAKEN in bys) "Changed" else "Date", By.TAKEN to "Taken", By.SIZE to "Size", By.TYPE to "Type")
                s.body.part("Sort by", Segmented(this, bys.map { short.getValue(it) }, bys.indexOf(l.by).coerceAtLeast(0)) { keep(p, look().copy(by = bys[it], up = Look.natural(bys[it])), deep(p)); draw() })
                val ends = when (l.by) { By.NAME, By.TYPE -> "A to Z" to "Z to A"; By.SIZE -> "Smallest first" to "Largest first"; else -> "Oldest first" to "Newest first" }
                s.body.part("Order", Segmented(this, listOf(ends.first, ends.second), if (l.up) 0 else 1) { keep(p, look().copy(up = it == 0), deep(p)) })
                s.body.part("Headings", Segmented(this, listOf("By " + when (l.by) { By.NAME -> "letter"; By.SIZE -> "size"; By.TYPE -> "type"; else -> "date" }, "None"), if (l.group) 0 else 1) { keep(p, look().copy(group = it == 0), deep(p)) })
                s.body.part("Columns, or pinch with two fingers", Segmented(this, (1..Look.MOST).map { if (it > 1) "$it" else "List" }, (if (p.items.none { !it.dir } && look().cols == 0) 2 else p.across).coerceIn(1, Look.MOST) - 1) { setCols(p, it + 1) })
                s.body.addView(Card(this).apply {
                    if (p.real) row(Row(this@MainActivity, "Use for the folders inside too", "In this panel", Toggle(this@MainActivity, dp) { keep(p, look(), it) }))
                    row(Row(this@MainActivity, "Show hidden files and folders", "Faintly, among the others", Toggle(this@MainActivity, hidden) { hide(!it) }))
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20) })
            }
            draw()
        }
    }
    private fun hide(yes: Boolean) { prefs.edit().putBoolean("hidden", !yes).apply(); panes?.panes?.forEach { it.reload() }; record() }

    /** New, in the folder being looked at; from the first page, the bin or a search, on the phone itself. */
    private fun make(p: Pane) {
        val into = if (!p.real || p.seek != null) Reader.HOME.path else p.path; var file = false
        ask("New", "", "Make it", above = { b -> b.addView(text("In ${Reader.title(into)}", 14.5f, Kit.MUTED).apply { setPadding(0, 0, 0, px(12)) }); b.addView(Segmented(this, listOf("Folder", "Text file"), 0) { file = it == 1 }, LinearLayout.LayoutParams(-1, -2)) }) { n ->
            val r = if (file) hands.note(File(into), n) else hands.make(File(into), n); done(r); r.steps.firstOrNull()?.let { (_, f) -> panes?.postDelayed({ if (p.path != into) p.go(into); p.bring(f.path) }, 420) }
        }
    }

    /** The bin's and the copies' own button, at their head. */
    override fun headAct(p: Pane) {
        if (p.atHome || p.path == Pane.BIN || p.inRoom) empty() else if (Sets.isApps(p.path) && !Apps.known) allow()
        else if (p.path == Sets.CACHE) { was = Phone.free(); @Suppress("DEPRECATION") runCatching { startActivityForResult(Intent(android.os.storage.StorageManager.ACTION_CLEAR_APP_CACHE), CACHE) }.onFailure { say("This phone doesn't let a file app clear it. Tap an app to clear its own") } }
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
            s.body.addView(LinearLayout(this).apply { addView(primary("App info", filled = false) { s.dismiss(); info() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) }); addView((primary("Uninstall", filled = false) { s.dismiss(); lodgers = true; runCatching { startActivity(Intent(Intent.ACTION_DELETE, at)) } } as android.widget.TextView).apply { setTextColor(Tint.red) }, LinearLayout.LayoutParams(0, -2, 1f)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        }
    }
    private fun LinearLayout.fact(a: String, b: String) { addView(LinearLayout(context).apply { setPadding(0, px(11), 0, px(11)); addView(text(a, 15.5f, Kit.MUTED), LinearLayout.LayoutParams(px(96), -2)); addView(text(b, 15.5f, Kit.INK).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f)) }); addView(View(context).apply { setBackgroundColor(Kit.HAIRLINE) }, LinearLayout.LayoutParams(-1, px(1))) }

    /** The one thing here that can't be undone is asked about in so many words. */
    private fun sure(what: String, why: String, then: () -> Unit) = open(what) { s ->
        s.body.addView(text(why, 16f, Kit.MUTED).apply { setPadding(0, 0, 0, px(18)) })
        s.body.addView(LinearLayout(this).apply {
            addView(primary("Keep", filled = false) { s.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) })
            addView((primary("Delete", filled = false) { s.dismiss(); then() } as android.widget.TextView).apply { setTextColor(Tint.red) }, LinearLayout.LayoutParams(0, -2, 1f))
        })
    }

    /** Where to: the other panel's folder in one tap, or any folder on the phone a step at a time. */
    private fun where(l: List<Item>, q: Pane?, did: Hands.Did) {
        val not = l.map { it.path }.toSet(); val word = if (did == Hands.Did.COPIED) "Copy" else "Move"; var at = Reader.HOME.path
        val other = panes?.panes?.firstOrNull { it !== q }?.takeIf { it.real && it.seek == null && it.path != l[0].path.substringBeforeLast('/') && not.none { n -> it.path == n || it.path.startsWith("$n/") } }?.path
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
            if (l.none { it.from != null }) sh.body.addView(Card(this).apply {
                val k = kept; val on = l.all { it.path in k }; row(Row(this@MainActivity, if (on) "Take out of Favourites" else "Add to Favourites", if (on) null else "A tap away, from the star in the dock", onTap = { sh.dismiss(); keepAll(if (on) k - l.map { it.path }.toSet() else k + l.map { it.path }); clear(); panes?.panes?.forEach { it.reload() }; say(if (on) "Taken out of Favourites" else "In Favourites") }))
                row(Row(this@MainActivity, "Compress to one zip", "Beside ${if (one != null) "it" else "them"}; nothing is changed", onTap = { sh.dismiss(); clear(); zip(l) }))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
            if (l.none { it.from != null }) sh.body.addView(LinearLayout(this).apply {
                val still = l.none { ours(it.path) }; if (still) l.all { it.hidden }.let { h -> addView(primary(if (h) "Show" else "Hide", filled = false) { sh.dismiss(); clear(); val f = l.map { File(it.path) }; job(if (h) "Showing" else "Hiding") { if (h) hands.show(f) else hands.hide(f) } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10) }) }
                if (one != null && still) addView(primary("Rename", filled = false) { sh.dismiss(); host.postDelayed({ rename(one) }, Kit.QUICK + 30) }, LinearLayout.LayoutParams(0, -2, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        }
    }

    private fun zip(l: List<Item>) { val files = l.map { File(it.path) }; val name = if (l.size == 1) Names.split(l[0].name, l[0].dir).first else Reader.title(File(l[0].path).parent!!).let { if (File(l[0].path).parent == Reader.HOME.path) "Files" else it }; val w = Doing("Compressing", l.sumOf { it.size }); working.execute { val r = hands.zip(files, name, w); runOnUiThread { w.done(); finished(r, null) } } }

    /** A name, asked for. What's wrong with one is said beside it, not after. */
    private fun ask(title: String, now: String, button: String, above: ((LinearLayout) -> Unit)? = null, act: (String) -> Unit) {
        val f = field("Name", now); val bad = text("", 14f, Kit.ROSSO).apply { visibility = View.GONE }
        fun save(s: Sheet) { if (s.closing) return; val w = hands.wrong(f.text.toString().trim()); if (w != null) { bad.text = w; bad.visibility = View.VISIBLE } else { s.dismiss(); act(f.text.toString()) } }
        open(title, button to ::save) { s ->
            // The keyboard's own tick does the same as the button
            f.setOnEditorActionListener { _, k, _ -> if (k == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { save(s); true } else false }
            above?.invoke(s.body); s.body.addView(f, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }); s.body.addView(bad, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            stands(s)
        }
        f.requestFocus(); val end = Kind.ending(now).let { if (it.isEmpty()) now.length else now.length - it.length - 1 }
        runCatching { f.setSelection(0, end) }; f.postDelayed({ getSystemService(InputMethodManager::class.java).showSoftInput(f, 0) }, Kit.GLIDE)
    }
    /** A sheet that is typed in. */
    private fun stands(s: Sheet) {
        // The sheet stands on the keyboard, never behind it, and draws its foot in to fit the turned cover
        s.body.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val panel = s.body.parent.parent as View
                var want = 0
                fun stand(up: Int) {
                    val at = panel.layoutParams as FrameLayout.LayoutParams
                    s.body.setPadding(0, 0, 0, px(if (up > 0) 14 else 28)); if (at.bottomMargin != up) { at.bottomMargin = up; panel.layoutParams = at }
                }
                // Up at once; down only when the keyboard has truly gone, not while Android is still making up its mind
                val sink = Runnable { if (want == 0) stand(0) }
                fun heard(i: android.view.WindowInsets?) {
                    val up = i?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
                    want = up; panel.removeCallbacks(sink); if (up > 0) panel.post { if (want > 0) stand(want) } else panel.postDelayed(sink, 260)
                }
                panel.setOnApplyWindowInsetsListener { _, i -> heard(i); i }; heard(panel.rootWindowInsets); panel.requestApplyInsets()
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })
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
                s.body.part("Light", Segmented(this, listOf("Night", "Day", "As the phone"), when (ground) { "night" -> 0; "day" -> 1; else -> 2 }) { ground = listOf("night", "day", "phone")[it]; s.dismiss(); host.postDelayed({ light(); rebuild() }, Kit.QUICK + 30) })
                section("Files", Tier.APP)
                s.body.addView(Card(this).apply {
                    row(Row(this@MainActivity, "Show hidden files and folders", "Names that start with a dot, mostly the phone's own", Toggle(this@MainActivity, hidden) { hide(!it) }))
                    row(Row(this@MainActivity, "Both panels on the turned cover", "Side by side when the phone is folded and on its side", Toggle(this@MainActivity, prefs.getBoolean("split", false)) { prefs.edit().putBoolean("split", it).apply(); panes?.split = it }))
                })
            }
            draw()
        }
    }

    /** The five gestures, drawn with the app's own parts. */
    private class How(c: android.content.Context, val n: Int) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val q = android.graphics.Path()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            c.save(); c.scale(width / 104f, height / 78f); c.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, 104f, 78f, 14f, 14f, android.graphics.Path.Direction.CW) }); p.reset(); p.isAntiAlias = true; p.color = Tint.ground; c.drawRect(0f, 0f, 104f, 78f, p)
            fun finger(x: Float, y: Float, r: Float = 9f) { p.reset(); p.isAntiAlias = true; p.color = com.cerniera.kit.withAlpha(Tint.champ, .34f); c.drawCircle(x, y, r, p); p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = Tint.champ; c.drawCircle(x, y, r, p) }
            fun stroke(vararg v: Float) { q.rewind(); q.moveTo(v[0], v[1]); for (i in 2 until v.size step 2) q.lineTo(v[i], v[i + 1]); p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.strokeCap = Paint.Cap.ROUND; p.color = Tint.champ; c.drawPath(q, p) }
            fun folder(x: Float, y: Float, w: Float, s: Skin, k: Float = 0f) { c.save(); c.translate(x, y); Folder.draw(c, w, w * .86f, s, null, k, mark = false); c.restore() }
            fun box(x: Float, y: Float, w: Float, h: Float, a: Float, line: Boolean = false) { p.reset(); p.isAntiAlias = true; p.color = com.cerniera.kit.withAlpha(Tint.champ, a); if (line) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f }; c.drawRoundRect(x, y, x + w, y + h, 4f, 4f, p) }
            when (n) {
                0 -> { p.reset(); p.isAntiAlias = true; p.color = Tint.glass; c.drawRoundRect(8f, 28f, 96f, 58f, 15f, 15f, p); listOf(Ico.HOME, Ico.FIND, Ico.SELECT, Ico.STAR).forEachIndexed { i, k -> Ico.draw(c, k, 21f + i * 20.6f, if (i == 2) 37f else 43f, if (i == 2) 19f else 15f, if (i == 2) Tint.champ else Tint.ink, p) }; finger(64f, 60f); stroke(34f, 68f, 50f, 68f) }
                1 -> { for (y in 0..1) for (x in 0..3) { val on = y == 0 || x < 2; box(8f + x * 23, 12f + y * 28, 19f, 24f, if (on) .34f else .14f); if (on) box(8f + x * 23, 12f + y * 28, 19f, 24f, 1f, true) }; finger(45f, 56f) }
                2 -> { folder(50f, 26f, 44f, Skin.PHOTOS); box(14f, 14f, 24f, 28f, .9f); finger(28f, 36f); stroke(36f, 50f, 50f, 54f) }
                3 -> { box(8f, 12f, 42f, 54f, .16f); box(54f, 12f, 42f, 54f, .16f); stroke(52f, 6f, 52f, 72f); folder(15f, 24f, 28f, Skin.MUSIC); folder(61f, 24f, 28f, Skin.DOCUMENTS) }
                else -> { box(22f, 12f, 60f, 54f, .14f); for (x in listOf(10f, 90f)) { p.reset(); p.isAntiAlias = true; p.color = com.cerniera.kit.withAlpha(Tint.champ, .3f); c.drawRoundRect(x, 16f, x + 5, 62f, 2.5f, 2.5f, p); p.color = Tint.champ; c.drawRoundRect(x, 34f, x + 5, 62f, 2.5f, 2.5f, p) }; finger(92f, 40f); Ico.draw(c, Ico.SUN, 30f, 24f, 10f, Tint.ink, p); Ico.draw(c, Ico.SOUND, 74f, 24f, 10f, Tint.ink, p) }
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
        i?.getStringExtra("tilt")?.let { t -> tilt.hold(t.toFloatOrNull()) }; if (i?.hasExtra("two") == true) { val v = i.getBooleanExtra("two", false); prefs.edit().putBoolean("two", v).apply(); panes?.two = v }
        i?.getStringExtra("ground")?.let { g -> ground = g; light(); rebuild() }
        if (i?.hasExtra("split") == true) { val v = i.getBooleanExtra("split", false); prefs.edit().putBoolean("split", v).apply(); panes?.split = v }
        fun at(k: String) = i?.getStringExtra(k)?.let { when (it) { "home" -> Pane.START; "folders" -> Reader.HOME.path; "bin" -> Pane.BIN; "copies" -> Pane.TWINS; else -> if (Sets.known(it)) it else File(Reader.HOME, it).path } }
        listOf("left" to panes?.left, "right" to panes?.right).forEach { (k, q) -> at(k)?.let { w -> q?.go(w, false, false) } }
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
                val o = org.json.JSONObject().put("mode", p.mode.name).put("short", p.short).put("now", p.now).put("choosing", chosenIn != null).put("clip", clip != null).put("naming", naming != null).put("broad", p.broad).put("rail", p.rw).put("dark", Kit.dark).put("density", resources.displayMetrics.density.toDouble()).put("read", Phone.read).put("copies", Phone.twins.sumOf { it.size - 1 })
                    .put("rotation", display?.rotation ?: 0).put("view", org.json.JSONArray(listOf(p.width, p.height))).put("sheet", sheet != null).put("chosen", if (p.here.piling) pile.size else chosen.size).put("went", went?.steps?.size ?: 0).put("note", note?.words ?: "").put("said", said)
                    .put("viewer", viewer?.item?.name ?: "").put("acts", org.json.JSONObject().also { a -> fun look(v: View) { if (v.tag == "act" && v.width > 0 && !v.isLayoutRequested) a.put((v as android.widget.TextView).text.toString(), box(v)); if (v is android.view.ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k)) }; low?.let(::look) }).put("job", strip != null).put("menu", p.panes.any { it.dock.mode == Dock.Mode.CHOOSE && !it.dock.called })
                o.put("panes", org.json.JSONArray(p.panes.map { q -> val at = IntArray(2); q.getLocationInWindow(at); val b = q.listBox
                    val seen = if (q.atHome) emptyList() else q.cells().mapNotNull { c -> c.item?.name?.let { it to box(c) } }
                    org.json.JSONObject().put("path", if (q.path == Reader.HOME.path) "folders" else q.path.removePrefix(Reader.HOME.path + "/")).put("home", q.atHome).put("shown", q.visibility == View.VISIBLE).put("heads", org.json.JSONArray(q.groups.orEmpty().map { it.name })).put("dock", box(q.dock)).put("cols", q.across).put("by", q.look.by.name).put("box", box(q))
                        .put("list", org.json.JSONArray(listOf(at[0] + b.left, at[1] + b.top, at[0] + b.right, at[1] + b.bottom))).put("items", org.json.JSONArray(q.items.take(120).map { it.name })).put("cells", org.json.JSONArray(seen.map { (n, x) -> org.json.JSONObject().put("name", n).put("box", x) })) }))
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
        val out = org.json.JSONArray(); val names = panes?.panes?.flatMap { q -> q.items.map { it.name } + Reader.title(q.path) }.orEmpty().toSet()
        fun look(v: View, rolls: Boolean) {
            if (v.visibility != View.VISIBLE || v.alpha < .3f || v.width == 0) return
            if (v is android.widget.TextView && v !is android.widget.EditText && !v.text.isNullOrEmpty() && v.text.toString() !in names) {
                val l = v.layout; val t = v.text.toString().take(30); if (l != null) { if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) out.put("$t is cut short"); if (l.lineCount == 1 && l.getLineWidth(0) > v.width - v.paddingLeft - v.paddingRight + 2) out.put("$t is wider than its place"); if (l.height + v.paddingTop + v.paddingBottom > v.height + 3) out.put("$t is taller than its place") }
                val r = android.graphics.Rect(); if (!rolls && (!v.getGlobalVisibleRect(r) || r.width() < v.width - 2 || r.height() < v.height - 2)) out.put("$t is partly hidden")
            }
            if (v is android.view.ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k), rolls || v is android.widget.ScrollView || v is android.widget.AbsListView)
        }
        look(window.decorView, false); return out
    }

    companion object {
        private val HOW = listOf(
            "Slide along the dock" to "Rest a thumb on it and each mark says its name. Slide to the one you want and let go.",
            "Choose many at once" to "Press Select, or hold a file. Then slide sideways across the others: all you pass are taken. Rename, Move, Copy and the rest are in the dock.",
            "Carry it to a folder" to "Hold, then move. Wait over a folder and it opens. The outer edge goes up a folder, the inner one to the other panel, and the dock becomes the bin.",
            "When your files came" to "Home's wave has a swell for each month, as tall as what came in it and in the colour of what most of it was. Tap one to open it, or rest a finger and run along to compare.",
            "Two panels" to "On the cover, swipe from one to the other. On the main screen, the dock's third mark opens both. Each keeps its own place and order.",
            "Watching something" to "Slide up or down on the left for brightness, on the right for volume. Tap twice at a side for ten seconds; hold for double speed.")
        private val OWN = setOf("Android", Environment.DIRECTORY_ALARMS, Environment.DIRECTORY_AUDIOBOOKS, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_NOTIFICATIONS, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_PODCASTS, Environment.DIRECTORY_RECORDINGS, Environment.DIRECTORY_RINGTONES)
        private const val CACHE = 41
        private val working = Executors.newSingleThreadExecutor { Thread(it, "hands") }
    }
}
