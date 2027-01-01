package com.nuvio.tv.core.network

import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.Response

private fun isCatalogPath(path: String): Boolean =
    "/catalog/" in path && path.endsWith(".json")

/** Authenticated catalogs must not read from or write to the device-wide HTTP cache. */
object SavedCatalogRequestPrivacyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isCatalogPath(request.url.encodedPath) ||
            request.headers.names().none(CredentialRedirectGuard::isCredential)
        ) return chain.proceed(request)

        val policy = CacheControl.Builder().noCache().noStore().apply {
            // The Home snapshot request must never start a network call.
            if (request.cacheControl.onlyIfCached) onlyIfCached()
        }.build()
        return chain.proceed(request.newBuilder().cacheControl(policy).build())
    }
}

/**
 * Keeps eligible addon catalogs available for a fast Home. Never override an explicit no-store
 * or private directive: the cache is shared across app profiles, not private to one account.
 * Public catalogs may still be shown stale on Home while a normal request revalidates them.
 */
class SavedCatalogCacheInterceptor(private val cache: Cache) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != 200 && response.code != 304) return response
        if (!isCatalogPath(response.request.url.encodedPath)) return response

        val policy = response.cacheControl
        if (policy.noStore || policy.isPrivate || response.request.cacheControl.noStore ||
            response.request.headers.names().any(CredentialRedirectGuard::isCredential)
        ) {
            // A previously public row may have become private. Also evict on a 304 so the
            // cache cannot retain a response whose revalidation now prohibits storage.
            val urls = cache.urls()
            while (urls.hasNext()) {
                if (urls.next() == response.request.url.toString()) urls.remove()
            }
            return response.newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", "no-store")
                .build()
        }
        if ("search=" in response.request.url.encodedPath ||
            response.request.url.queryParameter("search") != null
        ) return response

        if (!policy.noCache && !policy.mustRevalidate) return response
        val maxAge = if (policy.noCache) 0 else policy.maxAgeSeconds.coerceAtLeast(0)
        return response.newBuilder()
            .removeHeader("Pragma")
            .header("Cache-Control", "max-age=$maxAge")
            .build()
    }
}
