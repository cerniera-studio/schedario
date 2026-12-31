package com.cerniera.schedario

import java.io.File

/** The same files cut another way: by type, or by what could go. A place in the drawer that is no folder on the disk. */
class Lot(val id: String, val size: Long, val files: Int, val newest: Long, /** The newest of them, for how it looks. */ val top: List<Leaf>, val all: List<Leaf>, /** What one of them weighs, on the whole. */ val each: Long)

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

    val names = linkedMapOf(PHOTOS to "Photos", FILMS to "Films", MUSIC to "Music", PAPERS to "Documents", INSTALLS to "Install files", REST to "Everything else",
        "clear:large" to "Large files", "clear:media" to "Old films and music", "clear:downloads" to "Old downloads", "clear:shots" to "Old screenshots", "clear:installs" to "Old install files", COPIES to "Copies", CACHE to "App cache", APPS to "Unused apps", ALL_APPS to "Apps", ROOM to "Make room", RECENT to "Recent", KEPT to "Favourites")
    /** What puts a file there, in words, under its title. */
    val why = mapOf("clear:large" to "500 MB and over", "clear:media" to "unchanged for three months", "clear:downloads" to "here for over a month", "clear:shots" to "over a month old", "clear:installs" to "over a week old")
    val said = mapOf(PHOTOS to "photo", FILMS to "film", MUSIC to "song", PAPERS to "document")

    fun isApps(path: String) = path == CACHE || path == APPS || path == ALL_APPS
    /** A page of the app's own, rather than a folder, that can be gone back to. */
    fun known(path: String) = path in names
    /** A lot of files, rather than a folder, the bin or the copies. */
    fun has(path: String) = path.startsWith(TYPES) && path != TYPES || path.startsWith(CLEAR) && path != CLEAR

    fun type(k: Kind) = when (k) { Kind.IMAGE -> PHOTOS; Kind.VIDEO -> FILMS; Kind.AUDIO -> MUSIC; Kind.PDF, Kind.TEXT, Kind.SHEET -> PAPERS; Kind.APP -> INSTALLS; else -> REST }

    fun of(s: Snap, now: Long = System.currentTimeMillis()): Map<String, Lot> {
        val m = HashMap<String, ArrayList<Leaf>>(); fun put(id: String, l: Leaf) { m.getOrPut(id) { ArrayList() } += l }
        val down = "${s.home}/Download/"
        for (l in s.all) {
            if (l.dir || l.hid) continue; val k = Kind.of(l.name); put(type(k), l); val old = (now - l.date) / DAY; val n = l.name.lowercase()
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
            Lot(id, l.sumOf { it.size }, l.size, l.first().date, l.take(Snap.SHOWN), l, if (fair.isEmpty()) 0 else fair.sumOf { it.size } / fair.size)
        }
    }

    /** What Clear out holds, each file counted once however many reasons it has. */
    fun worth(l: Map<String, Lot>, twins: List<Leaf>): Long { val seen = HashSet<String>(); return (l.filterKeys { it.startsWith(CLEAR) }.values.flatMap { it.all } + twins).filter { seen.add(it.path) }.sumOf { it.size } }

    // ---- Kept from last time, so Home and the packs are right at once --------------------------------------------------

    fun save(m: Map<String, Lot>) = m.values.joinToString("\n") { "${it.id}\t${it.size}\t${it.files}\t${it.newest}\t${it.each}" }
    fun read(f: File): Map<String, Lot> = runCatching { f.readLines().mapNotNull { l -> l.split("\t").takeIf { it.size == 5 }?.let { Lot(it[0], it[1].toLong(), it[2].toInt(), it[3].toLong(), emptyList(), emptyList(), it[4].toLong()) } }.associateBy { it.id } }.getOrDefault(emptyMap())
}
