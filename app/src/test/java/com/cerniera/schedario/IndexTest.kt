package com.cerniera.schedario

import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class IndexTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var home: File; private lateinit var bin: File; private lateinit var hands: Hands
    @Before fun up() { home = tmp.newFolder("home").canonicalFile; bin = File(home, ".Schedario/bin"); hands = Hands(bin) }
    private fun put(p: String, body: ByteArray, date: Long = 1_000_000) = File(home, p).also { it.parentFile!!.mkdirs(); it.writeBytes(body); it.setLastModified(date) }
    private fun put(p: String, n: Int, date: Long = 1_000_000) = put(p, ByteArray(n) { (it * 31 + p.hashCode()).toByte() }, date)
    private fun snap() = Snap(home.path, Snap.walk(home, home.path, bin.path))
    private fun at(p: String) = "${home.path}/$p"

    @Test fun weighsEveryFolderAllTheWayDown() {
        put("Trips/One/a.jpg", 5000, 3_000_000); put("Trips/b.jpg", 2000, 9_000_000); put("Trips/.c", 10, 99_000_000); put("Docs/n.txt", 7); put(".Schedario/bin/1/x.jpg", 9999)
        val s = snap()
        assertEquals(7010L, s.totals[at("Trips")]!!.size); assertEquals(3, s.totals[at("Trips")]!!.files); assertEquals(9_000_000L, s.totals[at("Trips")]!!.newest); assertEquals(5000L, s.totals[at("Trips/One")]!!.size)
        assertEquals("the bin isn't counted", 7017L, s.totals[home.path]!!.size)
        assertEquals(listOf("b.jpg", "a.jpg"), s.newest[at("Trips")]!!.map { it.name }); assertEquals(at("Trips"), s.top(at("Trips/One/a.jpg")))
    }

    @Test fun keepsUpWithAJobWithoutReadingItAllAgain() {
        put("In/a.jpg", 5000); put("In/Sub/b.jpg", 100); File(home, "Out").mkdirs(); val s = snap()
        val d = hands.move(listOf(File(home, "In/Sub"), File(home, "In/a.jpg")), File(home, "Out")); val t = s.after(d.steps, bin.path); val fresh = snap()
        fun all(x: Snap) = x.all.map { it.path to it.size }.toSet()
        assertEquals(all(fresh), all(t)); assertEquals(5100L, t.totals[at("Out")]!!.size); assertNull(t.totals[at("In")])
        val b = hands.bin(listOf(File(home, "Out/a.jpg"))); assertEquals(all(snap()), all(t.after(b.steps, bin.path)))
        hands.undo(b); assertEquals(all(snap()), all(t.after(b.steps, bin.path).after(b.steps.map { (x, y) -> y to x }, bin.path)))
    }

    @Test fun findsCopiesByWhatTheyHoldNotWhatTheyAreCalled() {
        val body = ByteArray(300_000) { (it % 251).toByte() }; val near = body.clone().also { it[150_000] = 9 }
        put("Pictures/Harbour.jpg", body, 5000); put("Download/IMG_1.jpg", body, 2000); put("Download/near.jpg", near, 1000); put("Download/other.jpg", 300_000); put("Android/media/x.jpg", body); put("Pictures/.hid.jpg", body); put("a.txt", 10); put("b.txt", 10)
        var read = 0; val t = Twins(); val s = snap(); fun look(most: Long = Long.MAX_VALUE) = t.find(s, most, { read++; hands.print(it) })
        assertEquals("too large for now", emptyList<Any>(), look(1000)); assertEquals("the near one is among them until it's read", 2, t.waiting); assertEquals(0, read)
        assertEquals(listOf(listOf("IMG_1.jpg", "Harbour.jpg")), look().map { g -> g.map { it.name } }); assertEquals(3, read); look(); assertEquals("read once", 3, read)
        assertEquals("remembered", 1, Twins(HashMap(t.kept)).find(s, 0, { throw AssertionError() }).size)
    }

    @Test fun aCopyIsBinnedOnlyWhileItsKeeperStillMatches() {
        val a = put("a.jpg", 5000); val same = File(home, "b.jpg").also { a.copyTo(it) }; val changed = File(home, "c.jpg").also { a.copyTo(it); it.appendText("x") }
        val d = hands.binCopies(listOf(a to same, a to changed)); assertFalse(same.exists()); assertTrue(changed.exists()); assertTrue(a.exists()); assertNotNull(d.problem)
        assertNull(hands.undo(d)); assertTrue(same.exists())
        assertFalse("never against itself", hands.same(a, a)); a.delete(); hands.binCopies(listOf(a to same)); assertTrue("no keeper, nothing goes", same.exists())
    }

    @Test fun hidingIsADotAndComesBack() {
        val a = put("P/a.jpg", 10); put("P/.b.jpg", 4); val b = put("P/b.jpg", 5)
        val d = hands.hide(listOf(a, b)); assertEquals(listOf(".a.jpg", ".b (2).jpg"), d.steps.map { it.second.name }); assertNull(hands.undo(d)); assertTrue(a.exists() && b.exists())
        val h = hands.hide(listOf(a)).steps[0].second; hands.show(listOf(h)); assertTrue(a.exists())
    }

    @Test fun aNewFileIsMadeAndOnlyUndoneWhileEmpty() {
        val d = hands.note(home, "Ideas"); val f = File(home, "Ideas.txt"); assertTrue(f.isFile); assertNotNull(hands.note(home, "Ideas").problem); assertNotNull(hands.note(home, "a/b").problem)
        f.writeText("one"); assertNotNull(hands.undo(d)); assertTrue(f.exists()); f.writeText(""); assertNull(hands.undo(d)); assertFalse(f.exists()); assertEquals("list.csv", hands.note(home, "list.csv").steps[0].second.name)
    }

    @Test fun puttingBackSeveralCanBeUndone() {
        val a = put("P/a.jpg", 10); val b = put("P/b.jpg", 5); hands.bin(listOf(a, b)); val d = hands.putBack(hands.binned()); assertTrue(a.exists() && b.exists()); assertNull(hands.undo(d)); assertFalse(a.exists()); assertEquals(2, hands.binned().size)
    }

    // ---- Search ----------------------------------------------------------------------------------------

    private val z = ZoneId.of("Europe/London"); private val day = LocalDate.of(2026, 12, 27)
    private fun l(p: String, mb: Double, ago: Int, dir: Boolean = false) = Leaf("/s/$p", (mb * 1e6).toLong(), day.minusDays(ago.toLong()).atTime(9, 0).atZone(z).toInstant().toEpochMilli(), dir, p.contains("/.") || p.startsWith("."))
    private val phone = Snap("/s", listOf(l("DCIM/IMG_1.jpg", 6.0, 0), l("DCIM/IMG_2.jpg", 3.0, 1), l("DCIM/VID_1.mp4", 1800.0, 5), l("Movies/Harbour film.mp4", 900.0, 40), l("Download/Harbour plan.pdf", 1.0, 3), l("Download/.secret.pdf", 1.0, 2), l("Harbour", 0.0, 90, true)))
    private fun ask(q: String, hidden: Boolean = false) = Seek(q, day, z).run(phone, hidden).map { it.name }

    @Test fun readsPlainWords() {
        assertEquals(listOf("VID_1.mp4"), ask("videos over 1 gb")); assertEquals(listOf("IMG_1.jpg"), ask("pictures over 5 MB this week")); assertEquals(listOf("IMG_1.jpg"), ask("photos from today"))
        assertEquals(listOf("IMG_2.jpg"), ask("yesterday")); assertEquals(listOf("Harbour plan.pdf"), ask("pdf this week")); assertEquals(listOf("Harbour plan.pdf", "Harbour film.mp4", "Harbour"), ask("harbour")); assertEquals(listOf("Harbour film.mp4"), ask("harbour videos under 1.5gb"))
        assertEquals(listOf("Harbour film.mp4"), ask("last month")); assertEquals(emptyList<String>(), ask("")); assertEquals(emptyList<String>(), ask("nothing like it"))
        assertEquals(listOf(".secret.pdf"), ask("hidden pdf")); assertEquals(emptyList<String>(), ask("secret")); assertEquals(listOf(".secret.pdf"), ask("secret", true))
        assertEquals("over 1 GB, videos", Seek("videos over 1 gb", day, z).says); assertEquals("named “harbour plan”", Seek("Harbour plan", day, z).says)
    }

    // ---- The lines --------------------------------------------------------------------------------------------

    @Test fun heavierSinksFurther() { assertEquals(0f, Hang.weight(0, 5), 0f); assertTrue(Hang.weight(9_000_000_000, 9_000_000_000) == 1f) }

    @Test fun theSameFilesCutByTypeAndByWhatCouldGo() {
        val now = 400L * 86_400_000; fun ago(d: Int) = now - d * 86_400_000L
        fun l(p: String, size: Long, days: Int) = Leaf("/s/$p", size, ago(days), false, p.contains("/."))
        val s = Snap("/s", listOf(l("DCIM/a.jpg", 4_000_000, 2), l("DCIM/b.jpg", 6_000_000, 90), l("DCIM/tiny.png", 900, 1), l("DCIM/.trash/c.jpg", 9, 1), l("Pictures/Screenshots/Screenshot_1.png", 700_000, 40), l("Pictures/Screenshots/Screenshot_2.png", 700_000, 3),
            l("Movies/f.mp4", 700_000_000, 200), l("Movies/new.mp4", 90_000_000, 5), l("Music/ring.mp3", 40_000, 300), l("Download/x.pdf", 10, 31), l("Download/y.pdf", 10, 29), l("Download/app.apk", 50, 8), l("Download/z.zip", 600_000_000, 1), l("Android/data/o.mp4", 900_000_000, 300)))
        val m = Sets.of(s, now); fun names(id: String) = m[id]?.all?.map { it.name }.orEmpty()
        assertEquals(listOf("tiny.png", "a.jpg", "Screenshot_2.png", "Screenshot_1.png", "b.jpg"), names(Sets.PHOTOS)); assertEquals("icons don't count towards a usual photo", 2_850_000L, m[Sets.PHOTOS]!!.each); assertEquals(listOf("z.zip"), names(Sets.REST))
        assertEquals(listOf("z.zip", "f.mp4"), names("clear:large")); assertEquals(listOf("f.mp4"), names("clear:media")); assertEquals(listOf("x.pdf"), names("clear:downloads")); assertEquals(listOf("Screenshot_1.png"), names("clear:shots")); assertEquals(listOf("app.apk"), names("clear:installs"))
        // b.jpg is a copy of a.jpg, and the old install file is the one kept of two
        val apk = s.all.first { it.name == "app.apk" }; val o = Sets.apart(m, listOf(listOf(s.all[0], s.all[1]), listOf(apk, l("Documents/app.apk", 50, 60)))); fun at(id: String) = o[id]?.map { it.path }.orEmpty()
        assertEquals("each thing once, under its first reason", listOf("/s/DCIM/b.jpg", "/s/Documents/app.apk"), at(Sets.COPIES)); assertEquals(listOf("/s/Movies/f.mp4"), at(Sets.OLD)); assertEquals("not again among the large", listOf("/s/Download/z.zip"), at(Sets.LARGE)); assertEquals(listOf("/s/Download/x.pdf"), at(Sets.DOWNLOADS))
        assertTrue("the one kept of a set is offered nowhere", o.values.flatten().none { it.path == apk.path || it.path == s.all[0].path });
        assertEquals("nothing is there twice", o.values.flatten().size, o.values.flatten().map { it.path }.toSet().size)
        assertTrue(Sets.gathers(Sets.ROOM) && Sets.gathers(Sets.COPIES) && Sets.gathers(Sets.OLD) && !Sets.gathers(Sets.CACHE) && !Sets.gathers(Sets.APPS) && !Sets.gathers(Sets.PHOTOS))
        val f = tmp.newFile("lots").also { it.writeText(Sets.save(m)) }; val back = Sets.read(f); assertEquals(m.keys, back.keys); assertEquals(m[Sets.FILMS]!!.size, back[Sets.FILMS]!!.size); assertEquals(2_850_000L, back[Sets.PHOTOS]!!.each)
        assertTrue(Sets.has(Sets.PHOTOS) && Sets.has("clear:large") && !Sets.has("bin:") && !Sets.has("/s/DCIM") && !Sets.has(Sets.COPIES)); assertTrue(m.keys.all { Sets.name(it) != null })
    }

    @Test fun everyFileIsInOneMonthOfTheWave() {
        val z = ZoneId.of("Europe/London"); fun at(y: Int, mo: Int, d: Int, h: Int = 12) = java.time.LocalDateTime.of(y, mo, d, h, 0).atZone(z).toInstant().toEpochMilli()
        fun l(p: String, size: Long, t: Long) = Leaf("/s/$p", size, t, false, p.contains("/."))
        val s = Snap("/s", listOf(l("a.jpg", 30, at(2027, 1, 1, 0)), l("ahead.pdf", 5, at(2031, 5, 1)), l("b.mp4", 900, at(2026, 12, 31, 23)), l("c.jpg", 10, at(2026, 12, 1, 0)), l("d.mp3", 7, at(2026, 10, 9)), l("e.mp3", 40, at(2026, 9, 30, 23)), l("f.jpg", 60, at(2019, 2, 2)), l("none.txt", 1, 0), l("x/.hid.jpg", 999, at(2026, 12, 5))))
        val m = Sets.of(s, at(2027, 1, 1, 9), z); val w = Sets.wave(m, 4, java.time.YearMonth.of(2027, 1))
        assertEquals(listOf("Earlier", "Oct", "Nov", "Dec", "Jan"), w.map { it.word }); assertEquals(listOf(101L, 7L, 0L, 910L, 35L), w.map { it.size }); assertEquals("none lost, none twice", 1053L, w.sumOf { it.size })
        assertEquals(Sets.FILMS, w[3].mostly); assertEquals(Sets.PHOTOS, w[4].mostly); assertEquals("December 2026", Sets.name(w[3].id)); assertEquals("Before October 2026", Sets.name(w[0].id))
        assertEquals(setOf("e.mp3", "f.jpg", "none.txt"), Sets.lot(m, w[0].id)!!.all.map { it.name }.toSet()); assertEquals(listOf("b.mp4", "c.jpg"), Sets.lot(m, w[3].id)!!.all.map { it.name }); assertNull(Sets.lot(m, w[2].id))
        assertTrue(w.all { Sets.has(it.id) && Sets.known(it.id) } && !Sets.known("month:soon") && !Sets.known("/s/month:2026-12")); assertEquals(Look(By.SIZE), Look.first(w[3].id, "/s"))
        // As they were last time, before the phone has been read again; and as an older build left them
        val f = tmp.newFile("months").also { it.writeText(Sets.save(m)) }; assertEquals(w.map { it.size to it.mostly }, Sets.wave(Sets.read(f), 4, java.time.YearMonth.of(2027, 1)).map { it.size to it.mostly })
        assertEquals(5L, Sets.read(f.also { it.writeText("type:photos\t5\t1\t9\t2") })[Sets.PHOTOS]!!.size)
    }

    @Test fun emptyingCanBeWatchedAndStopped() {
        val a = put("In/Set/a.bin", 5000); put("In/Set/b.bin", 3000); val c = put("In/c.bin", 2000); hands.bin(listOf(a.parentFile!!, c)); val l = hands.binned(); assertEquals(2, l.size)
        var gone = 0L; hands.forget(l, object : Hands.Watch { override fun moved(n: Long) { gone += n }; override val stop get() = gone >= 5000 })
        assertTrue("stopped part way: $gone", gone in 5000 until 10_000); val left = hands.binned(); assertTrue("what's left still knows its way home", left.isNotEmpty() && left.all { it.from.path.startsWith(home.path) })
        hands.putBack(left); assertTrue(hands.binned().isEmpty()); var told = 0L; val big = put("In/d.bin", 700_000); hands.copy(listOf(big), File(home, "Out").also { it.mkdirs() }, object : Hands.Watch { override fun moved(n: Long) { told += n } }); assertEquals("a copy counts once, written and read back", 700_000.0, told.toDouble(), 8.0)
    }
}
