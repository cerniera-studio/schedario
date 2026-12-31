package com.cerniera.schedario

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NamesTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun f(name: String, dir: Boolean = false, date: Long = 1_766_000_000_000) = Item("/s/$name", name, dir, 1, date)
    private val three = listOf(f("IMG_1.jpg"), f("IMG_2.JPG"), f("notes"))

    @Test fun aNewNameIsNumberedAndKeepsWhatKindOfFileItIs() {
        assertEquals(listOf("Holiday 01.jpg", "Holiday 02.JPG", "Holiday 03"), Names.all(Names.Recipe(name = " Holiday ", digits = 2), three))
        assertEquals("Holiday IMG_1 007.jpg", Names.made(Names.Recipe(name = "Holiday", keep = true, digits = 3, from = 7), 0, three[0]))
        assertTrue(Names.made(Names.Recipe(name = "Holiday", date = true), 0, three[0]).matches(Regex("Holiday \\d{4}-\\d\\d-\\d\\d\\.jpg")))
        assertEquals("asked for nothing, it keeps its own", "IMG_1.jpg", Names.made(Names.Recipe(digits = 2), 0, three[0])); assertEquals("a folder has no ending", "v2.old", Names.split("v2.old", true).first)
    }
    @Test fun wordsAreSwappedAddedAndSetInCapitals() {
        assertEquals("Trip_1.jpg", Names.made(Names.Recipe(Names.How.SWAP, find = "img", to = "Trip"), 0, three[0])); assertEquals("a-IMG_1-b.jpg", Names.made(Names.Recipe(Names.How.ADD, before = "a-", after = "-b"), 0, three[0]))
        fun caps(c: Names.Caps) = Names.made(Names.Recipe(Names.How.CAPS, caps = c), 0, f("my SUMMER_trip.PDF"))
        assertEquals("My Summer_Trip.PDF", caps(Names.Caps.EACH)); assertEquals("My summer_trip.PDF", caps(Names.Caps.FIRST)); assertEquals("MY SUMMER_TRIP.PDF", caps(Names.Caps.UP))
    }
    @Test fun clashesAreSeenBeforeAnythingIsDone() {
        val ok = { _: String -> null as String? }
        assertEquals(setOf(0, 1), Names.clashes(three.take(2), listOf("x.jpg", "X.JPG"), ok) { emptySet() }); assertEquals(setOf(1), Names.clashes(three.take(2), listOf("a.jpg", "b.jpg"), ok) { setOf("b.jpg") }); assertEquals(setOf(0), Names.clashes(three.take(1), listOf("a/b.jpg"), { if ('/' in it) "no" else null }) { emptySet() })
    }

    private fun words(d: File) = d.listFiles()!!.sortedBy { it.name }.map { "${it.name}=${it.readText()}" }
    @Test fun allAreRenamedTogetherEvenWhenTheySwap() {
        val d = tmp.newFolder(); for (n in listOf("1", "2", "3")) File(d, n).writeText(n); val h = Hands(File(tmp.root, "bin"))
        val r = h.renameAll(listOf(File(d, "1") to "2", File(d, "2") to "3", File(d, "3") to "4")); assertNull(r.problem); assertEquals(listOf("2=1", "3=2", "4=3"), words(d)); assertNull(h.undo(r)); assertEquals(listOf("1=1", "2=2", "3=3"), words(d))
        val s = h.renameAll(listOf(File(d, "1") to "2", File(d, "2") to "1")); assertEquals(listOf("1=2", "2=1", "3=3"), words(d)); assertNull(h.undo(s)); assertEquals(listOf("1=1", "2=2", "3=3"), words(d))
    }
    @Test fun ifOneCantThenNoneAre() {
        val d = tmp.newFolder(); for (n in listOf("1", "2", "3")) File(d, n).writeText(n); val h = Hands(File(tmp.root, "bin"))
        assertNotNull(h.renameAll(listOf(File(d, "1") to "a", File(d, "2") to "3")).problem); assertNotNull(h.renameAll(listOf(File(d, "1") to "a", File(d, "2") to "a")).problem); assertNotNull(h.renameAll(listOf(File(d, "1") to "a", File(d, "9") to "b")).problem); assertEquals(listOf("1=1", "2=2", "3=3"), words(d))
    }
    @Test fun oneZipHoldsThemAllAndTouchesNone() {
        val d = tmp.newFolder(); File(d, "in").mkdir(); File(d, "in/a.txt").writeText("a"); File(d, "b.txt").writeText("b"); File(d, "All.zip").writeText("another"); val h = Hands(File(tmp.root, "bin")); val r = h.zip(listOf(File(d, "in"), File(d, "b.txt")), "All"); assertNull(r.problem); assertEquals("never written over", "All (2).zip", r.steps[0].second.name); assertEquals("another", File(d, "All.zip").readText())
        java.util.zip.ZipFile(r.steps[0].second).use { z -> assertEquals(setOf("in/", "in/a.txt", "b.txt"), z.entries().toList().map { it.name }.toSet()); assertEquals("a", z.getInputStream(z.getEntry("in/a.txt")).reader().readText()) }; assertTrue(File(d, "in/a.txt").exists()); assertNull(h.undo(r)); assertFalse(r.steps[0].second.exists())
        assertNotNull(h.zip(listOf(File(d, "b.txt")), "Cut", object : Hands.Watch { override val stop get() = true }).problem); assertEquals(3, d.list()!!.size)
    }
    @Test fun aRenameCutShortLosesNothing() { val d = tmp.newFolder(); File(d, Hands.ASIDE + "4-Letter.txt").writeText("words"); Hands(File(tmp.root, "bin")).tidy(d); assertEquals(listOf("Letter.txt=words"), words(d)) }
    @Test fun aFolderIsMadeOfWhatItMostlyHolds() { val s = Snap("/s", listOf("/s/T/a.jpg", "/s/T/b.jpg", "/s/T/U/c.pdf", "/s/T/U/d.xyz").map { Leaf(it, 1, 1, false, false) }); assertEquals(Kind.IMAGE, s.mostly["/s/T"]); assertEquals(Kind.PDF, s.mostly["/s/T/U"]) }
}
