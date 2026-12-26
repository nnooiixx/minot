package fr.minot.audio

import java.io.File
import java.io.RandomAccessFile

object WavHeader {
    const val SIZE = 44
    const val SAMPLE_RATE = 16_000
    const val BYTES_PER_SECOND = 32_000

    fun write(file: File, dataSize: Long) {
        require(dataSize >= 0 && dataSize <= Int.MAX_VALUE - 36L)
        RandomAccessFile(file, "rw").use { output ->
            output.seek(0)
            output.writeBytes("RIFF")
            writeInt(output, (36 + dataSize).toInt())
            output.writeBytes("WAVE")
            output.writeBytes("fmt ")
            writeInt(output, 16)
            writeShort(output, 1)
            writeShort(output, 1)
            writeInt(output, SAMPLE_RATE)
            writeInt(output, BYTES_PER_SECOND)
            writeShort(output, 2)
            writeShort(output, 16)
            output.writeBytes("data")
            writeInt(output, dataSize.toInt())
        }
    }

    fun durationSeconds(file: File): Long =
        (file.length() - SIZE).coerceAtLeast(0L) / BYTES_PER_SECOND

    private fun writeInt(output: RandomAccessFile, value: Int) {
        output.writeInt(Integer.reverseBytes(value))
    }

    private fun writeShort(output: RandomAccessFile, value: Int) {
        output.writeByte(value and 0xFF)
        output.writeByte((value ushr 8) and 0xFF)
    }
}
