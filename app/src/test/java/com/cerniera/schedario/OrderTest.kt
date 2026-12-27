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

    @Test fun eachFolderKeepsItsOwnLook() {
        val m = mutableMapOf<String, String>(); val k = Looks { m[it] }
        assertNull(k.of("/s/Pictures"))
        m["/s/Pictures"] = Look(By.NAME, true, Show.GRID).save(false)
        assertEquals(By.NAME, k.of("/s/Pictures")!!.by); assertNull(k.of("/s/Pictures/Trip")); assertNull(k.of("/s/Documents"))
        m["/s/Pictures"] = Look(By.SIZE).save(true)
        assertEquals(By.SIZE, k.of("/s/Pictures/Trip/Day 1")!!.by)
        m[Looks.EVERY] = Look(By.TYPE).save(false); assertEquals(By.TYPE, k.of("/s/Documents")!!.by); assertEquals(By.SIZE, k.of("/s/Pictures")!!.by)
    }

    @Test fun guesses() {
        assertEquals(Show.GRID, Look.guess(listOf(f("a.jpg"), f("b.mp4"), f("c.txt"))).show)
        assertEquals(Show.LIST, Look.guess(listOf(f("a.pdf"), f("b.jpg"))).show)
        assertEquals(Show.GRID, Look.guess(listOf(f("In", dir = true))).show)
    }

    @Test fun glide() {
        val g = Glide(100f, 400f, 2000f)
        assertEquals(100f, g.at(0f), 0.01f); assertEquals(400f, g.at(1f), 0.5f); assertTrue(g.done(0.6f))
        val start = (g.at(0.001f) - g.at(0f)) / 0.001f; assertEquals(2000f, start, 60f)
        assertTrue(Glide.onward(40f, 400f, 500f, 360f)); assertFalse(Glide.onward(300f, 400f, -500f, 360f)); assertTrue(Glide.onward(210f, 400f, 0f, 360f)); assertFalse(Glide.onward(190f, 400f, 0f, 360f))
        assertTrue(Glide.give(100f, 400f) in 1f..60f)
    }

    @Test fun endings() { assertEquals("", Kind.ending(".hidden")); assertEquals("gz", Kind.ending("a.tar.GZ")); assertEquals(Kind.OTHER, Kind.of("notes")) }
}
