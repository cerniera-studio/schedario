package com.cerniera.schedario

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Reads folders and makes the small pictures, always off the main thread. */
object Reader {
    val main = Handler(Looper.getMainLooper())
    private val reading = Executors.newFixedThreadPool(2) { Thread(it, "reading").apply { priority = Thread.NORM_PRIORITY } }
    /** The newest wish first: what has scrolled into view matters more than what has scrolled past. */
    private val drawing = java.util.concurrent.ThreadPoolExecutor(3, 3, 1, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) }) { Thread(it, "thumbs").apply { priority = Thread.MIN_PRIORITY + 1 } }

    val HOME: File get() = Environment.getExternalStorageDirectory()
    fun title(path: String) = when (path) { HOME.path -> "Folders"; Pane.START -> "Home"; Pane.BIN -> "Recycle Bin"; Pane.TWINS -> "Copies"; else -> Sets.name(path) ?: path.substringAfterLast('/') }
    fun later(f: () -> Unit) = reading.execute(f)

    /** What is in [dir], unsorted; null when Android keeps it closed or it has gone. */
    fun list(dir: File, hidden: Boolean): List<Item>? = dir.listFiles()?.mapNotNull { f ->
        if (f.name.startsWith(Hands.PART) || f.name.startsWith(Hands.ASIDE) || (!hidden && f.name.startsWith("."))) return@mapNotNull null
        val d = f.isDirectory
        Item(f.path, f.name, d, if (d) 0L else f.length(), f.lastModified(), count = if (d) f.list()?.count { hidden || !it.startsWith(".") } ?: -1 else 0)
    }

    /** When each photo and video in [dir] was taken, as the phone's own gallery knows it. */
    private fun taken(c: Context, dir: File): Map<String, Long> = runCatching {
        val out = HashMap<String, Long>()
        c.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_TAKEN),
            "${MediaStore.MediaColumns.DATA} LIKE ? AND ${MediaStore.MediaColumns.DATE_TAKEN} > 0", arrayOf(dir.path.replace("_", "_") + "/%"), null)?.use { q ->
            while (q.moveToNext()) out[q.getString(0)] = q.getLong(1)
        }
        out
    }.getOrDefault(emptyMap())

    fun folder(c: Context, path: String, hidden: Boolean, then: (List<Item>?) -> Unit) = reading.execute {
        val dir = File(path)
        var l = runCatching { list(dir, hidden) }.getOrNull()
        if (l != null && l.any { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO }) { val t = taken(c, dir); if (t.isNotEmpty()) l = l.map { i -> t[i.path]?.let { i.copy(taken = it) } ?: i } }
        main.post { then(l) }
    }

    // ---- The glimpse of what a folder holds, until the phone has been read -------------------------------------------------------

    private val glimpses = ConcurrentHashMap<String, Pair<Long, List<Item>>>()

    /** The newest four files in a folder, looking one level further in when it holds only folders. */
    fun glimpse(i: Item, then: (List<Item>) -> Unit) {
        val stamp = i.date * 31 + i.count
        glimpses[i.path]?.let { (d, l) -> if (d == stamp) { then(l); return } }
        reading.execute {
            val own = File(i.path).listFiles().orEmpty()
            var files = own.filter { it.isFile && !it.name.startsWith(".") }
            if (files.size < 4) files = files + own.filter { it.isDirectory && !it.name.startsWith(".") }.take(12).flatMap { d -> d.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") }.take(200) }
            val four = files.map { Item(it.path, it.name, false, it.length(), it.lastModified()) }.sortedByDescending { it.date }.take(4)
            glimpses[i.path] = stamp to four
            main.post { then(four) }
        }
    }

    // ---- Small pictures -----------------------------------------------------------------------------

    private val small = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt().coerceAtMost(160 shl 20)) { override fun sizeOf(k: String, v: Bitmap) = v.allocationByteCount }
    private val none = ConcurrentHashMap.newKeySet<String>()
    private val asked = ConcurrentHashMap<String, MutableList<(Bitmap?) -> Unit>>()

    private fun key(i: Item, px: Int) = "${i.path}|${i.date}|${i.size}|$px"
    fun drawn(i: Item) = i.path.startsWith(Apps.AT) || when (i.kind) { Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.APP -> true; else -> false }
    fun ready(i: Item, px: Int): Bitmap? = small[key(i, px)]
    /** Any size of it that is ready now. */
    fun near(i: Item): Bitmap? = listOf(256, 192, 320, 128, 384, 96, 448, 512, 640).firstNotNullOfOrNull { ready(i, it) }

    /** Asks for [i]'s picture about [px] across. Files with none (a letter, a zip) are never asked for twice. */
    fun picture(c: Context, i: Item, px: Int, then: (Bitmap?) -> Unit) {
        val k = key(i, px)
        small[k]?.let { then(it); return }
        if (!drawn(i) || k in none) { then(null); return }
        synchronized(asked) { asked[k]?.let { it += then; return }; asked[k] = mutableListOf(then) }
        val app = c.applicationContext
        drawing.execute {
            val b = runCatching { make(app, i, px) }.getOrNull()
            if (b != null) small.put(k, b) else none += k
            main.post { synchronized(asked) { asked.remove(k) }?.forEach { it(b) } }
        }
    }

    private fun make(c: Context, i: Item, px: Int): Bitmap? {
        val f = File(i.path)
        if (i.path.startsWith(Apps.AT)) return icon(c.packageManager.getApplicationIcon(i.path.removePrefix(Apps.AT)), px)
        return when (i.kind) {
            Kind.IMAGE -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
                val s = info.size; val k = px.toFloat() / minOf(s.width, s.height)
                if (k < 1f) d.setTargetSize((s.width * k).toInt().coerceAtLeast(1), (s.height * k).toInt().coerceAtLeast(1))
                d.isMutableRequired = false
            }
            Kind.VIDEO -> ThumbnailUtils.createVideoThumbnail(f, Size(px, px), null)
            Kind.AUDIO -> MediaMetadataRetriever().let { m -> try { m.setDataSource(i.path); m.embeddedPicture?.let { a -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(a))) { d, info, _ -> val k = px.toFloat() / minOf(info.size.width, info.size.height); if (k < 1f) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) } } } finally { m.release() } }
            Kind.PDF -> ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
                val h = (px.toFloat() * p.height / p.width).toInt().coerceIn(px / 2, px * 2)
                Bitmap.createBitmap(px, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(-1); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            } } }
            Kind.APP -> c.packageManager.getPackageArchiveInfo(i.path, 0)?.applicationInfo?.let { a -> a.sourceDir = i.path; a.publicSourceDir = i.path; icon(a.loadIcon(c.packageManager), px) }
            else -> null
        }
    }

    private fun icon(d: android.graphics.drawable.Drawable, px: Int) = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, px, px); d.draw(android.graphics.Canvas(b)) }

    fun quieten() { small.trimToSize(small.maxSize() / 3) }
}

/** Sizes and days, in few words. */
object Words {
    fun size(b: Long): String = when {
        b >= 1_000_000_000 -> String.format(java.util.Locale.UK, "%.1f GB", b / 1e9)
        b >= 10_000_000 -> "${Math.round(b / 1e6)} MB"
        b >= 1_000_000 -> String.format(java.util.Locale.UK, "%.1f MB", b / 1e6)
        b >= 1_000 -> "${Math.round(b / 1e3)} KB"
        else -> "$b bytes"
    }

    fun day(ms: Long, now: Long = System.currentTimeMillis()): String {
        val z = java.time.ZoneId.systemDefault()
        val d = java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalDate(); val t = java.time.Instant.ofEpochMilli(now).atZone(z).toLocalDate()
        return when {
            d == t -> "Today"
            d == t.minusDays(1) -> "Yesterday"
            d.year == t.year -> d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK))
            else -> d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK))
        }
    }

    /** The order a folder is in, in words: "smallest first". */
    fun order(l: Look) = when (l.by) { By.NAME -> if (l.up) "A to Z" else "Z to A"; By.SIZE -> if (l.up) "smallest first" else "largest first"; By.TYPE -> if (l.up) "by type, A to Z" else "by type, Z to A"; By.TAKEN -> if (l.up) "first taken first" else "last taken first"; By.DATE -> if (l.up) "oldest first" else "newest first" }
    fun count(n: Int, one: String) = "$n $one${if (n == 1) "" else "s"}"
    fun kind(i: Item) = i.kind.let { k -> if (k == Kind.TEXT && Kind.ending(i.name) == "txt") "Text" else k.word }
    fun moment(ms: Long) = if (ms <= 0) "Never" else day(ms) + java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern(", HH:mm", java.util.Locale.UK))
    fun time(ms: Int): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    /** How long a job still has, as a person would put it. */
    fun left(ms: Long): String { val s = (ms + 999) / 1000; return if (s < 60) "about $s s left" else if (s < 3600) "about ${(s + 30) / 60} min left" else "over an hour left" }

    fun under(i: Item) = "${size(i.size)}, ${day(i.date)}"
}
