package com.nuvio.tv.core.network

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class MissingApiKeyInterceptorTest {
    private val sent = mutableListOf<String>()
    private val client = OkHttpClient.Builder()
        .addInterceptor(MissingApiKeyInterceptor("api_key"))
        .addInterceptor(Interceptor { chain ->
            sent += chain.request().url.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("{}".toResponseBody(null)).build()
        })
        .build()

    private fun code(url: String) = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    @Test
    fun `a lookup without a key never leaves the device`() {
        assertEquals(401, code("https://api.themoviedb.org/3/find/tt0898266?api_key=&external_source=imdb_id"))
        assertEquals(401, code("https://api.themoviedb.org/3/find/tt0898266"))
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `a lookup with a key goes through`() {
        assertEquals(200, code("https://api.themoviedb.org/3/find/tt0898266?api_key=abc"))
        assertEquals(1, sent.size)
    }
}
