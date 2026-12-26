package fr.minot.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

class WavHeaderTest {
    @Test
    fun writesCanonicalPcmHeader() {
        val directory = Files.createTempDirectory("minot-wav").toFile()
        val file = File(directory, "note.wav")
        file.writeBytes(ByteArray(WavHeader.SIZE + 32_000))

        WavHeader.write(file, 32_000)

        val bytes = file.readBytes()
        assertEquals("RIFF", String(bytes.copyOfRange(0, 4)))
        assertEquals("WAVE", String(bytes.copyOfRange(8, 12)))
        assertEquals("fmt ", String(bytes.copyOfRange(12, 16)))
        assertEquals("data", String(bytes.copyOfRange(36, 40)))
        assertEquals(32_036, littleEndianInt(bytes, 4))
        assertEquals(16_000, littleEndianInt(bytes, 24))
        assertEquals(32_000, littleEndianInt(bytes, 28))
        assertEquals(32_000, littleEndianInt(bytes, 40))
        assertArrayEquals(byteArrayOf(1, 0), bytes.copyOfRange(20, 22))
        assertEquals(1L, WavHeader.durationSeconds(file))
        directory.deleteRecursively()
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
}
