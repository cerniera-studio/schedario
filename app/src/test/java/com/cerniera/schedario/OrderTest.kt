package com.cerniera.schedario

import org.junit.Assert.*
import org.junit.Test

class OrderTest {
    private fun f(name: String, size: Long = 1, date: Long = 1, dir: Boolean = false, taken: Long = 0, count: Int = 0) = Item("/s/$name", name, dir, size, date, taken, count)
    private fun names(l: List<Item>) = l.map { it.name }

    @Test fun numbersReadAsNumbers() {
        val l = Order.sort(listOf(f("Clip 10.mp4"), f("clip 2.mp4"), f("Clip 1.mp4")), Look(By.NAME, true))
        assertEquals(listOf("Clip 1.mp4", "clip 2.mp4", "Clip 10.mp4"), names(l))
    }

    /** What he asked for first: swiping follows the folder's own order, whichever it is. */
    @Test fun theViewerFollowsTheFolder() {
        val all = listOf(f("b.jpg", 30, 100), f("a.jpg", 10, 300), f("c.jpg", 20, 200), f("notes.pdf", 99, 400), f("In", dir = true, date = 500))
        for (by in By.entries) for (up in listOf(true, false)) {
            val shown = Order.sort(all, Look(by, up)); val swiped = Order.played(shown)
            assertEquals("$by $up", shown.filter { it.name.endsWith("jpg") }, swiped)
        }
        assertEquals(listOf("a.jpg", "c.jpg", "b.jpg"), names(Order.played(Order.sort(all, Look(By.DATE)))))
        assertEquals(listOf("b.jpg", "c.jpg", "a.jpg"), names(Order.played(Order.sort(all, Look(By.SIZE)))))
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), names(Order.played(Order.sort(all, Look(By.NAME, true)))))
    }

    @Test fun foldersStayFirstAndTiesNeverShuffle() {
        val l = listOf(f("z"), f("B", dir = true), f("a"), f("A", dir = true))
        assertEquals(listOf("A", "B", "a", "z"), names(Order.sort(l, Look(By.DATE))))
        assertEquals(names(Order.sort(l, Look(By.DATE))), names(Order.sort(l.shuffled(), Look(By.DATE))))
    }

    @Test fun takenFallsBackToChanged() {
        val l = Order.sort(listOf(f("a.jpg", date = 10, taken = 900), f("b.jpg", date = 500), f("c.jpg", date = 20, taken = 100)), Look(By.TAKEN))
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), names(l))
    }

    @Test fun eachPanelAndFolderKeepsItsOwnLook() {
        val m = mutableMapOf<String, String>(); val k = Looks("/s") { m[it] }
        assertNull(k.of(0, "/s/Pictures"))
        m[Looks.key(0, "/s/Pictures")] = Look(By.SIZE, true).save(false); m[Looks.key(1, "/s/Pictures")] = Look(By.DATE, false, 4).save(false)
        assertEquals(Look(By.SIZE, true), k.of(0, "/s/Pictures")); assertEquals(Look(By.DATE, false, 4), k.of(1, "/s/Pictures")); assertNull(k.of(0, "/s/Pictures/Trip"))
        m[Looks.key(0, "/s/Pictures")] = Look(By.NAME, true, 5).save(true)
        assertEquals(5, k.of(0, "/s/Pictures/Trip/Day 1")!!.cols); assertNull(k.of(1, "/s/Pictures/Trip"))
        m[Looks.key(0, "/s")] = Look(By.TYPE, true, 2).save(true); assertEquals(Look(By.TYPE, true, 0), k.of(0, "/s/Documents"))
    }

    /** What he set in build 14 still stands, in both panels, until he changes it in one. */
    @Test fun oldLooksAreStillRead() {
        val m = mutableMapOf("/s/Pictures" to "NAME,up,LIST,1,here", "/s/Trips" to "SIZE,down,GRID,2,deep"); val k = Looks("/s") { m[it] }
        assertEquals(Look(By.NAME, true, 1), k.of(0, "/s/Pictures")); assertEquals(Look(By.NAME, true, 1), k.of(1, "/s/Pictures")); assertEquals(Look(By.SIZE, false, 0), k.of(1, "/s/Trips/One"))
        m[Looks.key(1, "/s/Pictures")] = Look(By.DATE).save(false); assertEquals(By.DATE, k.of(1, "/s/Pictures")!!.by); assertEquals(By.NAME, k.of(0, "/s/Pictures")!!.by)
        assertNull(Look.read("rubbish")); assertNull(Look.read("NAME,up,x,here"))
    }

    @Test fun columns() {
        assertEquals(3, Look.cols(Look(), listOf(f("a.jpg"), f("b.mp4"), f("c.txt")))); assertEquals(1, Look.cols(Look(), listOf(f("a.pdf"), f("b.jpg")))); assertEquals(6, Look.cols(Look(cols = 6), listOf(f("a.pdf"))))
    }

    @Test fun foldersGoByWhatTheyWeighAndWhenAnythingInThemChanged() {
        val l = listOf(Item("/s/A", "A", true, 50, 900, newest = 10), Item("/s/B", "B", true, 500, 5, newest = 700), Item("/s/C", "C", true, 5, 1, newest = 300))
        assertEquals(listOf("B", "A", "C"), names(Order.sort(l, Look(By.SIZE)))); assertEquals(listOf("B", "C", "A"), names(Order.sort(l, Look(By.DATE))))
    }

    @Test fun glide() {
        val g = Glide(100f, 400f, 2000f)
        assertEquals(100f, g.at(0f), 0.01f); assertEquals(400f, g.at(1f), 0.5f); assertTrue(g.done(0.6f))
        val start = (g.at(0.001f) - g.at(0f)) / 0.001f; assertEquals(2000f, start, 60f)
        assertTrue(Glide.onward(40f, 400f, 500f, 360f)); assertFalse(Glide.onward(300f, 400f, -500f, 360f)); assertTrue(Glide.onward(140f, 400f, 0f, 360f)); assertFalse(Glide.onward(120f, 400f, 0f, 360f)); assertTrue(Glide.onward(280f, 400f, 0f, 360f, true)); assertFalse(Glide.onward(260f, 400f, 0f, 360f, true))
        assertTrue(Glide.give(100f, 400f) in 1f..60f)
    }

    @Test fun endings() { assertEquals("", Kind.ending(".hidden")); assertEquals("gz", Kind.ending("a.tar.GZ")); assertEquals(Kind.OTHER, Kind.of("notes")) }

    // ---- Headings -----------------------------------------------------------------------------------------------

    private val today = java.time.LocalDate.of(2026, 12, 28); private fun on(m: Int, d: Int, y: Int = 2026) = java.time.LocalDate.of(y, m, d).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun heads(l: List<Item>, k: Look) = Guide.of(l, k, today)!!.map { g -> g.name to g.items.map { it.name } }

    @Test fun headingsFollowTheOrderAndComeOnce() {
        // Solid Explorer's own fault, from his screenshot: folders listed first, so "Nov 2026" was said twice
        val l = listOf(Item("/s/D", "Deserto", true, 0, on(11, 3), newest = on(11, 3)), f("s1.png", date = on(9, 5)), f("s2.png", date = on(9, 6)), f("x.jpg", date = on(11, 20)))
        assertEquals(listOf("Nov 2026" to listOf("Deserto", "x.jpg"), "Sept 2026".take(3) to listOf("s2.png", "s1.png")), heads(l, Look(By.DATE)).map { (n, v) -> (if (n.startsWith("Sep")) "Sep" else n) to v })
        val r = listOf(f("a.txt", date = on(12, 28)), f("b.txt", date = on(12, 27)), f("c.txt", date = on(12, 23)), f("d.txt", date = on(12, 21)), f("e.txt", date = on(1, 2, 2025)))
        assertEquals(listOf("Today", "Yesterday", "This week", "Dec 2026", "Jan 2025"), heads(r, Look(By.DATE)).map { it.first }); assertEquals("Jan 2025", heads(r, Look(By.DATE, true))[0].first)
        assertEquals(listOf("0 to 9" to listOf("2 b.txt", "10 a.txt"), "A" to listOf("a.txt", "Alp.txt"), "É" to listOf("élan.txt")), heads(listOf(f("Alp.txt"), f("10 a.txt"), f("élan.txt"), f("a.txt"), f("2 b.txt")), Look(By.NAME, true)))
        assertEquals(listOf("Over 1 GB", "10 to 100 MB", "Under 1 MB"), heads(listOf(f("a", size = 2_000_000_000), f("b", size = 10_000_000), f("c", size = 99), f("d", size = 99_999_999)), Look(By.SIZE)).map { it.first })
        assertNull("one heading says nothing", Guide.of(listOf(f("a.txt"), f("a2.txt")), Look(By.NAME, true), today)); assertNull(Guide.of(r, Look(By.DATE, group = false), today))
        // What's swiped through is what's on the page
        val g = Guide.of(l, Look(By.DATE), today)!!.flatMap { it.items }; assertEquals(l.toSet(), g.toSet()); assertEquals(l.size, g.size)
    }

    @Test fun smallGroupsShareALineSoNoneLeavesAHole() {
        fun g(n: Int) = Guide.Group("g", List(n) { f("$it") })
        val l = Guide.lines(9, listOf(g(1), g(1), g(1), g(4), g(2)), 3, true)
        assertEquals(listOf(true, false, true, false, false, true, false), l.map { it.heads }); assertEquals(3, l[0].slots.size); assertEquals(listOf(0, 1, 2), l[1].slots.map { it.item }); assertEquals(listOf(3, 4, 5), l[3].slots.map { it.item }); assertEquals(listOf(6), l[4].slots.map { it.item })
        assertEquals("every file once, in order", (0..8).toList(), l.filter { !it.heads }.flatMap { q -> q.slots.map { it.item } }); assertEquals("headings fill the line", 3, l[0].slots.sumOf { it.wide })
        assertEquals("in a list each stands alone", 2 + 2, Guide.lines(2, listOf(g(1), g(1)), 1, false).size); assertEquals(listOf(2, 2), Guide.lines(3, listOf(g(1), g(1), g(1)), 5, true, 2)[0].slots.map { it.wide }.take(2).map { minOf(it, 2) }); assertEquals(3, Guide.lines(7, null, 3, true).size)
    }

    @Test fun whetherHeadingsAreWantedIsKept() { for (d in listOf(true, false)) for (g in listOf(true, false)) { val k = Look(By.SIZE, true, 3, g); assertEquals(k to d, Look.read(k.save(d))) }; assertEquals("as build 22 kept it", Look(By.NAME, true, 2) to true, Look.read("NAME,up,2,deep")); assertEquals(By.SIZE, Look.first("/s", "/s").by); assertEquals(By.DATE, Look.first("/s/A", "/s").by) }
}
