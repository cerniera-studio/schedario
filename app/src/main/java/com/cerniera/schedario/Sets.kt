package com.cerniera.schedario

import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** The same files cut another way: by type, or by what could go. A place in the drawer that is no folder on the disk. */
class Lot(val id: String, val size: Long, val files: Int, val newest: Long, /** The newest of them, for how it looks. */ val top: List<Leaf>, val all: List<Leaf>, /** What one of them weighs, on the whole. */ val each: Long, /** The type that fills most of a month. */ val mostly: String = Sets.REST)

/**
 * Types and Clear out (Mechack, 28 Dec 2026). Pure sums over a [Snap], so they're tested. Clear out only
 * gathers: nothing in it is ever chosen or removed for him.
 */
object Sets {
    const val TYPES = "type:"; const val CLEAR = "clear:"; const val COPIES = "copies:"
    /** Pages of the app's own: what could go and storage by kind; everything new; what he keeps to hand. */
    const val ROOM = CLEAR; const val RECENT = "recent:"; const val KEPT = "kept:"
    const val LARGE = "clear:large"; const val OLD = "clear:media"; const val DOWNLOADS = "clear:downloads"; const val SHOTS = "clear:shots"; const val OLD_INSTALLS = "clear:installs"; const val ALL_APPS = "type:apps"
    const val CACHE = "clear:cache"; const val APPS = "clear:apps"
    const val PHOTOS = "type:photos"; const val FILMS = "type:films"; const val MUSIC = "type:music"; const val PAPERS = "type:documents"; const val INSTALLS = "type:installs"; const val REST = "type:rest"
    private const val DAY = 86_400_000L
    /** A month's files, `month:2026-12`; and all before a month, `month:-2026-08` (Mechack, 1 Jan 2027: the wave says when, as the folders already say what). */
    const val MONTH = "month:"
    fun month(m: YearMonth, before: Boolean = false) = MONTH + (if (before) "-" else "") + m
    private fun of(id: String) = runCatching { YearMonth.parse(id.removePrefix(MONTH).removePrefix("-")) }.getOrNull()
    private fun before(id: String) = id.startsWith("$MONTH-")
    fun name(id: String): String? = names[id] ?: if (!id.startsWith(MONTH)) null else of(id)?.let { (if (before(id)) "Before " else "") + it.month.getDisplayName(TextStyle.FULL, Locale.UK) + " ${it.year}" }

    /** One swell of the wave: how much is dated in a month, and what most of it is. */
    class Swell(val id: String, val word: String, val size: Long, val files: Int, val mostly: String)
    /** All before, then the last [n] months up to this one, each file in exactly one of them. */
    fun wave(l: Map<String, Lot>, n: Int, now: YearMonth = YearMonth.now()): List<Swell> {
        val first = now.minusMonths(n - 1L); val old = month(first, true); val e = lot(l, old)
        return listOf(Swell(old, "Earlier", e?.size ?: 0, e?.files ?: 0, REST)) + (0 until n).map { i -> val m = first.plusMonths(i.toLong()); val q = l[month(m)]; Swell(month(m), m.month.getDisplayName(TextStyle.SHORT, Locale.UK).take(3), q?.size ?: 0, q?.files ?: 0, q?.mostly ?: REST) }
    }
    /** A lot by its name; what came before a month is gathered when it's asked for. */
    fun lot(l: Map<String, Lot>, id: String): Lot? {
        if (!before(id)) return l[id]; val m = of(id) ?: return null; val q = l.filterKeys { it.startsWith(MONTH) && of(it)!! < m }.values; if (q.isEmpty()) return null
        return Lot(id, q.sumOf { it.size }, q.sumOf { it.files }, q.maxOf { it.newest }, emptyList(), q.flatMap { it.all }, 0)
    }

    val names = linkedMapOf(PHOTOS to "Photos", FILMS to "Films", MUSIC to "Music", PAPERS to "Documents", INSTALLS to "Install files", REST to "Everything else",
        "clear:large" to "Large files", "clear:media" to "Old films and music", "clear:downloads" to "Old downloads", "clear:shots" to "Old screenshots", "clear:installs" to "Old install files", COPIES to "Copies", CACHE to "App cache", APPS to "Unused apps", ALL_APPS to "Apps", ROOM to "Make room", RECENT to "Recent", KEPT to "Favourites")
    /** What puts a file there, in words, under its title. */
    val why = mapOf("clear:large" to "500 MB and over", "clear:media" to "not new for 3 months", "clear:downloads" to "here for over a month", "clear:shots" to "over a month old", "clear:installs" to "over a week old")
    val said = mapOf(PHOTOS to "photo", FILMS to "film", MUSIC to "song", PAPERS to "document")

    fun isApps(path: String) = path == CACHE || path == APPS || path == ALL_APPS
    /** A page of the app's own, rather than a folder, that can be gone back to. */
    fun known(path: String) = name(path) != null
    /** A lot of files, rather than a folder, the bin or the copies. */
    fun has(path: String) = path.startsWith(TYPES) && path != TYPES || path.startsWith(CLEAR) && path != CLEAR || path.startsWith(MONTH)

    fun type(k: Kind) = when (k) { Kind.IMAGE -> PHOTOS; Kind.VIDEO -> FILMS; Kind.AUDIO -> MUSIC; Kind.PDF, Kind.TEXT, Kind.SHEET -> PAPERS; Kind.APP -> INSTALLS; else -> REST }

    fun of(s: Snap, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Map<String, Lot> {
        val today = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
        val m = HashMap<String, ArrayList<Leaf>>(); fun put(id: String, l: Leaf) { m.getOrPut(id) { ArrayList() } += l }
        val down = "${s.home}/Download/"
        for (l in s.all) {
            if (l.dir || l.hid) continue; val k = Kind.of(l.name); put(type(k), l); put(month(minOf(today, YearMonth.from(Instant.ofEpochMilli(l.date).atZone(zone)))), l); val old = (now - l.date) / DAY; val n = l.name.lowercase()
            // An app's own store isn't his to clear out by hand
            if (l.path.startsWith("${s.home}/Android/data/") || l.path.startsWith("${s.home}/Android/obb/")) continue
            if (l.size >= 500_000_000) put("clear:large", l)
            if ((k == Kind.VIDEO || k == Kind.AUDIO) && old > 91 && l.size > 1_000_000) put("clear:media", l)
            if (l.path.startsWith(down) && old > 30) put("clear:downloads", l)
            if (k == Kind.IMAGE && old > 30 && (n.startsWith("screenshot") || l.path.contains("/Screenshots/"))) put("clear:shots", l)
            if (k == Kind.APP && old > 7) put("clear:installs", l)
        }
        return m.mapValues { (id, l) ->
            l.sortByDescending { it.date }
            // Tiny pictures are icons and stickers, and would say there's room for far too many
            val fair = l.filter { it.size > when (id) { PHOTOS -> 200_000L; FILMS, MUSIC -> 1_000_000L; else -> 0L } }.ifEmpty { l }.take(500)
            Lot(id, l.sumOf { it.size }, l.size, l.first().date, l.take(Snap.SHOWN), l, if (fair.isEmpty()) 0 else fair.sumOf { it.size } / fair.size,
                if (id.startsWith(MONTH)) l.groupBy { type(Kind.of(it.name)) }.maxByOrNull { (_, v) -> v.sumOf { it.size } }!!.key else REST)
        }
    }

    /** The pages of Make room that hold files: what's chosen on any of them is one pile. */
    fun gathers(path: String) = path == COPIES || path.startsWith(CLEAR) && !isApps(path)
    /**
     * Each thing that could go, in one place only and under the first reason it has, so the sizes add up. The one
     * kept of a set of copies is offered nowhere: whatever is chosen here, one of each is always left.
     */
    fun apart(l: Map<String, Lot>, twins: List<List<Leaf>>): Map<String, List<Leaf>> {
        val seen = twins.mapNotNull { it.firstOrNull()?.path }.toHashSet(); val o = LinkedHashMap<String, List<Leaf>>()
        for (id in listOf(COPIES, OLD_INSTALLS, SHOTS, DOWNLOADS, OLD, LARGE)) { val a = (if (id == COPIES) twins.flatMap { it.drop(1) } else l[id]?.all.orEmpty()).filter { seen.add(it.path) }.sortedByDescending { it.size }; if (a.isNotEmpty()) o[id] = a }
        return o
    }


    // ---- Kept from last time, so Home and the packs are right at once --------------------------------------------------

    fun save(m: Map<String, Lot>) = m.values.joinToString("\n") { "${it.id}\t${it.size}\t${it.files}\t${it.newest}\t${it.each}\t${it.mostly}" }
    fun read(f: File): Map<String, Lot> = runCatching { f.readLines().mapNotNull { l -> l.split("\t").takeIf { it.size >= 5 }?.let { Lot(it[0], it[1].toLong(), it[2].toInt(), it[3].toLong(), emptyList(), emptyList(), it[4].toLong(), it.getOrElse(5) { REST }) } }.associateBy { it.id } }.getOrDefault(emptyMap())
}
