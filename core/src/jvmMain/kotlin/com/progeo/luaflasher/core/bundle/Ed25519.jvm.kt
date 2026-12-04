package com.progeo.luaflasher.core.bundle

import com.google.crypto.tink.subtle.Ed25519Verify
import java.security.GeneralSecurityException

internal actual object Ed25519 {
    actual fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean = try {
        Ed25519Verify(publicKey).verify(signature, message)
        true
    } catch (e: GeneralSecurityException) {
        false
    }
}
