package com.progeo.luaflasher.data

import com.progeo.luaflasher.core.SignatureException
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import okio.FileSystem
import okio.HashingSink
import okio.Path
import okio.blackholeSink
import okio.buffer
import okio.use

/** A failure of the connection itself (not an HTTP status): Ktor's and Okio's I/O errors. */
fun isNetworkError(e: Throwable): Boolean = e is kotlinx.io.IOException || e is okio.IOException

/**
 * [reference] relative to [base], as a browser resolves a link: absolute URLs stay, `/x` replaces
 * the path, `x` and `../x` go against the base's directory.
 */
fun resolveUrl(base: String, reference: String): String {
    if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(reference)) return reference
    val schemeEnd = base.indexOf("://").takeIf { it >= 0 }?.plus(3) ?: 0
    val pathStart = base.indexOf('/', schemeEnd).takeIf { it >= 0 } ?: base.length
    val origin = base.substring(0, pathStart)
    val basePath = base.substring(pathStart).substringBefore('?').substringBefore('#').ifEmpty { "/" }
    if (reference.startsWith("//")) return base.substring(0, schemeEnd - 2) + reference
    if (reference.startsWith("/")) return origin + reference
    val segments = basePath.substringBeforeLast('/').split('/').filter { it.isNotEmpty() }.toMutableList()
    val query = reference.indexOfAny(charArrayOf('?', '#')).takeIf { it >= 0 }
    val refPath = if (query != null) reference.substring(0, query) else reference
    val parts = refPath.split('/')
    parts.forEachIndexed { i, part ->
        when (part) {
            "." -> Unit
            ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
            else -> if (part.isNotEmpty() || i == parts.lastIndex) segments += part
        }
    }
    return origin + "/" + segments.joinToString("/") + (query?.let { reference.substring(it) } ?: "")
}

/** The release server (channel files, bundles, firmware): GETs and downloads with [NetworkException]s. */
class ReleaseHttp(private val http: HttpClient) {
    /** The body, or null on 404. */
    suspend fun get(baseUrl: String, path: String): ByteArray? = network("GET $path") {
        http.prepareGet(resolveUrl(baseUrl, path)) { header(HttpHeaders.CacheControl, "no-cache") }.execute { r ->
            when {
                r.status.value == 404 -> null
                !r.status.isSuccess() -> throw NetworkException("GET $path: HTTP ${r.status.value}")
                else -> r.readRawBytes()
            }
        }
    }

    /**
     * Downloads [url] into [target]. With [resume], a partial file is continued (`Range`) if the
     * server answers 206. More than [limit] bytes throw [SignatureException]; [onProgress] gets
     * the bytes in the file so far.
     */
    suspend fun download(
        url: String,
        fs: FileSystem,
        target: Path,
        limit: Long,
        resume: Boolean = false,
        onProgress: (Long) -> Unit = {},
    ) = network("download $url") {
        val have = if (resume) fs.metadataOrNull(target)?.size ?: 0L else 0L
        http.prepareGet(url) { if (have > 0) header(HttpHeaders.Range, "bytes=$have-") }.execute { r ->
            if (!r.status.isSuccess()) throw NetworkException("GET $url: HTTP ${r.status.value}")
            val append = have > 0 && r.status.value == 206
            val channel = r.bodyAsChannel()
            (if (append) fs.appendingSink(target) else fs.sink(target)).buffer().use { out ->
                var done = if (append) have else 0L
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = channel.readAvailable(buf, 0, buf.size)
                    if (n < 0) break
                    if (n == 0) continue
                    done += n
                    if (done > limit) throw SignatureException("$url: larger than announced")
                    out.write(buf, 0, n)
                    onProgress(done)
                }
            }
        }
    }

    private suspend fun <T> network(what: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (isNetworkError(e)) throw NetworkException("$what: ${e.message}", e) else throw e
    }
}

/** SHA-256 of a file as lower-case hex, read in chunks. */
fun FileSystem.sha256Hex(path: Path): String {
    val hashing = HashingSink.sha256(blackholeSink())
    source(path).buffer().use { it.readAll(hashing) }
    return hashing.hash.hex()
}
