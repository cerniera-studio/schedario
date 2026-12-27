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

    enum class Did { MOVED, COPIED, BINNED, RENAMED, MADE }

    /** What a job did: where each thing was, and where it is now. */
    data class Done(val did: Did, val steps: List<Pair<File, File>>, val problem: String? = null)

    class Stopped : IOException("Stopped")
    class Refused(message: String) : IOException(message)

    /** Told how far a job has got, and asked whether to go on. */
    interface Watch {
        fun at(index: Int, of: Int, name: String) {}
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
                    read.update(buf, 0, n); o.write(buf, 0, n)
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
        FileInputStream(f).use { i -> while (true) { if (w.stop) throw Stopped(); val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
        return d.digest()
    }

    private fun weigh(f: File): Long = if (f.isDirectory) f.listFiles().orEmpty().sumOf { weigh(it) } else f.length()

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
            val by = free(f.parentFile!!, PART + clean)
            if (!f.renameTo(by) || !by.renameTo(free(f.parentFile!!, clean))) return Done(Did.RENAMED, emptyList(), "${f.name} couldn't be renamed")
        } else if (!f.renameTo(to)) return Done(Did.RENAMED, emptyList(), "${f.name} couldn't be renamed")
        return Done(Did.RENAMED, listOf(f to to))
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

    /** The only thing in Schedario that deletes for good. */
    fun forget(b: List<Binned>) = b.forEach { File(bin, it.id).deleteRecursively() }

    // ---- Undo ---------------------------------------------------------------------------------------

    /** Puts a job back. Returns what couldn't be, in words, or null when all of it was. */
    fun undo(d: Done): String? {
        var left: String? = null
        for ((from, to) in d.steps.asReversed()) try {
            when (d.did) {
                Did.MOVED, Did.RENAMED -> {
                    if (!to.exists()) throw Refused("${to.name} is no longer there")
                    val home = from.parentFile!!
                    if (!home.isDirectory && !home.mkdirs()) throw Refused("${home.name} is no longer there")
                    // By way of another name, because changing only capitals back finds the very same file
                    val by = moveOne(to, free(home, PART + from.name), Quiet)
                    if (!by.renameTo(free(home, from.name))) throw IOException("${from.name} couldn't be put back")
                }
                // The copy goes to the bin rather than away: it may have been worked on since
                Did.COPIED -> if (to.exists()) bin(listOf(to)).problem?.let { throw IOException(it) }
                Did.BINNED -> restore(binned().firstOrNull { it.file == to } ?: throw Refused("${from.name} is no longer in the bin"))
                Did.MADE -> if (to.listFiles().isNullOrEmpty()) to.delete() else throw Refused("${to.name} has something in it now")
            }
        } catch (e: IOException) { left = e.message }
        return left
    }

    /** Clears half-made copies a stopped or killed job left in [folder]. Originals are never touched: they still stand. */
    fun tidy(folder: File) = folder.listFiles().orEmpty().filter { it.name.startsWith(PART) }.forEach { it.deleteRecursively() }

    companion object {
        const val PART = ".schedario-part-"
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
