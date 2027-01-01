package com.cerniera.schedario

/** What a file is, from its name: decides how it is drawn, how it opens and where Type sorts it. */
enum class Kind(val word: String) {
    FOLDER("Folder"), IMAGE("Picture"), VIDEO("Video"), AUDIO("Sound"), PDF("PDF"), TEXT("Document"),
    SHEET("Spreadsheet"), ZIP("Archive"), APP("App"), OTHER("File");

    /** Opened inside Schedario, and so part of what swiping goes through. */
    val plays get() = this == IMAGE || this == VIDEO || this == AUDIO

    companion object {
        private val byEnd = HashMap<String, Kind>().apply {
            fun all(k: Kind, ends: String) = ends.split(" ").forEach { put(it, k) }
            all(IMAGE, "jpg jpeg png webp gif heic heif bmp avif")
            all(VIDEO, "mp4 m4v mkv webm 3gp mov ts")
            all(AUDIO, "mp3 m4a aac flac ogg opus wav amr mid")
            all(PDF, "pdf")
            all(TEXT, "txt md doc docx odt rtf log json xml html htm epub ppt pptx")
            all(SHEET, "xls xlsx csv ods")
            all(ZIP, "zip rar 7z tar gz")
            all(APP, "apk apks xapk")
        }

        fun of(name: String): Kind = byEnd[ending(name)] ?: OTHER

        /** The letters after the last dot, lower case; none for "notes" or ".hidden". */
        fun ending(name: String): String {
            val dot = name.lastIndexOf('.')
            return if (dot <= 0 || dot == name.length - 1) "" else name.substring(dot + 1).lowercase()
        }
    }
}

/** One thing in a folder, as it was when the folder was read. */
data class Item(
    val path: String,
    val name: String,
    val dir: Boolean,
    /** A folder's is everything in it, all the way down, once the phone has been read; 0 until then. */
    val size: Long,
    /** Last changed, in ms. */
    val date: Long,
    /** When a photo or video was taken, in ms; 0 when the phone doesn't know. */
    val taken: Long = 0L,
    /** How many things a folder holds; -1 when Android keeps it closed. */
    val count: Int = 0,
    /** A folder's newest file, however deep; 0 when it has none, -1 until the phone has been read. */
    val newest: Long = 0L,
    /** Where something in the bin came from. */
    val from: String? = null,
) {
    /** When it last changed: for a folder, when anything in it did. */
    val fresh get() = maxOf(date.takeIf { !dir || newest <= 0L } ?: 0L, newest)
    val kind: Kind get() = if (dir) Kind.FOLDER else Kind.of(name)
    val hidden get() = name.startsWith(".")
}

enum class By(val word: String) { NAME("name"), DATE("date"), TAKEN("date taken"), SIZE("size"), TYPE("type") }

/** How one folder is shown in one panel. [cols] is how many sit side by side: 0 leaves it to Schedario, 1 is a list. */
data class Look(val by: By = By.DATE, val up: Boolean = false, val cols: Int = 0, val group: Boolean = true) {
    fun save(deep: Boolean) = listOf(by.name, if (up) "up" else "down", cols, (if (deep) "deep" else "here") + if (group) "" else "-flat").joinToString(",")

    companion object {
        const val MOST = 6

        fun read(s: String?): Pair<Look, Boolean>? {
            val p = s?.split(",") ?: return null
            return runCatching {
                when (p.size) {
                    4 -> Look(By.valueOf(p[0]), p[1] == "up", p[2].toInt().coerceIn(0, MOST), !p[3].endsWith("-flat")) to p[3].startsWith("deep")
                    // As builds up to 14 kept it: by, up, GRID or LIST, zoom, deep
                    5 -> Look(By.valueOf(p[0]), p[1] == "up", if (p[2] == "LIST") 1 else 0) to (p[4] == "deep")
                    else -> null
                }
            }.getOrNull()
        }

        /** Mostly pictures and videos: shown as pictures, and no names needed under them. */
        fun pictured(items: List<Item>): Boolean { val files = items.count { !it.dir }; return files > 0 && items.count { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO } * 2 > files }

        /** How a place nobody has set is ordered: the drawer and what could go by weight, files by date. */
        fun first(path: String, home: String) = if (path == home || path == Sets.TYPES || path.startsWith(Sets.CLEAR) || path.startsWith(Sets.MONTH)) Look(By.SIZE) else Look()

        /** What a folder nobody has set opens as. */
        fun cols(l: Look, items: List<Item>) = if (l.cols > 0) l.cols else if (pictured(items)) 3 else 1

        /** Names read upwards, dates and sizes from the newest and largest down. */
        fun natural(by: By) = by == By.NAME || by == By.TYPE
    }
}

/** One order for a folder. The list, the gallery and the viewer all read this, so they can't disagree. */
object Order {
    fun sort(items: List<Item>, look: Look, mixed: Boolean = false): List<Item> {
        val key: Comparator<Item> = when (look.by) {
            By.NAME -> Comparator { a, b -> names(a.name, b.name) }
            By.DATE -> compareBy { it.fresh }
            By.TAKEN -> compareBy { if (it.taken > 0) it.taken else it.fresh }
            By.SIZE -> compareBy { it.size }
            By.TYPE -> Comparator { a, b -> a.kind.ordinal.compareTo(b.kind.ordinal).takeIf { it != 0 } ?: Kind.ending(a.name).compareTo(Kind.ending(b.name)) }
        }
        val way = if (look.up) key else key.reversed()
        // Folders first either way round; what ties is settled by name, so the order never shuffles
        return items.sortedWith(Comparator<Item> { a, b -> if (mixed) 0 else b.dir.compareTo(a.dir) }.then(way).then { a, b -> names(a.name, b.name) }.thenBy { it.path })
    }

    /** What the viewer swipes through: the pictures, videos and sounds, exactly as the folder lists them. */
    fun played(sorted: List<Item>) = sorted.filter { !it.dir && it.kind.plays }

    /** Names as people read them: "Clip 2" before "Clip 10", capitals ignored. */
    fun names(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                val si = i; val sj = j
                while (i < a.length && a[i] in '0'..'9') i++
                while (j < b.length && b[j] in '0'..'9') j++
                val x = a.substring(si, i).trimStart('0'); val y = b.substring(sj, j).trimStart('0')
                if (x.length != y.length) return x.length.compareTo(y.length)
                x.compareTo(y).let { if (it != 0) return it }
            } else {
                a[i].lowercaseChar().compareTo(b[j].lowercaseChar()).let { if (it != 0) return it }
                i++; j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }
}

/**
 * Guide cards (Mechack, 28 Dec 2026): what a folder is sorted by, written as headings between its files. Each
 * heading comes once, with its folders and then its files under it, so none is said twice as in Solid Explorer.
 */
object Guide {
    class Group(val name: String, val items: List<Item>)
    private val plural = mapOf(Kind.FOLDER to "Folders", Kind.IMAGE to "Photos", Kind.VIDEO to "Films", Kind.AUDIO to "Music", Kind.PDF to "PDFs", Kind.TEXT to "Documents", Kind.SHEET to "Spreadsheets", Kind.ZIP to "Archives", Kind.APP to "Install files", Kind.OTHER to "Other files")

    fun name(i: Item, by: By, today: java.time.LocalDate, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String = when (by) {
        By.NAME -> i.name.trimStart('.').firstOrNull()?.uppercaseChar().let { if (it == null) "Other" else if (it in '0'..'9') "0 to 9" else if (it.isLetter()) "$it" else "Other" }
        By.TYPE -> plural.getValue(i.kind)
        By.SIZE -> i.size.let { if (it >= 1_000_000_000) "Over 1 GB" else if (it >= 100_000_000) "100 MB to 1 GB" else if (it >= 10_000_000) "10 to 100 MB" else if (it >= 1_000_000) "1 to 10 MB" else if (it > 0) "Under 1 MB" else "Empty" }
        By.DATE, By.TAKEN -> {
            val d = java.time.Instant.ofEpochMilli(if (by == By.TAKEN && i.taken > 0) i.taken else i.fresh).atZone(zone).toLocalDate()
            if (i.fresh <= 0) "No date" else if (d == today) "Today" else if (d == today.minusDays(1)) "Yesterday" else if (d < today && d > today.minusDays(7)) "This week" else d.format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", java.util.Locale.UK))
        }
    }

    /** Null when headings would say nothing: turned off, or everything under one. */
    fun of(items: List<Item>, l: Look, today: java.time.LocalDate = java.time.LocalDate.now()): List<Group>? {
        if (!l.group || items.size < 2) return null
        val m = LinkedHashMap<String, ArrayList<Item>>(); for (i in Order.sort(items, l, true)) m.getOrPut(name(i, l.by, today)) { ArrayList() } += i
        return if (m.size < 2) null else m.map { (n, v) -> Group(n, v.filter { it.dir } + v.filter { !it.dir }) }
    }

    /** One line of the page: headings side by side, or files. Columns are counted across [Line.of]. */
    class Slot(val group: Int, val item: Int, val col: Int, val wide: Int)
    class Line(val heads: Boolean, val slots: List<Slot>)

    /** [least]: the fewest columns a heading can be read in. Groups small enough share a line, so none leaves a hole beside it. */
    fun lines(count: Int, groups: List<Group>?, cols: Int, share: Boolean, least: Int = 1): List<Line> {
        fun run(from: Int, n: Int) = (0 until n step cols).map { a -> Line(false, (a until minOf(n, a + cols)).map { Slot(-1, from + it, it - a, 1) }) }
        if (groups == null) return run(0, count)
        val out = ArrayList<Line>(); var from = 0; var k = 0
        while (k < groups.size) {
            var used = 0; val row = ArrayList<Pair<Int, Int>>()
            if (share) while (k + row.size < groups.size) { val w = maxOf(least, groups[k + row.size].items.size); if (used + w > cols) break; row += (k + row.size) to w; used += w }
            if (row.size < 2) { val g = groups[k]; out += Line(true, listOf(Slot(k, from, 0, cols))); out += run(from, g.items.size); from += g.items.size; k++; continue }
            var col = 0; val heads = ArrayList<Slot>(); val files = ArrayList<Slot>()
            row.forEachIndexed { j, (g, w) -> heads += Slot(g, from, col, if (j == row.lastIndex) cols - col else w); groups[g].items.indices.forEach { files += Slot(g, from + it, col + it, 1) }; from += groups[g].items.size; col += w }
            out += Line(true, heads); out += Line(false, files); k += row.size
        }
        return out
    }
}

/**
 * Which look a folder wears in a panel: its own there, else the one it had before panels kept their own,
 * else the nearest folder above set "for the folders inside too", else none.
 * Each panel keeps its own, so one folder can stand in two orders side by side (Mechack, 27 Dec 2026).
 */
class Looks(private val home: String, private val get: (String) -> String?) {
    fun of(side: Int, path: String): Look? {
        own(side, path)?.let { return it.first }
        var up = path.substringBeforeLast('/', "")
        while (up.isNotEmpty()) {
            // The first page counts its columns in lines, which means nothing to a folder of files
            own(side, up)?.let { (l, deep) -> if (deep) return if (up == home) l.copy(cols = 0) else l }
            up = up.substringBeforeLast('/', "")
        }
        return Look.read(get(EVERY))?.first
    }
    fun own(side: Int, path: String) = Look.read(get(key(side, path))) ?: Look.read(get(path))

    companion object {
        const val EVERY = "*"
        fun key(side: Int, path: String) = "$side|$path"
    }
}
