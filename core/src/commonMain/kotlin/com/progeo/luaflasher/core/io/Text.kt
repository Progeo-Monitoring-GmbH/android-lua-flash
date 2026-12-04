package com.progeo.luaflasher.core.io

import kotlin.io.encoding.Base64

/** ISO-8859-1: one character per byte, as the serial consoles speak. */
fun ByteArray.latin1(): String = CharArray(size) { (this[it].toInt() and 0xFF).toChar() }.concatToString()

/** ISO-8859-1 bytes of this text; characters beyond U+00FF become '?', like Java's encoder. */
fun String.latin1Bytes(): ByteArray = ByteArray(length) { i -> this[i].code.let { if (it > 0xFF) '?'.code else it }.toByte() }

/** Upper-case hex of this value as an unsigned number, at least [digits] digits ("%0<digits>X"). */
fun Int.hexUpper(digits: Int): String = toUInt().toString(16).uppercase().padStart(digits, '0')

/** Upper-case hex of this value as an unsigned number, at least [digits] digits ("%0<digits>X"). */
fun Long.hexUpper(digits: Int): String = toULong().toString(16).uppercase().padStart(digits, '0')

/**
 * Base64 like java.util.Base64's basic decoder: padding may be left out. Encoding pads, as Java does.
 * Throws IllegalArgumentException on invalid input.
 */
val Base64Lenient: Base64 = Base64.Default.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

/** Appends the character [codePoint] (surrogate pair above U+FFFF), like Java's appendCodePoint. */
fun StringBuilder.appendCodePointOf(codePoint: Int): StringBuilder {
    require(codePoint in 0..0x10FFFF) { "not a code point: $codePoint" }
    if (codePoint < 0x10000) return append(codePoint.toChar())
    val v = codePoint - 0x10000
    return append((0xD800 + (v ushr 10)).toChar()).append((0xDC00 + (v and 0x3FF)).toChar())
}
