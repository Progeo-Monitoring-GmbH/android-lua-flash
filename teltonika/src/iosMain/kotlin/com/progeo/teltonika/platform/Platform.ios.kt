package com.progeo.teltonika.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import okio.FileSystem
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import kotlin.random.Random

internal actual val systemFileSystem: FileSystem get() = FileSystem.SYSTEM

internal actual fun secureRandom(): Random = SecRandom

/** The system's CSPRNG (SecRandomCopyBytes). */
private object SecRandom : Random() {
    override fun nextBits(bitCount: Int): Int {
        val bytes = ByteArray(4)
        bytes.usePinned { pinned ->
            check(SecRandomCopyBytes(kSecRandomDefault, bytes.size.toULong(), pinned.addressOf(0)) == errSecSuccess) {
                "SecRandomCopyBytes failed"
            }
        }
        val value = bytes.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
        return if (bitCount == 0) 0 else value ushr (32 - bitCount)
    }
}
