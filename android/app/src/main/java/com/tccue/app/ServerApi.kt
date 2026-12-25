package com.tccue.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal fun serverHttpClient() = HttpClient(OkHttp) {
    install(WebSockets)
    // Bemerkt eine tote Verbindung, wenn der Server nicht auf den Ping antwortet
    engine { config { pingInterval(10, TimeUnit.SECONDS) } }
}

/** Adresse des QLyst-Servers, wie sie der Nutzer eintippt: mit oder ohne http://, ws:// usw. */
internal class ServerAddress(input: String) {
    private val trimmed = input.trim().trimEnd('/')
    private val isSecure = trimmed.startsWith("https://") || trimmed.startsWith("wss://")
    private val host = trimmed.substringAfter("://").substringBefore("/").trim()

    val isValid = host.isNotEmpty() && host.none { it.isWhitespace() }
    val webSocket = "ws://$host/"
    fun http(path: String) = (if (isSecure) "https" else "http") + "://$host$path"
}

internal class HttpReply(val status: Int, val body: String) {
    val isOk get() = status in 200..299
}

/** `null`, wenn der Server nicht (rechtzeitig) antwortet. */
internal suspend fun HttpClient.call(
    url: String, method: HttpMethod = HttpMethod.Get, body: String? = null, timeoutMillis: Long = 8_000,
): HttpReply? = try {
    withTimeoutOrNull(timeoutMillis) {
        val response = request(url) {
            this.method = method
            header(HttpHeaders.CacheControl, "no-cache")
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        HttpReply(response.status.value, response.bodyAsText())
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

internal inline fun <reified T> HttpReply.decode(): T? =
    if (isOk) runCatching { json.decodeFromString<T>(body) }.getOrNull() else null
