package com.progeo.teltonika.tls

import io.ktor.client.engine.darwin.DarwinClientEngineConfig
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust
import platform.Security.SecCertificateCopyData
import platform.Security.SecTrustGetCertificateAtIndex
import platform.Security.SecTrustRef

/**
 * Makes the Darwin engine trust the router's certificate through [pin] instead of the system's
 * trust store (the router's certificate is self-signed and addressed by IP). A refused
 * certificate cancels the request; `RutosClient` (given the same [pin]) then throws
 * [CertificateChangedException].
 */
fun DarwinClientEngineConfig.pinTo(pin: CertificatePin) {
    handleChallenge { _, _, challenge, completionHandler ->
        val space = challenge.protectionSpace
        val trust = space.serverTrust
        if (space.authenticationMethod != NSURLAuthenticationMethodServerTrust || trust == null) {
            completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
        } else if (leafCertificate(trust)?.let(pin::accept) == true) {
            completionHandler(NSURLSessionAuthChallengeUseCredential, NSURLCredential.credentialForTrust(trust))
        } else {
            completionHandler(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
        }
    }
}

/** The DER bytes of the server's own certificate. */
private fun leafCertificate(trust: SecTrustRef): ByteArray? {
    @Suppress("DEPRECATION") // SecTrustCopyCertificateChain needs iOS 15; this one works everywhere.
    val certificate = SecTrustGetCertificateAtIndex(trust, 0) ?: return null
    val data = SecCertificateCopyData(certificate) ?: return null
    try {
        val length = CFDataGetLength(data).toInt()
        return CFDataGetBytePtr(data)?.reinterpret<ByteVar>()?.readBytes(length)
    } finally {
        CFRelease(data)
    }
}
