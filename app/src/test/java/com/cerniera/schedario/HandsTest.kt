package com.cerniera.schedario

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HandsTest {
    private lateinit var root: File
    private lateinit var a: File
    private lateinit var b: File
    private lateinit var hands: Hands
    private var clock = 1_000L

    @Before fun set() {
        root = Files.createTempDirectory("schedario").toFile()
        a = File(root, "A").apply { mkdir() }; b = File(root, "B").apply { mkdir() }
        hands = Hands(File(root, ".bin")) { clock }
    }
    @After fun clear() { root.deleteRecursively() }

    private fun file(dir: File, name: String, words: String = name, at: Long = 1_600_000_000_000L) =
        File(dir, name).apply { parentFile!!.mkdirs(); writeText(words); setLastModified(at) }

    @Test fun moveCarriesTheFileAndItsDate() {
        val f = file(a, "one.txt")
        val d = hands.move(listOf(f), b)
        assertNull(d.problem); assertFalse(f.exists())
        assertEquals("one.txt", File(b, "one.txt").readText()); assertEquals(1_600_000_000_000L, File(b, "one.txt").lastModified())
    }

    @Test fun nothingIsEverWrittenOver() {
        file(b, "one.txt", "theirs"); val f = file(a, "one.txt", "mine")
        hands.move(listOf(f), b)
        assertEquals("theirs", File(b, "one.txt").readText()); assertEquals("mine", File(b, "one (2).txt").readText())
        hands.copy(listOf(File(b, "one.txt")), b)
        assertEquals("theirs", File(b, "one (3).txt").readText())
    }

    @Test fun copyKeepsTheOriginalAndLeavesNoHalves() {
        val f = file(a, "one.txt")
        assertNull(hands.copy(listOf(f), b).problem)
        assertTrue(f.exists()); assertArrayEquals(hands.print(f), hands.print(File(b, "one.txt")))
        assertEquals(f.lastModified(), File(b, "one.txt").lastModified())
        assertEquals(1, b.listFiles()!!.size)
    }

    @Test fun wholeFoldersCopyWithEverythingInside() {
        file(File(a, "in/deep"), "x.txt"); file(File(a, "in"), "y.txt")
        hands.copy(listOf(File(a, "in")), b)
        assertEquals("x.txt", File(b, "in/deep/x.txt").readText()); assertTrue(File(a, "in/deep/x.txt").exists())
    }

    @Test fun aFolderCannotGoInsideItself() {
        file(File(a, "in"), "x.txt"); val deep = File(a, "in/deep").apply { mkdir() }
        assertNotNull(hands.move(listOf(File(a, "in")), deep).problem); assertNotNull(hands.copy(listOf(a), a).problem)
        assertTrue(File(a, "in/x.txt").exists())
    }

    @Test fun movingToWhereItIsDoesNothing() {
        val f = file(a, "one.txt"); val d = hands.move(listOf(f), a)
        assertTrue(d.steps.isEmpty()); assertTrue(f.exists()); assertEquals(1, a.listFiles()!!.size)
    }

    @Test fun undoPutsAMoveBack() {
        val f = file(a, "one.txt"); val g = file(a, "two.txt")
        val d = hands.move(listOf(f, g), b)
        assertNull(hands.undo(d)); assertTrue(f.exists() && g.exists()); assertEquals(0, b.listFiles()!!.size)
    }

    @Test fun undoNeverOverwritesWhatCameSince() {
        val f = file(a, "one.txt", "old"); val d = hands.move(listOf(f), b)
        file(a, "one.txt", "new"); hands.undo(d)
        assertEquals("new", f.readText()); assertEquals("old", File(a, "one (2).txt").readText())
    }

    @Test fun undoingACopyBinsItRatherThanDeletingIt() {
        val f = file(a, "one.txt"); val d = hands.copy(listOf(f), b)
        assertNull(hands.undo(d)); assertFalse(File(b, "one.txt").exists()); assertEquals(1, hands.binned().size); assertTrue(f.exists())
    }

    @Test fun binAndBack() {
        val f = file(a, "one.txt"); val d = hands.bin(listOf(f))
        assertFalse(f.exists()); val it = hands.binned().single(); assertEquals(f, it.from); assertEquals("one.txt", it.file.readText())
        assertNull(hands.undo(d)); assertTrue(f.exists()); assertTrue(hands.binned().isEmpty())
    }

    @Test fun theSameNameTwiceInTheBinComesBackApart() {
        val f = file(a, "one.txt", "first"); hands.bin(listOf(f)); file(a, "one.txt", "second"); hands.bin(listOf(f))
        assertEquals(2, hands.binned().size); hands.binned().forEach { hands.restore(it) }
        assertEquals(setOf("first", "second"), a.listFiles()!!.map { it.readText() }.toSet())
    }

    @Test fun restoreMakesItsFolderAgain() {
        val f = file(File(a, "gone"), "é & ü.txt"); hands.bin(listOf(f)); File(a, "gone").delete()
        hands.restore(hands.binned().single()); assertTrue(f.exists())
    }

    @Test fun onlyForgetDeletes() {
        hands.bin(listOf(file(a, "one.txt"), file(a, "two.txt"))); hands.forget(hands.binned().take(1)); assertEquals(1, hands.binned().size)
    }

    @Test fun stoppingKeepsTheOriginalAndClearsTheHalf() {
        val f = file(a, "big.bin", "x".repeat(2_000_000)); var asked = 0
        val d = hands.copy(listOf(f), b, object : Hands.Watch { override val stop get() = ++asked > 3 })
        assertNotNull(d.problem); assertTrue(f.exists()); assertEquals(0, b.listFiles()!!.size)
    }

    @Test fun aFailureKeepsWhatWasDoneSoItCanBeUndone() {
        val f = file(a, "one.txt"); val d = hands.move(listOf(f, File(a, "missing.txt")), b)
        assertNotNull(d.problem); assertEquals(1, d.steps.size); hands.undo(d); assertTrue(f.exists())
    }

    @Test fun rename() {
        val f = file(a, "one.txt"); file(a, "two.txt")
        assertNotNull(hands.rename(f, "two.txt").problem); assertNotNull(hands.rename(f, "a/b").problem); assertNotNull(hands.rename(f, "  ").problem)
        val d = hands.rename(f, "One.txt"); assertNull(d.problem); assertTrue(File(a, "One.txt").exists())
        assertNull(hands.undo(d)); assertEquals(setOf("one.txt", "two.txt"), a.list()!!.toSet())
    }

    @Test fun newFolderAndUndo() {
        val d = hands.make(a, "New"); assertTrue(File(a, "New").isDirectory); assertNotNull(hands.make(a, "New").problem)
        file(File(a, "New"), "x.txt"); assertNotNull(hands.undo(d)); assertTrue(File(a, "New/x.txt").exists())
    }

    @Test fun tidyClearsHalvesOnly() {
        file(a, Hands.PART + "x.txt"); file(a, "x.txt"); hands.tidy(a); assertEquals(listOf("x.txt"), a.list()!!.toList())
    }
}
