package com.progeo.luaflasher.core.bundle

import kotlin.concurrent.Volatile

/**
 * Ed25519 on iOS. Apple has it only in CryptoKit, which Kotlin cannot call (Swift only), so the app
 * installs a checker at start (`Curve25519.Signing.PublicKey(rawRepresentation:).isValidSignature`).
 * Without one every signature is refused: nothing unverified is ever installed.
 */
object Ed25519Ios {
    fun interface Checker {
        fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean
    }

    @Volatile
    var checker: Checker? = null
}

internal actual object Ed25519 {
    actual fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean =
        Ed25519Ios.checker?.verify(publicKey, signature, message) ?: false
}
