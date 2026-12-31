package com.cerniera.schedario

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * The hands: everything that moves, copies, bins or renames a file goes through here and nowhere else.
 *
 * The rules, which HandsTest holds it to:
 * - nothing is ever written over: a name already taken gets " (2)";
 * - a copy is written under a temporary name, read back and compared before it takes its real one;
 * - an original goes only once its copy has passed that check;
 * - nothing is deleted: Bin moves it aside, with a note of where it came from. Only emptying the bin
 *   or deleting inside it removes anything, and only when asked;
 * - every job can be undone, and says so in [Done];
 * - the date a file was last changed stays with it.
 */
class Hands(private val bin: File, private val now: () -> Long = System::currentTimeMillis) {

    enum class Did { MOVED, COPIED, BINNED, RENAMED, MADE, HIDDEN, SHOWN, RESTORED, ZIPPED }

    /** What a job did: where each thing was, and where it is now. */
    data class Done(val did: Did, val steps: List<Pair<File, File>>, val problem: String? = null)

    class Stopped : IOException("Stopped")
    class Refused(message: String) : IOException(message)

    /** Told how far a job has got, and asked whether to go on. */
    interface Watch {
        fun at(index: Int, of: Int, name: String) {}
        /** [n] more bytes dealt with. */
        fun moved(n: Long) {}
        val stop: Boolean get() = false
    }
    private object Quiet : Watch

    // ---- Moving and copying --------------------------------------------------------------------

    fun move(what: List<File>, into: File, w: Watch = Quiet) = each(Did.MOVED, what, w) { f ->
        if (f.parentFile == into) null else { guard(f, into); f to moveOne(f, free(into, f.name), w) }
    }

    fun copy(what: List<File>, into: File, w: Watch = Quiet) = each(Did.COPIED, what, w) { f ->
        guard(f, into)
        val need = weigh(f)
        if (into.usableSpace in 1 until need) throw Refused("There isn't enough room for ${f.name}")
        f to copyOne(f, free(into, f.name), w)
    }

    /** Runs [one] on each thing. A failure stops the job, but what was already done is kept and can be undone. */
    private fun each(did: Did, what: List<File>, w: Watch, one: (File) -> Pair<File, File>?): Done {
        val steps = ArrayList<Pair<File, File>>()
        for ((i, f) in what.withIndex()) {
            if (w.stop) return Done(did, steps, "Stopped")
            w.at(i, what.size, f.name)
            try { one(f)?.let { steps += it } } catch (e: IOException) { return Done(did, steps, e.message ?: "${f.name} couldn't be read") }
        }
        return Done(did, steps)
    }

    private fun guard(f: File, into: File) {
        if (!f.exists()) throw Refused("${f.name} is no longer there")
        if (!into.isDirectory) throw Refused("${into.name} is no longer there")
        val a = f.canonicalPath; val b = into.canonicalPath
        if (f.isDirectory && (b == a || b.startsWith("$a/"))) throw Refused("${f.name} can't go inside itself")
    }

    private fun moveOne(f: File, to: File, w: Watch): File {
        // Within the phone's storage a move only changes where the file is listed; nothing is rewritten
        if (!to.exists() && f.renameTo(to)) return to
        val made = copyOne(f, to, w)
        if (!f.deleteRecursively()) throw IOException("${f.name} was copied, but the original couldn't be removed")
        return made
    }

    private fun copyOne(f: File, to: File, w: Watch): File {
        val part = free(to.parentFile!!, PART + to.name)
        try {
            if (f.isDirectory) copyFolder(f, part, w) else copyChecked(f, part, w)
            if (to.exists() || !part.renameTo(to)) throw IOException("${f.name} couldn't be put in ${to.parentFile!!.name}")
            return to
        } catch (e: IOException) { part.deleteRecursively(); throw e }
    }

    private fun copyFolder(f: File, to: File, w: Watch) {
        if (!to.mkdirs()) throw IOException("A folder couldn't be made in ${to.parentFile?.name}")
        for (c in f.listFiles() ?: throw IOException("${f.name} couldn't be read")) {
            if (w.stop) throw Stopped()
            if (c.isDirectory) copyFolder(c, File(to, c.name), w) else copyChecked(c, File(to, c.name), w)
        }
        to.setLastModified(f.lastModified())
    }

    private fun copyChecked(f: File, to: File, w: Watch) {
        val read = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 18)
        FileInputStream(f).use { i ->
            FileOutputStream(to).use { o ->
                while (true) {
                    if (w.stop) throw Stopped()
                    val n = i.read(buf); if (n < 0) break
                    read.update(buf, 0, n); o.write(buf, 0, n); w.moved(n / 2L)
                }
                o.flush(); o.fd.sync()
            }
        }
        if (!read.digest().contentEquals(print(to, w))) throw IOException("The copy of ${f.name} didn't match, so it was thrown away")
        to.setLastModified(f.lastModified())
    }

    /** A file's fingerprint: two files with the same one hold the same bytes. */
    fun print(f: File, w: Watch = Quiet): ByteArray {
        val d = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(1 shl 18)
        FileInputStream(f).use { i -> while (true) { if (w.stop) throw Stopped(); val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n); w.moved(n / 2L) } }
        return d.digest()
    }

    fun weigh(f: File): Long = if (f.isDirectory) f.listFiles().orEmpty().sumOf { weigh(it) } else f.length()

    // ---- Names ------------------------------------------------------------------------------------

    fun rename(f: File, name: String): Done {
        val clean = name.trim()
        wrong(clean)?.let { return Done(Did.RENAMED, emptyList(), it) }
        if (clean == f.name) return Done(Did.RENAMED, emptyList())
        val to = File(f.parentFile, clean)
        // Changing only capitals finds the same file, which is not a clash
        val same = to.exists() && runCatching { to.canonicalFile == f.canonicalFile }.getOrDefault(false)
        if (to.exists() && !same && !clean.equals(f.name, ignoreCase = true)) return Done(Did.RENAMED, emptyList(), "There's already a $clean here")
        if (to.exists() || clean.equals(f.name, ignoreCase = true)) {
            val by = free(f.parentFile!!, aside(f.name, 0))
            if (!f.renameTo(by) || !by.renameTo(free(f.parentFile!!, clean))) return Done(Did.RENAMED, emptyList(), "${f.name} couldn't be renamed")
        } else if (!f.renameTo(to)) return Done(Did.RENAMED, emptyList(), "${f.name} couldn't be renamed")
        return Done(Did.RENAMED, listOf(f to to))
    }

    /**
     * Many at once. All of them step aside first, then each takes its new name, so two can swap and a run of numbers
     * can move along by one. If any can't, every one is put back as it was: it is all of them or none.
     */
    fun renameAll(what: List<Pair<File, String>>): Done {
        val l = what.map { (f, n) -> f to File(f.parentFile, n.trim()) }.filter { (a, b) -> a.name != b.name }; fun no(m: String) = Done(Did.RENAMED, emptyList(), m)
        if (l.isEmpty()) return Done(Did.RENAMED, emptyList()); l.forEach { (_, b) -> wrong(b.name)?.let { return no(it) } }
        val mine = l.map { it.first.path.lowercase() }.toSet(); if (l.map { it.second.path.lowercase() }.distinct().size < l.size) return no("Two of them would have the same name")
        l.firstOrNull { (_, b) -> b.exists() && b.path.lowercase() !in mine }?.let { return no("There's already a ${it.second.name} here") }; l.firstOrNull { !it.first.exists() }?.let { return no("${it.first.name} is no longer there") }
        val away = ArrayList<Triple<File, File, File>>(); var done = 0
        fun back(): Boolean { for (k in 0 until done) away[k].let { (_, by, to) -> to.renameTo(by) }; return away.asReversed().all { (from, by, _) -> by.renameTo(from) } }
        for ((n, x) in l.withIndex()) { val by = free(x.first.parentFile!!, aside(x.first.name, n)); if (!x.first.renameTo(by)) { back(); return no("${x.first.name} couldn't be renamed, so none were") }; away += Triple(x.first, by, x.second) }
        for ((from, by, to) in away) { if (to.exists() || !by.renameTo(to)) { back(); return no("${from.name} couldn't be renamed, so none were") }; done++ }
        return Done(Did.RENAMED, l)
    }

    /**
     * Hidden the way the whole phone understands it: a dot in front of the name. Gallery and the other file
     * apps leave it out too. Showing takes the dot away again.
     */
    fun hide(what: List<File>) = each(Did.HIDDEN, what, Quiet) { f -> if (f.name.startsWith(".")) null else f to retitle(f, "." + f.name) }
    fun show(what: List<File>) = each(Did.SHOWN, what, Quiet) { f -> val n = f.name.trimStart('.'); if (n == f.name || n.isEmpty()) null else f to retitle(f, n) }
    private fun retitle(f: File, name: String): File {
        if (!f.exists()) throw Refused("${f.name} is no longer there")
        return free(f.parentFile!!, name).also { if (!f.renameTo(it)) throw IOException("${f.name} couldn't be changed") }
    }

    /** An empty text file, ready to be opened and written in. */
    fun note(parent: File, name: String): Done {
        val typed = name.trim(); wrong(typed)?.let { return Done(Did.MADE, emptyList(), it) }
        val clean = if (Kind.ending(typed).isEmpty()) "$typed.txt" else typed; val f = File(parent, clean)
        if (f.exists()) return Done(Did.MADE, emptyList(), "There's already a $clean here")
        return if (runCatching { f.createNewFile() }.getOrDefault(false)) Done(Did.MADE, listOf(parent to f)) else Done(Did.MADE, emptyList(), "$clean couldn't be made here")
    }

    /** Byte for byte, read now: what must hold before a copy may go to the bin. */
    fun same(a: File, b: File, w: Watch = Quiet): Boolean {
        if (!a.isFile || !b.isFile || a.length() != b.length() || a.canonicalPath == b.canonicalPath) return false
        val x = ByteArray(1 shl 18); val y = ByteArray(1 shl 18)
        FileInputStream(a).use { i -> FileInputStream(b).use { j ->
            while (true) {
                if (w.stop) throw Stopped()
                val n = fill(i, x); val m = fill(j, y)
                w.moved(n.toLong()); if (n != m) return false; if (n == 0) return true
                for (k in 0 until n) if (x[k] != y[k]) return false
            }
        } }
    }

    /** Reads until [b] is full or the file ends. (Java's own readNBytes only came with Android 13.) */
    private fun fill(i: FileInputStream, b: ByteArray): Int { var n = 0; while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) break; n += k }; return n }

    /** Bins copies, each only if its keeper still stands and still holds the very same bytes. [pairs]: keeper to copy. */
    fun binCopies(pairs: List<Pair<File, File>>, w: Watch = Quiet): Done {
        val good = ArrayList<File>(); var odd = 0
        for ((i, p) in pairs.withIndex()) {
            if (w.stop) return Done(Did.BINNED, emptyList(), "Stopped")
            w.at(i, pairs.size, p.second.name)
            try { if (same(p.first, p.second, w)) good += p.second else odd++ } catch (e: Stopped) { return Done(Did.BINNED, emptyList(), "Stopped") } catch (e: IOException) { odd++ }
        }
        val d = bin(good, w)
        return if (odd > 0 && d.problem == null) d.copy(problem = "$odd had changed since, so ${if (odd == 1) "it was" else "they were"} left alone") else d
    }

    fun make(parent: File, name: String): Done {
        val clean = name.trim()
        wrong(clean)?.let { return Done(Did.MADE, emptyList(), it) }
        val f = File(parent, clean)
        if (f.exists()) return Done(Did.MADE, emptyList(), "There's already a $clean here")
        return if (f.mkdir()) Done(Did.MADE, listOf(parent to f)) else Done(Did.MADE, emptyList(), "$clean couldn't be made here")
    }

    /** Why a name can't be used, in words, or null. */
    fun wrong(name: String): String? = when {
        name.isEmpty() || name == "." || name == ".." -> "It needs a name"
        name.any { it in "/\\:*?\"<>|" || it.code < 32 } -> "A name can't have / \\ : * ? \" < > or |"
        name.toByteArray().size > 240 -> "That name is too long"
        else -> null
    }

    // ---- The bin ----------------------------------------------------------------------------------

    /** Something in the bin: [id] is its own folder there, holding the thing and a note of where it was. */
    data class Binned(val id: String, val file: File, val from: File, val at: Long)

    fun bin(what: List<File>, w: Watch = Quiet) = each(Did.BINNED, what, w) { f ->
        if (!f.exists()) throw Refused("${f.name} is no longer there")
        if (!bin.isDirectory && !bin.mkdirs()) throw IOException("The bin couldn't be made")
        // Kept out of the gallery and music apps
        File(bin, ".nomedia").let { if (!it.exists()) it.createNewFile() }
        var n = now(); while (File(bin, n.toString()).exists()) n++
        val slot = File(bin, n.toString())
        if (!slot.mkdir()) throw IOException("The bin couldn't be used")
        // The note first, so nothing is ever in the bin without a way home
        File(slot, NOTE).writeText(URLEncoder.encode(f.path, "UTF-8") + "\n" + now())
        try { f to moveOne(f, File(slot, f.name), w) } catch (e: IOException) { if (slot.listFiles().orEmpty().all { it.name == NOTE }) slot.deleteRecursively(); throw e }
    }

    fun binned(): List<Binned> = bin.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { slot ->
        val note = runCatching { File(slot, NOTE).readLines() }.getOrNull() ?: return@mapNotNull null
        val f = slot.listFiles().orEmpty().firstOrNull { it.name != NOTE } ?: return@mapNotNull null
        Binned(slot.name, f, File(URLDecoder.decode(note[0], "UTF-8")), note.getOrNull(1)?.toLongOrNull() ?: 0L)
    }.sortedByDescending { it.at }

    /** Puts it back where it was, making its folder again if that has gone. Never over something newer. */
    fun restore(b: Binned): File {
        val home = b.from.parentFile!!
        if (!home.isDirectory && !home.mkdirs()) throw IOException("${home.name} couldn't be made again")
        val back = moveOne(b.file, free(home, b.from.name), Quiet)
        File(bin, b.id).deleteRecursively()
        return back
    }

    /** Several at once, and with a way back, like any other job. */
    fun putBack(l: List<Binned>): Done {
        val steps = ArrayList<Pair<File, File>>()
        for (b in l) try { steps += b.file to restore(b) } catch (e: IOException) { return Done(Did.RESTORED, steps, e.message) }
        return Done(Did.RESTORED, steps)
    }

    /** The only thing in Schedario that deletes for good. */
    fun forget(b: List<Binned>, w: Watch = Quiet) {
        for ((i, x) in b.withIndex()) {
            if (w.stop) return; w.at(i, b.size, x.file.name)
            // File by file, so a large folder shows how far it has got and can be stopped; its note goes last, so what's left can still be put back
            x.file.walkBottomUp().forEach { f -> if (w.stop) return; val n = if (f.isFile) f.length() else 0L; f.delete(); w.moved(n) }
            File(bin, x.id).deleteRecursively()
        }
    }

    /** One archive of all of [what], beside them. It has another name until it is whole, and what went in is never touched. */
    fun zip(what: List<File>, name: String, w: Watch = Quiet): Done {
        val dir = what.first().parentFile!!; val part = free(dir, "$PART$name.zip"); val b = ByteArray(1 shl 16)
        try {
            java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(part))).use { z ->
                what.forEachIndexed { n, top -> w.at(n, what.size, top.name)
                    top.walkTopDown().forEach { f -> if (w.stop) throw Stopped(); val at = f.relativeTo(top.parentFile!!).path; z.putNextEntry(java.util.zip.ZipEntry(if (f.isDirectory) "$at/" else at).apply { time = f.lastModified() }); if (f.isFile) FileInputStream(f).use { i -> while (true) { if (w.stop) throw Stopped(); val k = i.read(b); if (k < 0) break; z.write(b, 0, k); w.moved(k.toLong()) } }; z.closeEntry() } }
            }
            val to = free(dir, "$name.zip"); if (!part.renameTo(to)) throw IOException("The archive couldn't be made"); return Done(Did.ZIPPED, listOf(what.first() to to))
        } catch (e: IOException) { part.delete(); return Done(Did.ZIPPED, emptyList(), e.message ?: "The archive couldn't be made") }
    }

    // ---- Undo ---------------------------------------------------------------------------------------

    /** Puts a job back. Returns what couldn't be, in words, or null when all of it was. */
    fun undo(d: Done): String? {
        var left: String? = null
        if (d.did == Did.RENAMED && d.steps.size > 1) return renameAll(d.steps.map { (from, to) -> to to from.name }).problem
        for ((from, to) in d.steps.asReversed()) try {
            when (d.did) {
                Did.MOVED, Did.RENAMED, Did.HIDDEN, Did.SHOWN -> {
                    if (!to.exists()) throw Refused("${to.name} is no longer there")
                    val home = from.parentFile!!
                    if (!home.isDirectory && !home.mkdirs()) throw Refused("${home.name} is no longer there")
                    // By way of another name, because changing only capitals back finds the very same file
                    val by = moveOne(to, free(home, aside(from.name, 0)), Quiet)
                    if (!by.renameTo(free(home, from.name))) throw IOException("${from.name} couldn't be put back")
                }
                // The copy goes to the bin rather than away: it may have been worked on since
                Did.COPIED, Did.RESTORED, Did.ZIPPED -> if (to.exists()) bin(listOf(to)).problem?.let { throw IOException(it) }
                Did.BINNED -> restore(binned().firstOrNull { it.file == to } ?: throw Refused("${from.name} is no longer in the bin"))
                Did.MADE -> if (if (to.isFile) to.length() == 0L else to.listFiles().isNullOrEmpty()) to.delete() else throw Refused("${to.name} has something in it now")
            }
        } catch (e: IOException) { left = e.message }
        return left
    }

    /** Clears half-made copies a stopped or killed job left in [folder]. Originals are never touched: they still stand. */
    fun tidy(folder: File) = folder.listFiles().orEmpty().forEach { f ->
        if (f.name.startsWith(PART)) f.deleteRecursively()
        // A file that had only stepped aside to take a new name is the original itself: it gets its own name back
        else if (f.name.startsWith(ASIDE)) f.renameTo(free(folder, f.name.removePrefix(ASIDE).substringAfter('-')))
    }
    private fun aside(name: String, n: Int) = "$ASIDE$n-" + if (name.toByteArray().size > 220) name.takeLast(60) else name

    companion object {
        const val PART = ".schedario-part-"; const val ASIDE = ".schedario-name-"
        private const val NOTE = ".note"

        /** [name] in [dir], or the first of "name (2)", "name (3)"… that isn't taken. */
        fun free(dir: File, name: String): File {
            var f = File(dir, name); if (!f.exists()) return f
            val end = Kind.ending(name).let { if (it.isEmpty()) "" else name.takeLast(it.length + 1) }
            val stem = name.dropLast(end.length)
            var n = 2
            while (f.exists()) f = File(dir, "$stem (${n++})$end")
            return f
        }
    }
}
