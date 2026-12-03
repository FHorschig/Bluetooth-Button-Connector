package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.util.AppLogger
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Base64

data class TogglHttpRequest(
    val apiToken: String,
    val method: String,
    val path: String,
    val jsonBody: String? = null
)

/**
 * Injectable HTTP boundary for Toggl Track API v9 so API and sync tests run 100% offline.
 */
fun interface TogglHttpTransport {
    fun execute(request: TogglHttpRequest): TogglApiResult<String>
}

object UrlConnectionTogglTransport : TogglHttpTransport {
    private const val TAG = "TogglHttpTransport"
    private const val BASE_URL = "https://api.track.toggl.com/api/v9"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private val AUTH_ERROR_CODES = setOf(401, 403)

    override fun execute(request: TogglHttpRequest): TogglApiResult<String> {
        var connection: HttpURLConnection? = null
        return try {
            connection = openConnection(request)
            writeBodyIfPresent(connection, request.jsonBody)
            readResponse(connection)
        } catch (error: IOException) {
            AppLogger.w(TAG, "Toggl HTTP request failed (${request.method} ${request.path})", error)
            TogglApiResult.RetryableError(error.message ?: "Network unavailable")
        } catch (error: SecurityException) {
            AppLogger.w(TAG, "Network permission denied for Toggl request", error)
            TogglApiResult.RetryableError(error.message ?: "Network permission denied")
        } finally {
            connection?.disconnect()
        }
    }

    private fun openConnection(request: TogglHttpRequest): HttpURLConnection {
        val url = URL("$BASE_URL${request.path}")
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = request.method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            val creds = "${request.apiToken}:api_token".toByteArray(StandardCharsets.UTF_8)
            val encoded = Base64.getEncoder().encodeToString(creds)
            setRequestProperty("Authorization", "Basic $encoded")
            setRequestProperty("Accept", "application/json")
            if (request.jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
    }

    private fun writeBodyIfPresent(
        connection: HttpURLConnection,
        jsonBody: String?
    ) {
        if (jsonBody == null) return
        OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
            writer.write(jsonBody)
        }
    }

    private fun readResponse(connection: HttpURLConnection): TogglApiResult<String> {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body =
            stream?.use { input ->
                BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
        return mapHttpStatus(code, body)
    }

    internal fun mapHttpStatus(
        code: Int,
        body: String
    ): TogglApiResult<String> {
        if (code in 200..299) return TogglApiResult.Success(body)
        if (code in AUTH_ERROR_CODES) {
            return TogglApiResult.PermanentError("Invalid Toggl API token (HTTP $code).", code)
        }
        if (code == 429 || code >= 500) {
            return TogglApiResult.RetryableError("Toggl server busy (HTTP $code).", code)
        }
        val snippet = body.take(140).ifBlank { "HTTP $code" }
        return TogglApiResult.PermanentError("Toggl API error ($code): $snippet", code)
    }
}
