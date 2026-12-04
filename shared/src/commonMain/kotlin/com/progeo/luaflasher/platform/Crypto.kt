package com.progeo.luaflasher.platform

/** The authentication tag of AES-GCM data does not match: wrong key or changed data. */
class BadTagException : Exception("AES-GCM tag mismatch")

/** Password-based encryption for backups: the same results on Android (JCE) and iOS. */
expect object PlatformCrypto {
    /** PBKDF2-HMAC-SHA256 of the UTF-8 [password]: [bits] / 8 bytes. */
    fun pbkdf2Sha256(password: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray

    /** AES-GCM with a 128-bit tag: ciphertext followed by the tag. */
    fun aesGcmEncrypt(key: ByteArray, iv: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray

    /** Reverses [aesGcmEncrypt]; [BadTagException] if the tag does not match. */
    fun aesGcmDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray, aad: ByteArray): ByteArray

    /** Cryptographically secure random bytes. */
    fun randomBytes(count: Int): ByteArray
}
