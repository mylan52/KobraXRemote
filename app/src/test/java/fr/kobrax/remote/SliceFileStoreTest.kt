package fr.kobrax.remote

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class SliceFileStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun serverAndPlateAreIsolated() {
        val a = SliceFileStore.file(folder.root, "http://192.0.2.1:8098", "0123456789abcdef", 2)
        val b = SliceFileStore.file(folder.root, "http://192.0.2.2:8098", "0123456789abcdef", 2)
        val c = SliceFileStore.file(folder.root, "http://192.0.2.1:8098", "0123456789abcdef", 3)
        assertNotEquals(a, b)
        assertNotEquals(a, c)
        assertEquals(folder.root, a.parentFile)
    }

    @Test fun invalidIdsAndPlateNumbersAreRejected() {
        assertThrows(IOException::class.java) {
            SliceFileStore.file(folder.root, "x", "../bad", 1)
        }
        assertThrows(IOException::class.java) {
            SliceFileStore.file(folder.root, "x", "0123456789abcdef", 0)
        }
    }

    @Test fun partialDownloadNeverOverwritesValidFile() {
        val destination = folder.newFile("valid.gcode").apply { writeText("valid") }
        assertThrows(IOException::class.java) {
            SliceFileStore.install(ByteArrayInputStream("bad".toByteArray()), destination, 5L)
        }
        assertEquals("valid", destination.readText())
        assertArrayEquals(arrayOf("valid.gcode"), folder.root.list())
    }

    @Test fun exactDownloadReplacesPreviousVersion() {
        val destination = folder.newFile("valid.gcode").apply { writeText("old") }
        SliceFileStore.install(ByteArrayInputStream("new content".toByteArray()), destination, 11L)
        assertTrue(SliceFileStore.valid(destination, 11L))
        assertEquals("new content", destination.readText())
        assertFalse(SliceFileStore.valid(destination, 3L))
    }

    @Test fun emptyOrOversizedTransferFails() {
        assertThrows(IOException::class.java) {
            SliceFileStore.copyBounded(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(), 3L)
        }
        assertThrows(IOException::class.java) {
            SliceFileStore.copyBounded(ByteArrayInputStream(byteArrayOf(1,2,3,4)), ByteArrayOutputStream(), 3L)
        }
    }
}
