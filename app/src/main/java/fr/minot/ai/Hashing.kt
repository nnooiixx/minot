package fr.minot.ai

import java.io.File
import java.security.MessageDigest

internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val result = CharArray(size * 2)
    for (index in indices) {
        val value = this[index].toInt() and 0xff
        result[index * 2] = digits[value ushr 4]
        result[index * 2 + 1] = digits[value and 0x0f]
    }
    return String(result)
}

internal fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1_024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > 0) digest.update(buffer, 0, count)
        }
    }
    return digest.digest().toHex()
}
