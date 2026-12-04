package com.progeo.teltonika.tls

import com.progeo.lang.tr
import com.progeo.teltonika.api.RouterException
import okio.ByteString.Companion.toByteString
import kotlin.concurrent.Volatile

/**
 * The router's certificate is different from what we pinned: another device answers at that
 * address, or the router was reset (new certificate). Only a login with the factory password
 * from the device label may pin it again.
 */
class CertificateChangedException(val expected: String, val actual: String) : RouterException(
    tr(
        "The router's certificate changed. If it was reset to factory settings, scan its label and trust it again.",
        "Das Zertifikat des Routers hat sich geändert. Falls er auf Werkseinstellungen zurückgesetzt wurde, scann " +
            "sein Etikett und vertrau ihm erneut.",
    ),
    "pinned $expected, got $actual",
)

/**
 * Trust on first use for the router's self-signed certificate, on every platform. With [pinned]
 * == null, any certificate is accepted and its fingerprint is kept in [seen] (to be stored in the
 * router's record); otherwise only the certificate with that SHA-256 fingerprint is accepted.
 *
 * The platform's TLS hook hands the leaf certificate to [accept]: `PinningTrustManager` on
 * Android, the Darwin engine's challenge handler on iOS. The router is addressed by IP, so the
 * fingerprint check replaces the host name check.
 */
class CertificatePin(val pinned: String?) {
    @Volatile
    var seen: String? = null
        private set

    /** The refusal of the last certificate that did not match, for the client to throw. */
    @Volatile
    var mismatch: CertificateChangedException? = null
        private set

    /** Checks the DER-encoded leaf certificate [der]: true if it may be trusted. */
    fun accept(der: ByteArray): Boolean {
        val fingerprint = fingerprint(der)
        seen = fingerprint
        if (pinned != null && !pinned.equals(fingerprint, ignoreCase = true)) {
            mismatch = CertificateChangedException(pinned, fingerprint)
            return false
        }
        return true
    }

    companion object {
        /** SHA-256 of the DER certificate as `AB:CD:…`. */
        fun fingerprint(der: ByteArray): String = der.toByteString().sha256().hex().uppercase().chunked(2).joinToString(":")
    }
}
