package fr.minot.ai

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
