package com.nuvio.tv.core.network

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Answers 401 on the device when a request carries no API key. The service would refuse it anyway,
 * but only after learning which title was looked up.
 */
internal class MissingApiKeyInterceptor(private val queryParameter: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.queryParameter(queryParameter).isNullOrBlank()) return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("No API key in this build")
            .body("".toResponseBody(null))
            .build()
    }
}
