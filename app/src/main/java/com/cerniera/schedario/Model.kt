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
    val size: Long,
    /** Last changed, in ms. */
    val date: Long,
    /** When a photo or video was taken, in ms; 0 when the phone doesn't know. */
    val taken: Long = 0L,
    /** How many things a folder holds; -1 when Android keeps it closed. */
    val count: Int = 0,
) {
    val kind: Kind get() = if (dir) Kind.FOLDER else Kind.of(name)
    val hidden get() = name.startsWith(".")
}

enum class By(val word: String) { NAME("name"), DATE("date"), TAKEN("date taken"), SIZE("size"), TYPE("type") }
enum class Show { GRID, LIST }

/** How one folder is shown. [step] is its zoom: 0 small, 1 medium, 2 large. */
data class Look(val by: By = By.DATE, val up: Boolean = false, val show: Show = Show.LIST, val step: Int = 1) {
    fun save(deep: Boolean) = listOf(by.name, if (up) "up" else "down", show.name, step, if (deep) "deep" else "here").joinToString(",")

    companion object {
        fun read(s: String?): Pair<Look, Boolean>? {
            val p = s?.split(",") ?: return null
            if (p.size != 5) return null
            return runCatching { Look(By.valueOf(p[0]), p[1] == "up", Show.valueOf(p[2]), p[3].toInt().coerceIn(0, 2)) to (p[4] == "deep") }.getOrNull()
        }

        /** What a folder nobody has set opens as: pictures and videos as a gallery, folders as drawers, the rest as a list. */
        fun guess(items: List<Item>): Look {
            val files = items.count { !it.dir }
            val seen = items.count { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO }
            return Look(show = if (files == 0 || seen * 2 > files) Show.GRID else Show.LIST)
        }

        /** Names read upwards, dates and sizes from the newest and largest down. */
        fun natural(by: By) = by == By.NAME || by == By.TYPE
    }
}

/** One order for a folder. The list, the gallery and the viewer all read this, so they can't disagree. */
object Order {
    fun sort(items: List<Item>, look: Look): List<Item> {
        val key: Comparator<Item> = when (look.by) {
            By.NAME -> Comparator { a, b -> names(a.name, b.name) }
            By.DATE -> compareBy { it.date }
            By.TAKEN -> compareBy { if (it.taken > 0) it.taken else it.date }
            // A folder's own size isn't known without reading all of it, so folders go by how much they hold
            By.SIZE -> compareBy { if (it.dir) it.count.toLong() else it.size }
            By.TYPE -> Comparator { a, b -> a.kind.ordinal.compareTo(b.kind.ordinal).takeIf { it != 0 } ?: Kind.ending(a.name).compareTo(Kind.ending(b.name)) }
        }
        val way = if (look.up) key else key.reversed()
        // Folders first either way round; what ties is settled by name, so the order never shuffles
        return items.sortedWith(Comparator<Item> { a, b -> b.dir.compareTo(a.dir) }.then(way).then { a, b -> names(a.name, b.name) }.thenBy { it.path })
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
 * Which look a folder wears: its own, else the nearest folder above that was set "for everything inside",
 * else the one set for every folder, else none (and it is guessed from what it holds).
 */
class Looks(private val get: (String) -> String?) {
    fun of(path: String): Look? {
        Look.read(get(path))?.let { return it.first }
        var up = path.substringBeforeLast('/', "")
        while (up.isNotEmpty()) {
            Look.read(get(up))?.let { (l, deep) -> if (deep) return l }
            up = up.substringBeforeLast('/', "")
        }
        return Look.read(get(EVERY))?.first
    }
    fun own(path: String) = Look.read(get(path)) != null

    companion object { const val EVERY = "*" }
}
