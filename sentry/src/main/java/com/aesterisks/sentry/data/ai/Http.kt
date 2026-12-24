package com.aesterisks.sentry.data.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** The HTTP part shared by all text requests. Cancelling the coroutine also stops the request. */
internal object Http {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            // Never from HTTPS to plain HTTP.
            .followSslRedirects(false)
            .build()
    }

    /** @throws IOException without a complete answer within [timeoutMs]. */
    suspend fun <T> send(request: Request, timeoutMs: Long, read: (Response) -> T): T =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            call.timeout().timeout(timeoutMs.coerceAtLeast(1), TimeUnit.MILLISECONDS)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(read) }
                    if (cont.isActive) result.fold({ cont.resume(it) }, { cont.resumeWith(Result.failure(it)) })
                }
            })
        }

    /** True when the connection failed before anything could reach the server. */
    fun neverSent(e: IOException): Boolean =
        e is UnknownHostException || e is ConnectException || e is NoRouteToHostException ||
            e.message?.startsWith("failed to connect", ignoreCase = true) == true
}
