package io.github.akrishna87.vaasi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.concurrent.thread

class LibraryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `a file being replaced is never seen half-written`() {
        val file = File(folder.root, "book.json")
        val texts = listOf("a".repeat(500_000), "b".repeat(400_000))
        writeAtomically(file, texts[0])
        val writers = texts.map { text -> thread { repeat(20) { writeAtomically(file, text) } } }
        while (writers.any { it.isAlive }) assertEquals(true, file.readText() in texts)
        writers.forEach { it.join() }
        assertArrayEquals(arrayOf("book.json"), folder.root.list())
    }
}
