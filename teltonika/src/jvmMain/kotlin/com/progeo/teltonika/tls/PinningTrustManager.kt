package com.progeo.teltonika.tls

import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * [CertificatePin] as a trust manager for OkHttp (Android). Without a pinned fingerprint, any
 * certificate is accepted and its fingerprint is kept in [seen]; otherwise only the certificate
 * with that SHA-256 fingerprint is accepted.
 *
 * The router is addressed by IP, so the host name check is replaced by the fingerprint check
 * ([applyTo] installs both).
 */
class PinningTrustManager(val pin: CertificatePin) : X509TrustManager {
    constructor(pinned: String?) : this(CertificatePin(pinned))

    val seen: String? get() = pin.seen

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("no certificate")
        if (!pin.accept(leaf.encoded)) throw CertificateException("certificate pin mismatch", pin.mismatch)
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String?) =
        throw CertificateException("client certificates are not used")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    /** Makes [builder] trust only this pin (or the first certificate seen). */
    fun applyTo(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@PinningTrustManager), SecureRandom()) }
        return builder
            .sslSocketFactory(context.socketFactory, this)
            .hostnameVerifier { _, _ -> true }
    }

    companion object {
        /** SHA-256 of the DER certificate as `AB:CD:…`. */
        fun fingerprint(cert: X509Certificate): String = CertificatePin.fingerprint(cert.encoded)
    }
}
