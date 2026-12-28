package io.github.mirageyep.personalagent.data.llm

import android.util.Log
import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import okhttp3.Interceptor

/** Timeouts (PLAN §4.6). The idle (socket) timeout for streams comes from the provider options. */
object LlmTimeouts {
    const val CONNECT_MS = 15_000L
    const val SHORT_REQUEST_MS = 30_000L

    /** A local server may have to load the model first. */
    const val EMBEDDING_MS = 60_000L
}

/**
 * Builds the shared Ktor client (OkHttp engine). Debug builds log one redacted line per call
 * (method, URL without query, status, duration); headers and bodies are never logged.
 */
object HttpClientFactory {
    fun create(debugLogging: Boolean): HttpClient = create(
        OkHttp.create {
            config {
                retryOnConnectionFailure(false)
                followRedirects(true)
            }
            if (debugLogging) addInterceptor(loggingInterceptor())
        }
    )

    fun create(engine: HttpClientEngine): HttpClient = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) { connectTimeoutMillis = LlmTimeouts.CONNECT_MS }
    }

    private fun loggingInterceptor() = Interceptor { chain ->
        val request = chain.request()
        val started = System.nanoTime()
        val url = Redactor.redact(request.url.newBuilder().query(null).build().toString())
        try {
            val response = chain.proceed(request)
            Log.d(
                TAG,
                "${request.method} $url -> ${response.code} (${(System.nanoTime() - started) / 1_000_000} ms to headers)"
            )
            response
        } catch (e: java.io.IOException) {
            Log.d(TAG, "${request.method} $url failed: ${e.javaClass.simpleName}")
            throw e
        }
    }

    private const val TAG = "CupcakeHttp"
}
