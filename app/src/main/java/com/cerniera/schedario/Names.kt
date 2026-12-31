package com.cerniera.schedario

import java.io.File

/** Many names at once (Mechack, 31 Dec 2026: "no bulk rename"). Pure words, so they're tested; [Hands.renameAll] does the renaming. */
object Names {
    enum class How(val word: String) { NEW("New name"), SWAP("Replace"), ADD("Add"), CAPS("Capitals") }
    enum class Caps(val word: String) { FIRST("First letter"), EACH("Each Word"), LOW("lower"), UP("UPPER") }
    data class Recipe(val how: How = How.NEW, val name: String = "", val digits: Int = 0, val from: Int = 1, val keep: Boolean = false, val date: Boolean = false, val find: String = "", val to: String = "", val before: String = "", val after: String = "", val caps: Caps = Caps.FIRST)

    /** The name, and the ending that says what kind of file it is, which is never touched. */
    fun split(name: String, dir: Boolean): Pair<String, String> { val e = if (dir) "" else Kind.ending(name); return if (e.isEmpty() || e.length > 8 || e.any { !it.isLetterOrDigit() }) name to "" else name.dropLast(e.length + 1) to name.takeLast(e.length + 1) }
    private fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()

    /** The new name of the [n]th of them. Asked for nothing, it keeps its own. */
    fun made(r: Recipe, n: Int, i: Item): String {
        val (stem, end) = split(i.name, i.dir)
        val s = when (r.how) {
            How.NEW -> { val l = ArrayList<String>(); if (r.name.isNotBlank()) l += r.name.trim(); if (r.keep) l += stem; if (r.date) l += day(if (i.taken > 0) i.taken else i.fresh); if (l.isEmpty()) stem else { if (r.digits > 0) l += (n + r.from).toString().padStart(r.digits, '0'); l.joinToString(" ") } }
            How.SWAP -> if (r.find.isEmpty()) stem else stem.replace(r.find, r.to, true)
            How.ADD -> r.before + stem + r.after
            How.CAPS -> when (r.caps) { Caps.LOW -> stem.lowercase(); Caps.UP -> stem.uppercase(); Caps.FIRST -> stem.lowercase().replaceFirstChar { it.uppercaseChar() }; Caps.EACH -> { var start = true; stem.lowercase().map { c -> (if (start) c.uppercaseChar() else c).also { start = c == ' ' || c == '_' || c == '-' } }.joinToString("") } }
        }
        return s.trim() + end
    }
    fun all(r: Recipe, l: List<Item>) = l.mapIndexed { n, i -> made(r, n, i) }

    /** How wide the numbers must be for them to stay in order. */
    fun digits(n: Int) = if (n < 2) 0 else if (n > 99) 3 else 2

    /** Which of them can't have the name they'd get: another has it, or gets it, or no file can. [others]: what else is in each folder, in small letters. */
    fun clashes(l: List<Item>, names: List<String>, wrong: (String) -> String?, others: (String) -> Set<String>): Set<Int> {
        fun key(n: Int) = l[n].path.substringBeforeLast('/') + "/" + names[n].lowercase()
        val seen = HashMap<String, Int>(); l.indices.forEach { seen[key(it)] = (seen[key(it)] ?: 0) + 1 }
        return l.indices.filter { seen[key(it)]!! > 1 || wrong(names[it]) != null || names[it].lowercase() in others(l[it].path.substringBeforeLast('/')) }.toSet()
    }
    /** What else is in [folder], besides those being renamed. */
    fun others(folder: String, l: List<Item>): Set<String> { val mine = l.map { it.path }.toSet(); return File(folder).list().orEmpty().filter { "$folder/$it" !in mine }.map { it.lowercase() }.toSet() }
}
