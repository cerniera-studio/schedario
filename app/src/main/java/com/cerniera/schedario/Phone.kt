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
    }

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
        snap = s; runCatching { File(app.filesDir, "weights").writeText(s.totals.filter { (k, _) -> k.substringBeforeLast('/') == s.home }.map { (k, t) -> "$k\t${t.size}\t${t.files}\t${t.newest}" }.joinToString("\n")) }
        twins = twins.map { g -> g.filter { File(it.path).exists() } }.filter { it.size > 1 }; tell(); copies()
    }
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
            if (g != null) { twins = g.map(::kept); waiting = finder.waiting; runCatching { File(app.filesDir, "prints").writeText(finder.kept.entries.joinToString("\n") { "${it.key}\t${it.value}" }) } }
            tell()
        }
    }
    private fun kept(g: List<Leaf>) = g.firstOrNull { it.path in rather }?.let { k -> listOf(k) + (g - k) } ?: g
    /** Keep this one of the set instead. */
    fun prefer(path: String) { twins = twins.map { g -> if (g.any { it.path == path }) { rather -= g.map { it.path }.toSet(); rather += path; kept(g) } else g }; heard?.invoke() }

    // ---- What the figures mean ------------------------------------------------------------------------------------

    fun free() = runCatching { StatFs(Reader.HOME.path).availableBytes }.getOrDefault(0L)
    private fun whole() = runCatching { StatFs(Reader.HOME.path).totalBytes }.getOrDefault(1L)
    fun share(b: Long): String { val k = b * 100.0 / maxOf(1L, whole()); return if (k < .1) "under 0.1%" else String.format(java.util.Locale.UK, "%.1f%%", k) }

    /** Not only a figure, but what it means for him (as Riserva does). [room]: how much is left; else what takes the most. */
    fun headline(room: Boolean): Triple<String, String, String> {
        val free = free(); val s = snap
        if (!room && s != null) {
            val top = s.totals.filterKeys { it.substringBeforeLast('/') == s.home }.maxByOrNull { it.value.size }; val all = s.totals[s.home]?.size ?: 0L
            if (top != null && all > 0) return Triple("${Math.round(top.value.size * 100.0 / all)}%", "is ${Reader.title(top.key)}", "Its line hangs deepest, at ${Words.size(top.value.size)}")
        }
        val gb = free >= 1_000_000_000; val fig = if (gb) String.format(java.util.Locale.UK, if (free >= 100_000_000_000) "%.0f" else "%.1f", free / 1e9) else Math.round(free / 1e6).toString()
        val pics = s?.all?.filter { !it.dir && !it.hid && it.size > 200_000 && Kind.of(it.name) == Kind.IMAGE }?.sortedByDescending { it.date }?.take(500).orEmpty()
        val each = if (pics.isEmpty()) 0L else pics.sumOf { it.size } / pics.size
        val say = when {
            s == null -> "Weighing what's on the phone"
            free < whole() / 10 && binSize > 200_000_000 -> "Emptying the bin gives back ${Words.size(binSize)}"
            each > 0 -> "Room for about ${Hang.about(free / each)} more photos like yours"
            else -> "${Words.size(s.totals[s.home]?.size ?: 0L)} of files, in ${Words.count(s.totals[s.home]?.files ?: 0, "file")}"
        }
        return Triple(fig, if (gb) "GB free" else "MB free", say)
    }
}
