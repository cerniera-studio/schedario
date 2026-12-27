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
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_BACKGROUND) { Reader.quieten(); Materials.forget() } }
}

/**
 * Schedario, the studio's file explorer (Mechack, 26 to 27 Dec 2026), in place of Solid Explorer.
 *
 * Two panes split by the crease; on the cover, one at a time and a swipe between them. Every folder
 * keeps its own view and order, and pictures swipe in that order. Files stay on the phone: the app has
 * no internet permission. Every move, copy and bin goes through [Hands] and can be undone.
 */
class MainActivity : Activity(), Pane.Host, Panes.Calls, Viewer.Calls {
    private val prefs by lazy { getSharedPreferences("schedario", MODE_PRIVATE) }
    private val looked by lazy { getSharedPreferences("looks", MODE_PRIVATE) }
    private val looks by lazy { Looks { looked.getString(it, null) } }
    private val hands by lazy { Hands(File(Reader.HOME, ".Schedario/bin")) }

    private lateinit var host: FrameLayout
    private var panes: Panes? = null
    private var viewer: Viewer? = null; private var viewedIn: Pane? = null
    private var sheet: Sheet? = null
    private var asked = false

    override val hidden get() = prefs.getBoolean("hidden", false)
    override var chosen: Set<String> = emptySet(); private set
    private var chosenIn: Pane? = null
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
        if (allowed != (panes != null)) build() else if (!asked) panes?.panes?.forEach { it.wake() }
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
        p.front = front; p.split = prefs.getBoolean("split", false)
        host.addView(p, 0, FrameLayout.LayoutParams(-1, -1))
        fun kept(k: String, or: File) = prefs.getString(k, null)?.let(::File)?.takeIf { it.isDirectory } ?: or
        val down = File(Reader.HOME, Environment.DIRECTORY_DOWNLOADS).takeIf { it.isDirectory } ?: Reader.HOME
        p.left.go(kept("left", down).path, false); p.right.go(kept("right", Reader.HOME).path, false)
        if (prefs.getInt("now", 1) == 0) p.settle(0)
        p.requestApplyInsets(); bars(); backs()
        // Halves of any copy the phone cut short last time; the originals still stand
        working.execute { p.panes.map { File(it.path) }.distinct().forEach(hands::tidy) }
    }

    /** The first open: what is needed, why, and what is never done with it. */
    private fun ask(): View {
        val wide = resources.configuration.let { it.screenWidthDp >= 600 && it.screenHeightDp < 480 }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(28), px(20), px(28), px(20)) }
        val drawer = object : View(this) { val p = Paint(); override fun onDraw(c: Canvas) = Panes.sample(c, RectF(0f, 0f, width.toFloat(), height.toFloat()), front, resources.displayMetrics.density, p) }
        if (!wide) col.addView(drawer, LinearLayout.LayoutParams(px(196), px(132)).apply { bottomMargin = px(30) })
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
    private fun canGoBack() = viewer != null || sheet != null || chosen.isNotEmpty() || panes?.here?.path?.let { it != Reader.HOME.path } == true
    private fun goBack(): Boolean {
        sheet?.let { it.dismiss(); return true }; viewer?.let { it.close(); return true }
        if (chosen.isNotEmpty()) { clear(); return true }
        val p = panes?.here ?: return false; if (p.path == Reader.HOME.path) return false; up(p); return true
    }
    private fun backs() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = canGoBack()
        if (want && back == null) back = OnBackInvokedCallback { goBack(); backs() }.also { onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        else if (!want) back?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it); back = null }
    }
    @Deprecated("Android 12 and earlier") @Suppress("DEPRECATION", "GestureBackNavigation")
    override fun onBackPressed() { if (!goBack()) super.onBackPressed() }

    // ---- What the panes ask -----------------------------------------------------------------------------

    override fun look(path: String) = looks.of(path)
    override fun changed(p: Pane) { panes?.tell(); backs(); record() }
    override fun turned() { backs(); record() }
    override fun up(p: Pane) {
        if (p.path == Reader.HOME.path) return
        if (chosenIn === p) clear()
        val was = p.path; p.go(File(p.path).parent ?: Reader.HOME.path); p.post { p.bring(was) }
    }

    override fun opened(p: Pane, i: Item) {
        if (chosen.isNotEmpty()) { choose(p, i); return }
        when {
            i.dir -> p.go(i.path)
            i.kind.plays -> play(p, i)
            else -> openElsewhere(i)
        }
    }
    override fun held(p: Pane, i: Item, cell: Cell): Boolean {
        val what = if (i.path in chosen && chosenIn === p) p.items.filter { it.path in chosen } else listOf(i)
        panes?.lift(what, p, cell); return true
    }

    private fun play(p: Pane, i: Item) {
        val l = Order.played(p.items); val n = l.indexOfFirst { it.path == i.path }; if (n < 0) return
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

    override fun choose(p: Pane, i: Item) {
        if (chosenIn !== p) { chosen = emptySet(); chosenIn = p }
        chosen = if (i.path in chosen) chosen - i.path else chosen + i.path
        showChosen()
    }
    private fun clear() { chosen = emptySet(); chosenIn = null; showChosen() }
    private fun showChosen() { panes?.panes?.forEach { p -> p.cells().forEach { it.chosen = it.item?.path in chosen } }; bars(); backs() }
    private fun picked() = chosenIn?.items.orEmpty().filter { it.path in chosen }

    // ---- The bars at the foot ----------------------------------------------------------------------------------

    private class Note(val words: String, val acts: List<Pair<String, () -> Unit>>)
    private var note: Note? = null; private var said = ""
    /** The message goes by itself; what's below it is left exactly as it is, so a tap on it is never lost. */
    private val fade = Runnable {
        note = null; val low = panes?.low; val row = low?.findViewWithTag<View>("note")
        if (row != null) { (row.parent as android.view.ViewGroup).removeView(row); if (chosen.isEmpty()) low.removeAllViews(); panes?.requestLayout(); record() }
    }

    private fun say(words: String, vararg acts: Pair<String, () -> Unit>, stay: Long = if (acts.isEmpty()) 3600L else 10000L) {
        // Longer for anyone who has asked Android for more time to read
        val long = if (stay > 0) getSystemService(android.view.accessibility.AccessibilityManager::class.java).getRecommendedTimeoutMillis(stay.toInt(), android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT).toLong() else 0L
        said = words; note = Note(words, acts.toList()); Reader.main.removeCallbacks(fade); if (long > 0) Reader.main.postDelayed(fade, long); bars(); record()
    }

    /** One place for both: what was just done, with its way back, and what can be done with what's chosen. */
    private fun bars() {
        val p = panes ?: return; val low = p.low; low.removeAllViews()
        p.lowSide = if (chosen.isNotEmpty()) p.panes.indexOf(chosenIn).coerceAtLeast(0) else p.now
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        note?.let { n ->
            col.addView(LinearLayout(this).apply {
                tag = "note"; gravity = Gravity.CENTER_VERTICAL; background = rounded(Kit.INK, px(26).toFloat()); setPadding(px(20), 0, px(8), 0); minimumHeight = px(52); elevation = px(6).toFloat()
                addView(text(n.words, 15f, Kit.GROUND, 500).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(0, px(8), 0, px(8)) }, LinearLayout.LayoutParams(0, -2, 1f))
                n.acts.forEach { (w, f) -> addView(text(w, 15f, if (Kit.dark) 0xFF745829.toInt() else 0xFFE2C48E.toInt(), 600).apply { gravity = Gravity.CENTER; setPadding(px(12), 0, px(12), 0); tag = "act"; isClickable = true; isFocusable = true; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); note = null; bars(); f() } }, LinearLayout.LayoutParams(-2, px(48))) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (chosen.isNotEmpty()) bottomMargin = px(8) else if (p.mode == Panes.Mode.ONE && !p.short) bottomMargin = px(66) })
        }
        if (chosen.isNotEmpty()) {
            val to = panes?.panes?.firstOrNull { it !== chosenIn }
            col.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; background = object : android.graphics.drawable.Drawable() { val q = Paint(); override fun draw(c: Canvas) = Materials.raised(c, RectF(bounds), px(28).toFloat(), resources.displayMetrics.density, q, true); override fun setAlpha(a: Int) {}; override fun setColorFilter(f: android.graphics.ColorFilter?) {}; @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT }
                setPadding(px(4), 0, px(4), 0); isClickable = true
                fun act(m: Mark, w: String, says: String, f: () -> Unit) = addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true; contentDescription = says; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); f() }
                    addView(object : View(context) { val q = Paint(); val h = android.graphics.Path(); override fun onDraw(c: Canvas) = MarkView.draw(c, m, width / 2f, height / 2f, 21f * resources.displayMetrics.density, Kit.INK, q, h) }, LinearLayout.LayoutParams(px(26), px(24)))
                    addView(text(w, 12.5f, Kit.INK, 500).apply { isSingleLine = true }, LinearLayout.LayoutParams(-2, -2))
                }, LinearLayout.LayoutParams(0, px(60), 1f))
                val n = chosen.size; val where = Reader.title(to?.path ?: "")
                act(Mark.CLOSE, n.toString(), "$n chosen. Let go of them") { clear() }
                act(Mark.MOVE, "Move", "Move to $where") { to?.let { t -> val l = picked(); clear(); drop(l, t.path) } }
                act(Mark.COPY, "Copy", "Copy to $where") { to?.let { t -> val l = picked(); clear(); work(Hands.Did.COPIED, l, t.path) } }
                act(Mark.SHARE, "Share", "Share") { shareAll(picked()) }
                if (n == 1 && !ours(chosen.first())) act(Mark.RENAME, "Rename", "Rename") { picked().firstOrNull()?.let(::rename) }
                act(Mark.BIN, "Bin", "Move to the bin") { val l = picked(); clear(); work(Hands.Did.BINNED, l, null) }
            }, LinearLayout.LayoutParams(-1, px(60)))
        }
        if (col.childCount > 0) low.addView(col, FrameLayout.LayoutParams(-1, -2))
        p.dock.alpha = 1f; p.dock.visibility = if (p.mode == Panes.Mode.ONE && !(chosen.isNotEmpty() && !p.short)) View.VISIBLE else View.INVISIBLE
        p.requestLayout()
    }

    // ---- Doing it -------------------------------------------------------------------------------------------------

    /** Let go over a folder: moved, as a file carried across would be, with a copy one tap away instead. */
    override fun drop(what: List<Item>, into: String) { if (chosen.isNotEmpty()) clear(); work(Hands.Did.MOVED, what, into) }
    override fun bin(i: Item) = work(Hands.Did.BINNED, listOf(i), null)

    /** Android, DCIM, Download and the like: other apps look for them by name, so they're never moved, renamed or binned. */
    private fun ours(path: String) = File(path).let { it.parent == Reader.HOME.path && it.name in OWN }

    @Volatile private var stopping = false
    private fun work(did: Hands.Did, what: List<Item>, into: String?) {
        if (what.isEmpty()) return
        if (did != Hands.Did.COPIED) what.firstOrNull { ours(it.path) }?.let { say("${it.name} is one of the phone's own folders, so it stays where it is"); return }
        val files = what.map { File(it.path) }; stopping = false
        val doing = when (did) { Hands.Did.COPIED -> "Copying"; Hands.Did.BINNED -> "Binning"; else -> "Moving" }
        // Only said when it takes long enough to wonder
        var over = false; val slow = Runnable { if (!over) say("$doing ${what[0].name}", "Stop" to { stopping = true }, stay = 0) }; Reader.main.postDelayed(slow, 450)
        val watch = object : Hands.Watch {
            override val stop get() = stopping
            override fun at(index: Int, of: Int, name: String) { if (of > 1) Reader.main.post { if (!over && note?.acts?.firstOrNull()?.first == "Stop") say("$doing ${index + 1} of $of", "Stop" to { stopping = true }, stay = 0) } }
        }
        working.execute {
            val r = runCatching { when (did) { Hands.Did.COPIED -> hands.copy(files, File(into!!), watch); Hands.Did.BINNED -> hands.bin(files, watch); else -> hands.move(files, File(into!!), watch) } }.getOrElse { Hands.Done(did, emptyList(), it.message ?: "That couldn't be done") }
            runOnUiThread { over = true; Reader.main.removeCallbacks(slow); finished(r, into) }
        }
    }

    private fun finished(r: Hands.Done, into: String?) {
        tellPhone(r); if (r.did != Hands.Did.COPIED) carryLooks(r.steps)
        viewer?.let { v -> r.steps.forEach { (f, _) -> v.list.firstOrNull { it.path == f.path }?.let(v::gone) } }
        panes?.panes?.forEach { it.reload() }
        val n = r.steps.size; val where = into?.let(Reader::title)
        val what = if (n == 1) r.steps[0].second.name else Words.count(n, "thing")
        val undo = "Undo" to { undo(r) }
        when {
            r.problem != null && n == 0 -> say(if (r.problem == "Stopped") "Stopped. Nothing was changed" else r.problem)
            r.problem != null -> say("${r.problem}. ${Words.count(n, "thing")} done before that", undo)
            n == 0 -> say("Already in $where")
            r.did == Hands.Did.MOVED -> say("$what moved to $where", "Copy instead" to { copyInstead(r, into!!) }, undo)
            r.did == Hands.Did.COPIED -> say("$what copied to $where", undo)
            r.did == Hands.Did.BINNED -> say("$what in the bin", undo)
            r.did == Hands.Did.RENAMED -> say("Now called ${r.steps[0].second.name}", undo)
            r.did == Hands.Did.MADE -> say("${r.steps[0].second.name} made", undo)
        }
        record()
    }

    private fun undo(r: Hands.Done, then: (() -> Unit)? = null) = working.execute {
        val left = runCatching { hands.undo(r) }.getOrElse { it.message ?: "That couldn't be put back" }
        runOnUiThread { tellPhone(r); if (r.did == Hands.Did.MOVED || r.did == Hands.Did.RENAMED) carryLooks(r.steps.map { (a, b) -> b to a }); panes?.panes?.forEach { it.reload() }; if (left != null) say(left) else if (then != null) then() else say(if (r.did == Hands.Did.COPIED) "The copy is in the bin" else "Put back") }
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
        for ((a, b) in steps) for ((k, v) in all) if (k == a.path || k.startsWith(a.path + "/")) { e.putString(b.path + k.removePrefix(a.path), v as String).remove(k); any = true }
        if (any) e.apply()
    }

    // ---- Sheets -----------------------------------------------------------------------------------------------------

    private fun open(title: String, action: Pair<String, (Sheet) -> Unit>? = null, build: (Sheet) -> Unit) {
        sheet = Sheet.show(this, title, onClose = { sheet = null; hush(); backs(); record() }, action = action, build = build); backs(); record()
    }
    private fun hush() { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(host.windowToken, 0) }
    private fun LinearLayout.part(title: String, v: View) { addView(text(title, 14f, Kit.MUTED).apply { setPadding(px(2), px(16), 0, px(8)) }); addView(v, LinearLayout.LayoutParams(-1, -2)) }

    /** How a folder is shown. It names its scope first, because that is what's easy to miss. */
    override fun view(p: Pane) {
        val path = p.path; var reach = 0
        open(Reader.title(path)) { s ->
            fun keep(l: Look) {
                val e = looked.edit()
                when (reach) { 0 -> e.putString(path, l.save(false)); 1 -> { looked.all.keys.filter { it.startsWith("$path/") }.forEach(e::remove); e.putString(path, l.save(true)) }; else -> { e.clear(); e.putString(Looks.EVERY, l.save(false)) } }
                e.apply(); panes?.panes?.forEach { it.again() }
            }
            fun draw() {
                s.body.removeAllViews(); val l = p.look
                s.body.part("Use for", Segmented(this, listOf("This folder", "And inside it", "Everywhere"), reach) { reach = it; keep(p.look) })
                s.body.part("View", Segmented(this, listOf(if (p.items.isNotEmpty() && p.items.all { it.dir }) "Drawers" else "Gallery", "List"), if (l.show == Show.GRID) 0 else 1) { keep(p.look.copy(show = if (it == 0) Show.GRID else Show.LIST)) })
                val bys = listOfNotNull(By.NAME, By.DATE, By.TAKEN.takeIf { p.items.any { it.taken > 0 } }, By.SIZE, By.TYPE.takeIf { p.items.any { !it.dir } })
                val short = mapOf(By.NAME to "Name", By.DATE to if (By.TAKEN in bys) "Changed" else "Date", By.TAKEN to "Taken", By.SIZE to "Size", By.TYPE to "Type")
                s.body.part("Sort", Segmented(this, bys.map { short.getValue(it) }, bys.indexOf(l.by).coerceAtLeast(0)) { keep(p.look.copy(by = bys[it], up = Look.natural(bys[it]))); draw() })
                val ends = when (l.by) { By.NAME, By.TYPE -> "A to Z" to "Z to A"; By.SIZE -> "Smallest first" to "Largest first"; else -> "Oldest first" to "Newest first" }
                s.body.part("Order", Segmented(this, listOf(ends.first, ends.second), if (l.up) 0 else 1) { keep(p.look.copy(up = it == 0)) })
                s.body.part("Item size", Segmented(this, listOf("Small", "Medium", "Large"), l.step) { keep(p.look.copy(step = it)) })
                s.body.addView(Card(this).apply {
                    row(Row(this@MainActivity, "New folder", "In ${Reader.title(path)}") { s.dismiss(); ask("New folder", "", "Make") { n -> done(hands.make(File(path), n)) } })
                    if (p.items.isNotEmpty()) row(Row(this@MainActivity, "Choose everything", Words.count(p.items.size, "thing")) { s.dismiss(); chosenIn = p; chosen = p.items.map { it.path }.toSet(); showChosen() })
                    if (looks.own(path)) row(Row(this@MainActivity, "Back to automatic", "Schedario picks a view from what the folder holds") { looked.edit().remove(path).apply(); panes?.panes?.forEach { it.again() }; draw() })
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20) })
            }
            draw()
        }
    }

    /** A name, asked for. What's wrong with one is said beside it, not after. */
    private fun ask(title: String, now: String, button: String, act: (String) -> Unit) {
        val f = field("Name", now); val bad = text("", 14f, Kit.ROSSO).apply { visibility = View.GONE }
        fun save(s: Sheet) { if (s.closing) return; val w = hands.wrong(f.text.toString().trim()); if (w != null) { bad.text = w; bad.visibility = View.VISIBLE } else { s.dismiss(); act(f.text.toString()) } }
        open(title, button to ::save) { s ->
            // The keyboard's own tick does the same as the button
            f.setOnEditorActionListener { _, k, _ -> if (k == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { save(s); true } else false }
            s.body.addView(f, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }); s.body.addView(bad, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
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
    private fun rename(i: Item) = ask("Rename", i.name, "Save") { n -> clear(); done(hands.rename(File(i.path), n)) }
    private fun done(r: Hands.Done) { if (r.problem == null && r.steps.isEmpty()) return; finished(r, null) }

    override fun settings() {
        open("Settings") { s ->
            fun draw() {
                s.body.removeAllViews(); val order = SettingsOrder.Check.of(this, Tier.LOOK)
                fun section(t: String, tier: Tier) { order.at(t, tier); s.body.addView(eyebrow(t)) }
                s.body.addView(Fold(this, "How it works", "Two panes, the swipe, carrying files, and what's kept safe").apply {
                    listOf(
                        "Two panes" to "Open, there's a folder either side of the crease. On the cover, swipe right for the left pane and left to come back. The names at the foot take you there too.",
                        "Carrying files" to "Hold a file to pick it up, and let go over a folder or the other pane. On the cover, hold it at the edge and the other pane comes in. It moves; \"Copy instead\" is there if you meant to keep both.",
                        "Choosing several" to "Hold a file and let go without moving it. Then tap others.",
                        "Its own order" to "Each folder remembers its view and sort. Pictures, videos and sounds swipe in exactly that order.",
                        "Kept safe" to "Nothing is ever written over. Copies are checked against the original before they count. The bin keeps things until you empty it, and Undo puts back whatever was just done.",
                    ).forEach { (a, b) -> body.addView(text(a, 15f, Kit.INK, 500).apply { setPadding(0, px(12), 0, px(3)) }); body.addView(text(b, 14.5f, Kit.MUTED)) }
                })
                section("Look", Tier.LOOK)
                s.body.addView(finishes { draw() })
                s.body.part("Finish follows", Segmented(this, listOf("Day and night", "My choice"), if (prefs.contains("front")) 1 else 0) { if (it == 0) prefs.edit().remove("front").apply() else prefs.edit().putString("front", front.name).apply(); wear(); draw() })
                s.body.part("Background", Segmented(this, listOf("Automatic", "Day", "Night"), when (ground) { "day" -> 1; "night" -> 2; else -> 0 }) { ground = listOf("", "day", "night")[it]; s.dismiss(); host.postDelayed({ light(); rebuild() }, Kit.QUICK + 30) })
                section("Files", Tier.APP)
                val inBin = hands.binned()
                s.body.addView(Card(this).apply {
                    row(Row(this@MainActivity, "Bin", if (inBin.isEmpty()) "Empty" else "${Words.count(inBin.size, "thing")}, kept until you empty it", endValue(if (inBin.isEmpty()) "" else "Open", Kit.CHAMPAGNE)) { s.dismiss(); host.postDelayed({ binSheet() }, Kit.QUICK + 30) })
                    lateinit var h: Toggle; h = Toggle(this@MainActivity, hidden) { prefs.edit().putBoolean("hidden", it).apply(); panes?.panes?.forEach { p -> p.reload() } }
                    row(Row(this@MainActivity, "Hidden files", "Names that start with a dot, mostly the phone's own", h))
                    row(Row(this@MainActivity, "Both panes on the turned cover", "Side by side when the phone is folded and on its side", Toggle(this@MainActivity, prefs.getBoolean("split", false)) { prefs.edit().putBoolean("split", it).apply(); panes?.split = it }))
                })
            }
            draw()
        }
    }

    /** The finishes, A to Z, each as a drawer of its own. */
    private fun finishes(then: () -> Unit) = LinearLayout(this).apply {
        val d = resources.displayMetrics.density
        Front.entries.sortedBy { it.word }.forEachIndexed { k, f ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; isFocusable = true; contentDescription = f.word + if (f == front) ", in use" else ""
                addView(object : View(context) { val p = Paint(Paint.ANTI_ALIAS_FLAG); override fun onDraw(c: Canvas) { val i = 4 * d; Panes.sample(c, RectF(i, i, width - i, height - i), f, d, p); if (f == front) { p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Kit.CHAMPAGNE; c.drawRoundRect(d, d, width - d, height - d, 13 * d, 13 * d, p) } } }, LinearLayout.LayoutParams(-1, px(68)))
                addView(text(f.word, 14f, Kit.INK, 500).apply { isSingleLine = true; setPadding(0, px(5), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); prefs.edit().putString("front", f.name).apply(); wear(); then() }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (k > 0) marginStart = px(6) })
        }
    }
    private fun wear() { panes?.let { p -> p.front = front; p.panes.forEach { it.refresh() } }; record() }

    private fun binSheet() {
        val all = hands.binned()
        open("Bin") { s ->
            if (all.isEmpty()) { s.body.addView(text("Nothing in the bin.", 16f, Kit.MUTED).apply { setPadding(0, px(8), 0, px(12)) }); return@open }
            s.body.addView(Card(this).apply {
                all.take(60).forEach { b -> row(Row(this@MainActivity, b.file.name, "From ${Reader.title(b.from.parent ?: "")} · ${Words.day(b.at)}", endValue("Put back", Kit.CHAMPAGNE)) { s.dismiss(); working.execute { val r = runCatching { hands.restore(b) }; runOnUiThread { r.getOrNull()?.let { MediaScannerConnection.scanFile(applicationContext, arrayOf(it.path), null, null) }; panes?.panes?.forEach { it.reload() }; say(r.fold({ "${it.name} is back in ${it.parentFile?.name}" }, { it.message ?: "That couldn't be put back" })) } } }) }
            })
            if (all.size > 60) s.body.addView(text("And ${all.size - 60} more.", 14f, Kit.MUTED).apply { setPadding(px(4), px(10), 0, 0) })
            // Two taps, because this is the one thing here that can't be undone
            var sure = false; lateinit var b: android.widget.TextView
            b = primary("Empty the bin", filled = false) { if (!sure) { sure = true; b.text = "Delete ${Words.count(all.size, "thing")} for good?"; b.setTextColor(Kit.ROSSO) } else { s.dismiss(); working.execute { hands.forget(all); runOnUiThread { say("The bin is empty") } } } } as android.widget.TextView
            s.body.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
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
        fun at(k: String) = i?.getStringExtra(k)?.let { if (it == "home") Reader.HOME.path else File(Reader.HOME, it).path }
        at("left")?.let { panes?.left?.go(it, false) }; at("right")?.let { panes?.right?.go(it, false) }
        i?.getIntExtra("now", -1)?.takeIf { it in 0..1 }?.let { panes?.settle(it) }
        when (i?.getStringExtra("open")) { "settings" -> p.postDelayed({ settings() }, 500); "view" -> p.postDelayed({ panes?.let { view(it.here) } }, 900); "bin" -> p.postDelayed({ binSheet() }, 500) }
    }

    /** What is on screen and where, for the tests to read. */
    private fun record(wait: Long = 260) {
        if (!walking) return; val p = panes ?: return
        p.postDelayed({
            runCatching {
                fun box(v: View) = IntArray(2).let { v.getLocationInWindow(it); org.json.JSONArray(listOf(it[0], it[1], it[0] + v.width, it[1] + v.height)) }
                val o = org.json.JSONObject().put("mode", p.mode.name).put("short", p.short).put("now", p.now).put("front", front.name).put("dark", Kit.dark).put("density", resources.displayMetrics.density.toDouble())
                    .put("rotation", display?.rotation ?: 0).put("view", org.json.JSONArray(listOf(p.width, p.height))).put("sheet", sheet != null).put("chosen", chosen.size).put("note", note?.words ?: "").put("said", said)
                    .put("viewer", viewer?.item?.name ?: "").put("acts", org.json.JSONObject().also { a -> fun look(v: View) { if (v.tag == "act") a.put((v as android.widget.TextView).text.toString(), box(v)); if (v is android.view.ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k)) }; look(p.low) })
                val parts = org.json.JSONObject(); if (p.mode == Panes.Mode.ONE) parts.put("dock", box(p.dock)); parts.put("swatch", box(p.swatch)); o.put("parts", parts)
                o.put("panes", org.json.JSONArray(p.panes.map { q -> org.json.JSONObject().put("path", q.path.removePrefix(Reader.HOME.path)).put("way", q.way().name).put("by", q.look.by.name).put("box", box(q)).put("top", q.grid.paddingTop).put("foot", q.grid.paddingBottom).put("items", org.json.JSONArray(q.items.take(80).map { it.name }))
                    .put("cells", org.json.JSONArray(q.cells().map { c -> org.json.JSONObject().put("name", c.item?.name).put("box", box(c)) })) }))
                // Every word and button to be seen, the topmost last, so a tap goes where a finger would
                val says = org.json.JSONObject()
                fun read(v: View) { if (v.visibility != View.VISIBLE || v.alpha < .05f || v.width == 0) return; val t = v.contentDescription?.toString() ?: (v as? android.widget.TextView)?.text?.toString(); if (!t.isNullOrEmpty()) says.put(t, box(v)); if (v is android.view.ViewGroup) for (k in 0 until v.childCount) read(v.getChildAt(k)) }
                read(window.decorView); o.put("says", says)
                val f = File(filesDir, "layout.json.new"); f.writeText(o.toString()); f.renameTo(File(filesDir, "layout.json"))
            }
        }, wait)
    }

    companion object {
        private val OWN = setOf("Android", Environment.DIRECTORY_ALARMS, Environment.DIRECTORY_AUDIOBOOKS, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_NOTIFICATIONS, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_PODCASTS, Environment.DIRECTORY_RECORDINGS, Environment.DIRECTORY_RINGTONES)
        private val working = Executors.newSingleThreadExecutor { Thread(it, "hands") }
    }
}
