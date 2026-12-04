package com.progeo.teltonika.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * A [RutosClient] over an OkHttp client (Android: bound to the router's network, its certificate
 * pinned with `PinningTrustManager`). The client's socket factory, TLS settings and timeouts
 * stay in effect; slow calls get longer timeouts.
 */
fun RutosClient(baseUrl: String, http: OkHttpClient, clock: (() -> Long)? = null): RutosClient {
    val ktor = HttpClient(OkHttp) { engine { preconfigured = http } }
    return if (clock == null) RutosClient(baseUrl, ktor) else RutosClient(baseUrl, ktor, clock)
}

/** [RouterApi.uploadFirmware] for a [File]. */
suspend fun RouterApi.uploadFirmware(image: File, onProgress: (Long, Long) -> Unit): UploadedFirmware =
    uploadFirmware(image.toOkioPath(), onProgress = onProgress)
