package com.cerniera.schedario

import android.content.Context
import android.os.BatteryManager
import android.os.StatFs
import java.io.File
import java.util.concurrent.Executors

/**
 * What is known of the whole phone: read once in the background when Schedario opens, kept up as jobs are done,
 * and read again quietly after other apps have been at it. Nothing of it ever leaves the phone.
 */
object Phone {
    @Volatile var snap: Snap? = null; private set
    val read get() = snap != null
    @Volatile var twins: List<List<Leaf>> = emptyList(); private set
    @Volatile var looking = false; private set
    @Volatile var waiting = 0; private set
    @Volatile var binned: List<Hands.Binned> = emptyList(); private set
    @Volatile var binWeights: Map<String, Long> = emptyMap(); private set
    val binSize get() = binWeights.values.sum()
    /** The files by type, and what could go: as they are, or as they were last time until the phone has been read. */
    @Volatile var lots: Map<String, Lot> = emptyMap(); private set
    /** What could go, each thing in one place: see [Sets.apart]. */
    @Volatile var room: Map<String, List<Leaf>> = emptyMap(); private set
    /** What he'd miss least, all told: copies, old install files and old screenshots. Nothing until it's worth saying. */
    val easy get() = listOf(Sets.COPIES, Sets.OLD_INSTALLS, Sets.SHOTS).sumOf { id -> room[id]?.sumOf { it.size } ?: 0L }.let { if (it < 50_000_000) 0L else it }
    /** These have gone, and are seen to go before the phone has been read again. */
    fun drop(gone: Set<String>) { room = room.mapValues { (_, l) -> l.filter { it.path !in gone } }.filterValues { it.isNotEmpty() } }
    /** Under a twentieth of the phone is left. */
    val tight get() = free().let { it > 0 && it < whole() / 20 }
    /** His own newest files, the newest first; and how many came in the last day, and what they weigh. */
    @Volatile var recent: List<Leaf> = emptyList(); private set
    @Volatile var fresh: Pair<Int, Long> = 0 to 0L; private set
    private fun newest(s: Snap) { val l = s.all.filter { !it.dir && !it.hid && !it.path.startsWith("${s.home}/Android/") }; val day = System.currentTimeMillis() - 86_400_000L; recent = l.sortedByDescending { it.date }.take(300); fresh = l.filter { it.date > day }.let { it.size to it.sumOf { f -> f.size } } }
    /** What most of a folder's files are, as it is or as it was last time; null until anything is known. */
    fun mostly(path: String): Kind? = snap?.let { return it.mostly[path] } ?: made[path]
    @Volatile private var made: Map<String, Kind> = emptyMap()
    /** What his files don't account for: the apps, and Android itself. */
    fun apps(used: Long) = maxOf(0L, used - files)
    /** All of his files together. */
    val files get() = snap?.let { it.totals[it.home]?.size } ?: last.values.sumOf { it.size }

    private val work = Executors.newSingleThreadExecutor { Thread(it, "phone").apply { priority = Thread.MIN_PRIORITY + 2 } }
    private val copying = Executors.newSingleThreadExecutor { Thread(it, "copies").apply { priority = Thread.MIN_PRIORITY } }
    private lateinit var app: Context; private lateinit var hands: Hands; private lateinit var binAt: String
    private var last: Map<String, Total> = emptyMap(); private var at = 0L
    @Volatile private var turn = 0; @Volatile private var hunt = 0
    /** Told on the main thread whenever any of this has changed. */
    var heard: (() -> Unit)? = null
    /** The one he would rather keep, of a set of copies. */
    private val rather = HashSet<String>()

    fun start(c: Context, h: Hands, bin: File) {
        if (::app.isInitialized) return; app = c.applicationContext; hands = h; binAt = bin.path
        // As it was last time, so the lines hang at once instead of waiting to be weighed
        last = runCatching { File(app.filesDir, "weights").readLines().mapNotNull { l -> l.split("\t").takeIf { it.size == 4 }?.let { it[0] to Total(it[1].toLong(), it[2].toInt(), it[3].toLong()) } }.toMap() }.getOrDefault(emptyMap())
        lots = Sets.read(File(app.filesDir, "lots")); made = runCatching { File(app.filesDir, "made").readLines().mapNotNull { l -> l.split("\t").takeIf { it.size == 2 }?.let { it[0] to Kind.valueOf(it[1]) } }.toMap() }.getOrDefault(emptyMap()); apps()
    }

    /** The apps, for Clear out: read when it opens and whenever he comes back to it. */
    fun apps() { if (::app.isInitialized) copying.execute { runCatching { Apps.read(app) }; tell() } }

    fun total(path: String): Total? = (snap?.let { return it.totals[path] }) ?: last[path]

    private val again = Runnable { read(true) }
    /** Something changed on the disk: read again once it has gone quiet. */
    fun soon() { Reader.main.removeCallbacks(again); Reader.main.postDelayed(again, 6000) }

    fun read(force: Boolean = false) {
        if (!::app.isInitialized) return
        if (!force && snap != null && System.currentTimeMillis() - at < 90_000) { bin(); return }
        val mine = ++turn; bin()
        work.execute {
            if (mine != turn) return@execute
            val home = Reader.HOME.path; val l = runCatching { Snap.walk(File(home), home, binAt) { mine != turn } }.getOrNull() ?: return@execute
            if (mine != turn) return@execute; val s = Snap(home, l); s.newest; took(s); at = System.currentTimeMillis()
        }
    }

    private fun took(s: Snap) {
        val l = Sets.of(s); val k = s.mostly; newest(s); snap = s; lots = l; runCatching { File(app.filesDir, "made").writeText(k.filter { (p, _) -> p.removePrefix(s.home).count { it == '/' } < 4 }.entries.joinToString("\n") { "${it.key}\t${it.value.name}" }) }; runCatching { File(app.filesDir, "lots").writeText(Sets.save(l)) }; runCatching { File(app.filesDir, "weights").writeText(s.totals.filter { (k, _) -> k.substringBeforeLast('/') == s.home }.map { (k, t) -> "$k\t${t.size}\t${t.files}\t${t.newest}" }.joinToString("\n")) }
        twins = twins.map { g -> g.filter { File(it.path).exists() } }.filter { it.size > 1 }; pile(); tell(); copies()
    }
    private fun pile() { room = Sets.apart(lots, twins) }
    private fun tell() = Reader.main.post { heard?.invoke() }

    /** A job was done: only what it touched is read again. */
    fun after(steps: List<Pair<File, File>>) {
        ++turn; bin(); work.execute { val s = snap ?: return@execute; runCatching { s.after(steps, File(binAt).parent!!) }.onSuccess { it.newest; took(it) }.onFailure { Reader.main.post { read(true) } } }
        if (snap == null) read(true)
    }

    private fun bin() = work.execute {
        val b = hands.binned(); binWeights = b.associate { it.id to if (it.file.isDirectory) it.file.walkTopDown().filter { f -> f.isFile }.sumOf { f -> f.length() } else it.file.length() }; binned = b; tell()
    }

    // ---- Copies -----------------------------------------------------------------------------------------------

    private val known by lazy { HashMap<String, String>().also { m -> runCatching { File(app.filesDir, "prints").forEachLine { l -> val k = l.lastIndexOf('\t'); if (k > 0) m[l.substring(0, k)] = l.substring(k + 1) } } } }
    private val finder by lazy { Twins(known) }

    /** Small files are read as they come; large ones wait until the phone is charging, or he opens the page ([all]). */
    fun copies(all: Boolean = false) {
        val s = snap ?: return; val mine = ++hunt; looking = true
        copying.execute {
            if (mine != hunt) return@execute
            val most = if (all || app.getSystemService(BatteryManager::class.java).isCharging) Long.MAX_VALUE else 64_000_000L
            val g = runCatching { finder.find(s, most, { hands.print(it, object : Hands.Watch { override val stop get() = mine != hunt }) }) { mine != hunt } }.getOrNull()
            if (mine != hunt) return@execute; looking = false
            if (g != null) { twins = g.map(::kept); pile(); waiting = finder.waiting; runCatching { File(app.filesDir, "prints").writeText(finder.kept.entries.joinToString("\n") { "${it.key}\t${it.value}" }) } }
            tell()
        }
    }
    private fun kept(g: List<Leaf>) = g.firstOrNull { it.path in rather }?.let { k -> listOf(k) + (g - k) } ?: g
    /** Keep this one of the set instead. */
    fun prefer(path: String) { twins = twins.map { g -> if (g.any { it.path == path }) { rather -= g.map { it.path }.toSet(); rather += path; kept(g) } else g }; pile(); heard?.invoke() }

    // ---- What the figures mean ------------------------------------------------------------------------------------

    fun free() = runCatching { StatFs(Reader.HOME.path).availableBytes }.getOrDefault(0L)
    fun share(b: Long): String { val k = b * 100.0 / maxOf(1L, whole()); return if (k < .1) "under 0.1%" else String.format(java.util.Locale.UK, "%.1f%%", k) }

    fun whole() = runCatching { StatFs(Reader.HOME.path).totalBytes }.getOrDefault(1L)
    /** The figure on Home, and its unit. */
    fun left(b: Long = free()) = if (b >= 1_000_000_000) String.format(java.util.Locale.UK, if (b >= 100_000_000_000) "%.0f" else "%.1f", b / 1e9) to "GB free" else Math.round(b / 1e6).toString() to "MB free"
}
