package com.progeo.luaflasher.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCKeyDerivationPBKDF
import platform.CoreCrypto.kCCPBKDF2
import platform.CoreCrypto.kCCPRFHmacAlgSHA256
import platform.CoreCrypto.kCCSuccess
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.posix.memcpy
import kotlin.concurrent.Volatile

/**
 * AES-GCM on iOS: CommonCrypto has no public GCM, CryptoKit is Swift only. The iOS app installs
 * an implementation with CryptoKit's `AES.GCM` at start ([IosCrypto.aesGcm]).
 */
interface AesGcm {
    /** Ciphertext followed by the 16-byte tag. */
    fun seal(key: NSData, iv: NSData, plain: NSData, aad: NSData): NSData

    /** The plain text, or null if the tag does not match. */
    fun open(key: NSData, iv: NSData, data: NSData, aad: NSData): NSData?
}

object IosCrypto {
    @Volatile
    var aesGcm: AesGcm? = null
}

actual object PlatformCrypto {
    actual fun pbkdf2Sha256(password: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray {
        val text = password.concatToString()
        val pass = text.encodeToByteArray()
        val out = ByteArray(bits / 8)
        try {
            val status = salt.usePinned { s ->
                    out.usePinned { o ->
                        CCKeyDerivationPBKDF(
                            kCCPBKDF2,
                            text,
                            pass.size.toULong(),
                            if (salt.isEmpty()) null else s.addressOf(0).reinterpret(),
                            salt.size.toULong(),
                            kCCPRFHmacAlgSHA256,
                            iterations.toUInt(),
                            o.addressOf(0).reinterpret(),
                            out.size.toULong(),
                        )
                    }
                }
            check(status == kCCSuccess) { "PBKDF2 failed: $status" }
            return out
        } finally {
            pass.fill(0)
        }
    }

    actual fun aesGcmEncrypt(key: ByteArray, iv: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray =
        gcm().seal(key.toNSData(), iv.toNSData(), plain.toNSData(), aad.toNSData()).toByteArray()

    actual fun aesGcmDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray, aad: ByteArray): ByteArray =
        gcm().open(key.toNSData(), iv.toNSData(), data.toNSData(), aad.toNSData())?.toByteArray() ?: throw BadTagException()

    actual fun randomBytes(count: Int): ByteArray {
        val bytes = ByteArray(count)
        if (count == 0) return bytes
        val status = bytes.usePinned { SecRandomCopyBytes(kSecRandomDefault, count.toULong(), it.addressOf(0)) }
        check(status == errSecSuccess) { "SecRandomCopyBytes failed: $status" }
        return bytes
    }

    private fun gcm() = IosCrypto.aesGcm ?: error("AES-GCM is not installed (IosCrypto.aesGcm, set by the iOS app)")
}

internal fun ByteArray.toNSData(): NSData = memScoped {
    NSData.create(bytes = allocArrayOf(this@toNSData), length = this@toNSData.size.toULong())
}

internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
