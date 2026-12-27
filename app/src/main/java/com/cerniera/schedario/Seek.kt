package com.cerniera.schedario

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Search that reads plain words, as Nodo does: "videos over 1 gb", "pdf this week", "harbour". What it
 * understood is said back in [says], so a wrong reading is seen at once. Anything left over is part of a name.
 */
class Seek(typed: String, today: LocalDate = LocalDate.now(), private val zone: ZoneId = ZoneId.systemDefault()) {
    private val tests = ArrayList<(Leaf) -> Boolean>()
    private val said = ArrayList<String>()
    private val words: List<String>
    val empty = typed.isBlank()
    private var wantsHidden = false

    init {
        var s = " " + typed.lowercase().trim() + " "
        fun take(re: String, f: (MatchResult) -> Pair<(Leaf) -> Boolean, String>) { Regex(re).find(s)?.let { m -> val (t, w) = f(m); s = s.replaceRange(m.range, " "); tests += t; said += w } }
        fun bytes(m: MatchResult) = (m.groupValues[1].toDouble() * when (m.groupValues[2][0]) { 'k' -> 1e3; 'm' -> 1e6; else -> 1e9 }).toLong()
        val much = "\\s*(\\d+(?:\\.\\d+)?)\\s*(kb|mb|gb)\\b"
        take("\\b(?:over|bigger than|larger than|more than|above)$much") { m -> val b = bytes(m); Pair({ l: Leaf -> !l.dir && l.size > b }, "over ${m.groupValues[1]} ${m.groupValues[2].uppercase()}") }
        take("\\b(?:under|smaller than|less than|below)$much") { m -> val b = bytes(m); Pair({ l: Leaf -> !l.dir && l.size < b }, "under ${m.groupValues[1]} ${m.groupValues[2].uppercase()}") }
        for ((re, k, w) in KINDS) take("\\b(?:$re)\\b") { Pair({ l: Leaf -> !l.dir && Kind.of(l.name) == k }, w) }
        fun since(from: LocalDate, to: LocalDate? = null): (Leaf) -> Boolean { val a = from.atStartOfDay(zone).toInstant(); val b = to?.atStartOfDay(zone)?.toInstant(); return { l -> !l.dir && Instant.ofEpochMilli(l.date).let { it >= a && (b == null || it < b) } } }
        take("\\btoday\\b") { since(today) to "changed today" }
        take("\\byesterday\\b") { since(today.minusDays(1), today) to "changed yesterday" }
        take("\\b(?:this|last) week\\b") { since(today.minusDays(6)) to "from the last seven days" }
        take("\\bthis month\\b") { since(today.withDayOfMonth(1)) to "from this month" }
        take("\\blast month\\b") { since(today.withDayOfMonth(1).minusMonths(1), today.withDayOfMonth(1)) to "from last month" }
        take("\\bthis year\\b") { since(today.withDayOfYear(1)) to "from this year" }
        take("\\bhidden\\b") { wantsHidden = true; Pair({ l: Leaf -> l.hid }, "hidden") }
        words = s.split(Regex("\\s+")).filter { it.isNotEmpty() && (tests.isEmpty() || it !in LINK) }
        if (words.isNotEmpty()) said += "named “${words.joinToString(" ")}”"
    }

    val says get() = said.joinToString(", ")

    /** What fits, the newest first. */
    fun run(s: Snap, hidden: Boolean): List<Leaf> = if (empty) emptyList() else s.all.filter { l ->
        (hidden || wantsHidden || !l.hid) && tests.all { it(l) } && (words.isEmpty() || l.name.lowercase().let { n -> words.all { it in n } })
    }.sortedWith(compareByDescending<Leaf> { it.date }.thenBy { it.path })

    private companion object {
        val KINDS = listOf(Triple("videos?|films?|clips?", Kind.VIDEO, "videos"), Triple("pictures?|photos?|images?", Kind.IMAGE, "pictures"), Triple("sounds?|music|songs?|audio|recordings?", Kind.AUDIO, "sounds"),
            Triple("pdfs?", Kind.PDF, "PDFs"), Triple("spreadsheets?|sheets?", Kind.SHEET, "spreadsheets"), Triple("documents?|docs?", Kind.TEXT, "documents"), Triple("zips?|archives?", Kind.ZIP, "archives"), Triple("apks?|apps?", Kind.APP, "apps"))
        val LINK = setOf("from", "in", "the", "and", "of", "my", "all", "files", "file")
    }
}
