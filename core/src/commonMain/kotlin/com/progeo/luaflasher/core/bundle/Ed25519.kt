package com.progeo.luaflasher.core.bundle

/**
 * Ed25519 signature check (RFC 8032) with a vetted library: Tink on the JVM (Android), CryptoKit on
 * iOS (Swift only, so the iOS app hands it in at start: see iosMain).
 */
internal expect object Ed25519 {
    /** True if [signature] (64 bytes) over [message] is valid for [publicKey] (32 raw bytes). */
    fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean
}
