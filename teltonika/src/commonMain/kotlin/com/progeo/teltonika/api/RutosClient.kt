package com.progeo.teltonika.api

import com.progeo.lang.tr
import com.progeo.teltonika.label.Credentials
import com.progeo.teltonika.tls.CertificatePin
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.PartData
import io.ktor.http.content.TextContent
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.io.RawSource
import kotlinx.io.buffered
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** A failure the user can act on: [userMessage] is shown as is, [message] carries the detail. */
open class RouterException(val userMessage: String, detail: String? = null, cause: Throwable? = null) :
    Exception(detail ?: userMessage, cause)

class RouterUnreachableException(detail: String?, cause: Throwable? = null) : RouterException(
    tr(
        "The router does not answer. Is the phone connected to its network?",
        "Der Router antwortet nicht. Ist das Handy mit seinem Netzwerk verbunden?",
    ),
    detail,
    cause,
)

/** User name or password were rejected. */
class RouterLoginException(detail: String?) : RouterException(
    tr("The router rejected the login.", "Der Router hat die Anmeldung abgelehnt."),
    detail,
)

/** Too many failed logins: RutOS blocks further attempts for a while. */
class RouterLockedOutException(detail: String?) : RouterException(
    tr(
        "The router blocks logins after too many failed attempts. Wait a few minutes and retry.",
        "Der Router sperrt Anmeldungen nach zu vielen Fehlversuchen. Warte ein paar Minuten und versuch es erneut.",
    ),
    detail,
)

/** The router answered with `success: false` or an HTTP error. [codes] are RutOS error codes. */
class RouterApiException(
    val httpCode: Int,
    val codes: List<Int>,
    val errors: List<String>,
    path: String,
) : RouterException(
    (errors.firstOrNull() ?: "HTTP $httpCode").let {
        tr("The router refused the request: $it", "Der Router hat die Anfrage abgelehnt: $it")
    },
    "$path: HTTP $httpCode, codes $codes, $errors",
) {
    /** The firmware does not offer this endpoint (RutOS error 122, or 404). */
    val notImplemented: Boolean get() = httpCode == 404 || ENDPOINT_NOT_IMPLEMENTED in codes

    companion object {
        const val ENDPOINT_NOT_IMPLEMENTED = 122
    }
}

/**
 * The RutOS web API (`/api/...`, RutOS 07.06 and later): `POST /api/login` gives a bearer token
 * that expires after about 5 minutes. The client keeps the credentials of the last successful
 * login and logs in again by itself: before a call when the token is about to expire, and once
 * after a 401. Responses are `{"success": true, "data": …}` or `{"success": false, "errors": […]}`;
 * the calls return `data`.
 *
 * [http] decides how the router is reached: the app binds it to the router's network and pins its
 * certificate (`PinningTrustManager` on Android, `pinTo` on iOS). Give the same [pin] here so a
 * refused certificate surfaces as [com.progeo.teltonika.tls.CertificateChangedException] on
 * every platform.
 */
class RutosClient(
    baseUrl: String,
    http: HttpClient,
    private val clock: () -> Long = ::nowMillis,
    private val pin: CertificatePin? = null,
) {
    val baseUrl: Url = Url(baseUrl)

    // The router's answers count as they are: no redirects, no exceptions for HTTP errors.
    private val http = http.config {
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout)
    }

    private class Session(val token: String, val expiresAt: Long)

    private val loginLock = Mutex()

    @Volatile
    private var credentials: Credentials? = null

    @Volatile
    private var session: Session? = null

    /** The user of the current session. */
    val username: String? get() = credentials?.username

    /** The password of the current session (the router asks for it when it is changed). */
    val password: String? get() = credentials?.password

    /** Logs in and keeps [credentials] for later re-logins. Throws [RouterLoginException] if rejected. */
    suspend fun login(credentials: Credentials) = loginLock.withLock {
        session = createSession(credentials)
        this.credentials = credentials
    }

    /** Replaces the remembered password (after it was changed on the router) without a new login. */
    fun rememberPassword(password: String) {
        credentials = credentials?.copy(password = password)
    }

    /** Ends the session on the router (best effort) and forgets the credentials. */
    suspend fun logout() {
        val current = session
        session = null
        credentials = null
        if (current != null) {
            try {
                http.request {
                    target(HttpMethod.Post, "/api/logout", current.token)
                    setBody(envelope(null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best effort: the session ends on the router by itself.
            }
        }
    }

    suspend fun get(path: String, query: Map<String, String> = emptyMap()): JsonElement =
        call(path) { target(HttpMethod.Get, path, it, query) }

    suspend fun post(path: String, data: JsonElement? = null): JsonElement = call(path) {
        target(HttpMethod.Post, path, it)
        setBody(envelope(data))
    }

    suspend fun put(path: String, data: JsonElement): JsonElement = call(path) {
        target(HttpMethod.Put, path, it)
        setBody(envelope(data))
    }

    suspend fun delete(path: String): JsonElement = call(path) { target(HttpMethod.Delete, path, it) }

    /**
     * Uploads [file] (read from [fileSystem]) as multipart field [field], reporting the file's
     * bytes sent through [onProgress].
     */
    suspend fun upload(
        path: String,
        file: Path,
        fileSystem: FileSystem,
        field: String = "file",
        contentType: ContentType = ContentType.Application.OctetStream,
        onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> },
    ): JsonElement {
        val size = fileSystem.metadata(file).size ?: throw RouterException(
            tr("The file cannot be read.", "Die Datei kann nicht gelesen werden."),
            "$file: no size",
        )
        val disposition = ContentDisposition("form-data").withParameter("name", field).withParameter("filename", file.name)
        val part = PartData.BinaryItem(
            provider = { ProgressSource(fileSystem.source(file), size, onProgress).buffered() },
            dispose = {},
            partHeaders = headersOf(
                HttpHeaders.ContentDisposition to listOf(disposition.toString()),
                HttpHeaders.ContentType to listOf(contentType.toString()),
                HttpHeaders.ContentLength to listOf(size.toString()),
            ),
        )
        return call(path, freshFor = UPLOAD_TOKEN_MARGIN_MS) { token ->
            target(HttpMethod.Post, path, token)
            slow()
            setBody(MultiPartFormDataContent(listOf(part)))
        }
    }

    /** A call that answers with a file (e.g. a config backup) instead of JSON. */
    suspend fun download(path: String, data: JsonElement? = null, post: Boolean = data != null): ByteArray {
        var retried = false
        while (true) {
            val token = token(DEFAULT_TOKEN_MARGIN_MS)
            val r = execute(path) {
                if (post) {
                    target(HttpMethod.Post, path, token)
                    setBody(envelope(data))
                } else {
                    target(HttpMethod.Get, path, token)
                }
                slow()
            }
            if (r.status.value == 401 && !retried) {
                retried = true
                session = null
                continue
            }
            if (r.status.isSuccess() && r.headers[HttpHeaders.ContentType]?.contains("json") != true) return r.readRawBytes()
            parse(r, path)
            throw RouterApiException(r.status.value, emptyList(), listOf(tr("no file in the answer", "keine Datei in der Antwort")), path)
        }
    }

    // --- internals ---

    private suspend fun call(
        path: String,
        freshFor: Long = DEFAULT_TOKEN_MARGIN_MS,
        build: HttpRequestBuilder.(token: String) -> Unit,
    ): JsonElement {
        var retried = false
        while (true) {
            val token = token(freshFor)
            val r = execute(path) { build(token) }
            if (r.status.value != 401 || retried) return parse(r, path)
            // The token expired early (reboot, session limit): log in again once.
            retried = true
            session = null
        }
    }

    private suspend fun token(freshFor: Long): String {
        session?.takeIf { it.expiresAt - clock() > freshFor }?.let { return it.token }
        return loginLock.withLock {
            session?.takeIf { it.expiresAt - clock() > freshFor }?.let { return@withLock it.token }
            val creds = credentials ?: throw RouterLoginException("not logged in")
            createSession(creds).also { session = it }.token
        }
    }

    private suspend fun createSession(credentials: Credentials): Session {
        val body = buildJsonObject {
            put("username", credentials.username)
            put("password", credentials.password)
        }
        val r = execute(LOGIN) {
            target(HttpMethod.Post, LOGIN, token = null)
            setBody(TextContent(body.toString(), ContentType.Application.Json))
        }
        val code = r.status.value
        val json = runCatching { Json.parseToJsonElement(r.bodyAsText()) }.getOrNull()
        val errors = errorTexts(json)
        when {
            code == 429 || errors.any { it.contains("block", true) || it.contains("too many", true) } ->
                throw RouterLockedOutException(errors.joinToString())
            code == 401 || code == 403 || (json as? JsonObject)?.get("success")?.let { (it as? JsonPrimitive)?.content } == "false" ->
                throw RouterLoginException("HTTP $code: ${errors.joinToString()}")
            !r.status.isSuccess() -> throw RouterApiException(code, errorCodes(json), errors, LOGIN)
        }
        val data = (json as? JsonObject)?.get("data") as? JsonObject
            ?: throw RouterApiException(code, emptyList(), listOf(tr("unexpected login answer", "unerwartete Antwort auf die Anmeldung")), LOGIN)
        val token = data.str("token") ?: throw RouterApiException(
            code,
            emptyList(),
            listOf(tr("no token in the login answer", "kein Token in der Antwort auf die Anmeldung")),
            LOGIN,
        )
        val expires = data.str("expires")?.toLongOrNull() ?: DEFAULT_SESSION_SECONDS
        return Session(token, clock() + expires * 1000)
    }

    private fun HttpRequestBuilder.target(method: HttpMethod, path: String, token: String?, query: Map<String, String> = emptyMap()) {
        this.method = method
        url {
            takeFrom(baseUrl)
            encodedPath = if (path.startsWith("/")) path else "/$path"
            query.forEach { (k, v) -> parameters.append(k, v) }
        }
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }

    /** Uploads and upgrades take longer than ordinary calls. */
    private fun HttpRequestBuilder.slow() = timeout {
        requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
        socketTimeoutMillis = SLOW_SOCKET_TIMEOUT_MS
    }

    private fun envelope(data: JsonElement?) = TextContent(
        if (data == null) EMPTY_JSON_TEXT else buildJsonObject { put("data", data) }.toString(),
        ContentType.Application.Json,
    )

    /** Sends the request; the answer's body is read completely. Connection problems become [RouterException]s. */
    private suspend fun execute(path: String, build: HttpRequestBuilder.() -> Unit): HttpResponse = try {
        http.request(build)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A refused certificate surfaces as a TLS error: it wraps the pinning failure on Android
        // (OkHttp keeps the failures of further addresses as suppressed exceptions), it is a
        // cancelled request on iOS (the pin keeps the reason).
        throw routerCause(e, depth = 0)
            ?: pin?.mismatch
            ?: if (e is IOException) RouterUnreachableException("$path: ${e.message}", e) else e
    }

    private fun routerCause(e: Throwable, depth: Int): RouterException? {
        if (e is RouterException) return e
        if (depth > MAX_CAUSE_DEPTH) return null
        return (listOfNotNull(e.cause) + e.suppressedExceptions).firstNotNullOfOrNull { routerCause(it, depth + 1) }
    }

    private suspend fun parse(r: HttpResponse, path: String): JsonElement {
        val code = r.status.value
        val json = runCatching { Json.parseToJsonElement(r.bodyAsText()) }.getOrNull()
        val ok = r.status.isSuccess() && (json as? JsonObject)?.get("success")?.let { (it as? JsonPrimitive)?.content } != "false"
        if (!ok) throw RouterApiException(code, errorCodes(json), errorTexts(json), path)
        if (json == null) throw RouterApiException(code, emptyList(), listOf(tr("answer is not JSON", "Antwort ist kein JSON")), path)
        return (json as? JsonObject)?.get("data") ?: JsonNull
    }

    private fun errorList(json: JsonElement?): List<JsonElement> = ((json as? JsonObject)?.get("errors") as? JsonArray).orEmpty()

    private fun errorCodes(json: JsonElement?) = errorList(json).mapNotNull { (it as? JsonObject)?.str("code")?.toIntOrNull() }

    private fun errorTexts(json: JsonElement?) = errorList(json).mapNotNull { e ->
        (e as? JsonObject)?.let { o -> listOfNotNull(o.str("error"), o.str("source")?.let { "($it)" }).joinToString(" ") }
            ?: (e as? JsonPrimitive)?.content
    }

    /** The file's content for the multipart body, counting what the engine has taken. */
    private class ProgressSource(
        private val source: okio.Source,
        private val total: Long,
        private val onProgress: (Long, Long) -> Unit,
    ) : RawSource {
        private val buffer = okio.Buffer()
        private var sent = 0L

        override fun readAtMostTo(sink: kotlinx.io.Buffer, byteCount: Long): Long {
            val n = source.read(buffer, minOf(byteCount, CHUNK))
            if (n <= 0L) return n
            sink.write(buffer.readByteArray())
            sent += n
            onProgress(sent, total)
            return n
        }

        override fun close() = source.close()
    }

    companion object {
        const val LOGIN = "/api/login"

        /** RutOS sessions last 5 minutes when the login answer does not say. */
        const val DEFAULT_SESSION_SECONDS = 299L
        private const val DEFAULT_TOKEN_MARGIN_MS = 20_000L

        /** An upload must not run into the token's end: start it with a fresh one. */
        private const val UPLOAD_TOKEN_MARGIN_MS = 240_000L
        private const val SLOW_SOCKET_TIMEOUT_MS = 10 * 60_000L
        private const val CHUNK = 64 * 1024L
        private const val MAX_CAUSE_DEPTH = 8
        private const val EMPTY_JSON_TEXT = "{}"
    }
}

@OptIn(ExperimentalTime::class)
private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
