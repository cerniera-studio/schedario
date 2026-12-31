package com.cerniera.schedario

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** One file or folder as the phone was read. [hid]: it, or a folder it is in, starts with a dot. */
class Leaf(val path: String, val size: Long, val date: Long, val dir: Boolean, val hid: Boolean) {
    val name get() = path.substringAfterLast('/')
    fun item() = Item(path, name, dir, size, date)
}

class Total(var size: Long = 0, var files: Int = 0, var newest: Long = 0)

/**
 * The whole phone, read once and kept: what every folder weighs, what search looks through, and where
 * copies hide. Never changed in place; a job makes a new one with [after], so nothing half-made is ever read.
 */
class Snap(val home: String, val all: List<Leaf>) {
    val totals: Map<String, Total> = HashMap<String, Total>().also { m ->
        for (l in all) if (!l.dir) {
            var up = l.path.substringBeforeLast('/')
            while (up.length >= home.length) {
                m.getOrPut(up) { Total() }.let { it.size += l.size; it.files++; if (!l.hid && l.date > it.newest) it.newest = l.date }
                if (up == home) break; up = up.substringBeforeLast('/')
            }
        }
    }
    /** The folder on the first page that [path] is in, or [path] itself. */
    fun top(path: String): String { val rest = path.removePrefix("$home/"); return "$home/" + rest.substringBefore('/') }
    fun under(path: String) = all.filter { !it.dir && it.path.startsWith("$path/") }

    /** The newest [n] files in each folder of the first page: what its pack of cards is made of. */
    val newest: Map<String, List<Leaf>> by lazy {
        val m = HashMap<String, ArrayList<Leaf>>()
        for (l in all) if (!l.dir && !l.hid) {
            val at = m.getOrPut(top(l.path)) { ArrayList() }
            if (at.size < SHOWN || l.date > at.last().date) { val k = at.indexOfFirst { it.date < l.date }.let { if (it < 0) at.size else it }; at.add(k, l); if (at.size > SHOWN) at.removeAt(at.size - 1) }
        }
        m
    }

    /** After a job: what has left its place is gone, what has arrived is read afresh. The rest isn't touched. */
    fun after(steps: List<Pair<File, File>>, bin: String): Snap {
        val gone = steps.map { it.first }.filter { !it.exists() }.map { it.path } + steps.map { it.second.path }
        val keep = all.filter { l -> gone.none { g -> l.path == g || l.path.startsWith("$g/") } }
        val come = steps.map { it.second }.filter { it.exists() && !it.path.startsWith(bin) }.flatMap { walk(it, home, bin) }
        return Snap(home, keep + come)
    }

    /** What most of the files in each folder are, however deep: what it is made of. */
    val mostly: Map<String, Kind> by lazy {
        val n = Kind.entries.size; val m = HashMap<String, IntArray>()
        for (l in all) if (!l.dir) { val k = Kind.of(l.name).ordinal; var up = l.path.substringBeforeLast('/'); while (up.length > home.length) { m.getOrPut(up) { IntArray(n) }[k]++; up = up.substringBeforeLast('/') } }
        // Files of no known kind say nothing, unless that's all there is
        m.mapValues { (_, c) -> val o = Kind.OTHER.ordinal; val best = c.indices.filter { it != o }.maxByOrNull { c[it] }!!; if (c[best] > 0) Kind.entries[best] else Kind.OTHER }
    }

    companion object {
        const val SHOWN = 24

        /** Everything at and below [from]. What Android keeps closed is stepped over, not stopped at. */
        fun walk(from: File, home: String, bin: String, stop: () -> Boolean = { false }): List<Leaf> {
            val out = ArrayList<Leaf>()
            Files.walkFileTree(from.toPath(), object : SimpleFileVisitor<Path>() {
                private fun hid(p: String) = p.removePrefix(home).contains("/.")
                override fun preVisitDirectory(d: Path, a: BasicFileAttributes): FileVisitResult {
                    if (stop()) return FileVisitResult.TERMINATE
                    val p = d.toString(); if (p == bin || p == bin.substringBeforeLast('/') && p != home || p.substringAfterLast('/').startsWith(Hands.PART)) return FileVisitResult.SKIP_SUBTREE
                    if (p != home) out += Leaf(p, 0, a.lastModifiedTime().toMillis(), true, hid(p)); return FileVisitResult.CONTINUE
                }
                override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                    if (stop()) return FileVisitResult.TERMINATE
                    val p = f.toString(); if (a.isRegularFile && !p.substringAfterLast('/').startsWith(Hands.PART)) out += Leaf(p, a.size(), a.lastModifiedTime().toMillis(), false, hid(p)); return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(f: Path, e: IOException) = FileVisitResult.CONTINUE
                override fun postVisitDirectory(d: Path, e: IOException?) = FileVisitResult.CONTINUE
            })
            return out
        }
    }
}

/**
 * Files that hold the same bytes, whatever they're called. Samsung's finds only the same name, size and
 * type; this reads them. First the size, then the two ends, then all of it, so little is read for nothing;
 * and what was read is remembered by path, size and date, so it's read once.
 */
class Twins(private val known: MutableMap<String, String> = HashMap()) {
    val kept: Map<String, String> get() = known
    /** Copies too large to read for now; asked for again when he opens the page or the phone is charging. */
    var waiting = 0; private set

    private fun key(l: Leaf) = "${l.path}|${l.size}|${l.date}"
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun ends(f: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 16)
        java.io.RandomAccessFile(f, "r").use { r -> val n = r.read(b); if (n > 0) d.update(b, 0, n); if (r.length() > 2L * b.size) { r.seek(r.length() - b.size); val m = r.read(b); if (m > 0) d.update(b, 0, m) } }
        return hex(d.digest())
    }

    /** Groups of the same file, the oldest first, the heaviest group first. */
    fun find(s: Snap, most: Long, whole: (File) -> ByteArray, stop: () -> Boolean = { false }): List<List<Leaf>> {
        // An app's own store is its business, and tiny files are never worth the asking
        val files = s.all.filter { !it.dir && !it.hid && it.size >= LEAST && !it.path.startsWith("${s.home}/Android/") }
        fun <T : Any> split(groups: List<List<Leaf>>, by: (Leaf) -> T?) = groups.flatMap { g -> g.mapNotNull { l -> if (stop()) null else runCatching { by(l) }.getOrNull()?.let { it to l } }.groupBy({ it.first }, { it.second }).values }.filter { it.size > 1 }
        var g = files.groupBy { it.size }.values.filter { it.size > 1 }
        g = split(g) { l -> known.getOrPut("e|" + key(l)) { ends(File(l.path)) } }
        val (now, later) = g.sortedBy { it[0].size }.partition { l -> l[0].size <= most || l.all { "w|" + key(it) in known } }
        waiting = later.sumOf { it.size - 1 }
        g = split(now) { l -> known.getOrPut("w|" + key(l)) { hex(whole(File(l.path))) } }
        val here = files.mapTo(HashSet()) { key(it) }; if (!stop()) known.keys.retainAll { it.substring(2) in here }
        return g.map { it.sortedWith(compareBy({ l -> l.date }, { l -> l.path.length }, { l -> l.path })) }.sortedByDescending { it[0].size * (it.size - 1) }
    }

    companion object { const val LEAST = 1024L }
}
