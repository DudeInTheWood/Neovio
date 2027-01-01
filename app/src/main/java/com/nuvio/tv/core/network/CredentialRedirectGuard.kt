package com.nuvio.tv.core.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Keeps one service's login from reaching another. A stream's headers can hold a token or cookie for the
 * service that issued the link, and OkHttp drops only Authorization when a redirect leaves that host.
 *
 * Add as a network interceptor. A cookie the jar holds for the new host is kept, because its value differs.
 */
object CredentialRedirectGuard : Interceptor {
    private val credentialHeaders = setOf(
        "authorization", "proxy-authorization", "cookie", "x-plex-token", "x-emby-token",
        "x-emby-authorization", "x-mediabrowser-token", "x-api-key", "api-key", "x-auth-token", "x-access-token"
    )

    fun isCredential(name: String): Boolean = name.lowercase() in credentialHeaders

    /** Same host, or two hosts of one registered domain, such as a service and its file server. */
    fun isSameService(first: HttpUrl, second: HttpUrl): Boolean {
        if (first.host == second.host) return true
        // Without the public suffix list, treat them as different and keep the login back.
        return runCatching {
            first.topPrivateDomain()?.let { it == second.topPrivateDomain() } ?: false
        }.getOrDefault(false)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val original = chain.call().request()
        if (isSameService(original.url, request.url)) return chain.proceed(request)
        val leaked = request.headers.names().filter { isCredential(it) && request.header(it) == original.header(it) }
        if (leaked.isEmpty()) return chain.proceed(request)
        return chain.proceed(request.newBuilder().apply { leaked.forEach { removeHeader(it) } }.build())
    }
}
