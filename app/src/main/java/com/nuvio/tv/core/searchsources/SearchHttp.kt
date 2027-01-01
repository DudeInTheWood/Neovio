package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.network.CredentialRedirectGuard
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** The source answered with an HTTP error. */
class SearchHttpException(val code: Int) : IOException("HTTP $code")

/** Links hold API keys, so these requests use a client of their own, without logging or a disk cache. */
@Singleton
class SearchHttp @Inject constructor() {
    class Answer(val code: Int, val location: String?, val body: ByteArray) {
        val text: String get() = body.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private val client = OkHttpClient.Builder()
        .addNetworkInterceptor(CredentialRedirectGuard)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val withoutRedirects = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    /** The body of a successful answer; throws [SearchHttpException] for any other. */
    suspend fun text(request: Request): String {
        val answer = send(request)
        if (answer.code !in 200..299) throw SearchHttpException(answer.code)
        return answer.text
    }

    suspend fun send(request: Request, followRedirects: Boolean = true): Answer =
        suspendCancellableCoroutine { continuation ->
            val call = (if (followRedirects) client else withoutRedirects)
                .newCall(request.newBuilder().header("User-Agent", USER_AGENT).build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val answer = runCatching {
                        response.use {
                            val source = it.body?.source()
                            if (source?.request(MAX_BYTES + 1) == true) throw IOException("Answer too large")
                            Answer(it.code, it.header("Location"), source?.readByteArray() ?: ByteArray(0))
                        }
                    }
                    if (!continuation.isActive) return
                    answer.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) })
                }
            })
        }

    private companion object {
        const val USER_AGENT = "Neovio/1.0"
        const val MAX_BYTES = 8L * 1024 * 1024
    }
}
