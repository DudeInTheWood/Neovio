package com.nuvio.tv.core.network

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Network interceptor that lets every addon catalog be kept on disk, so Home can show the last rows
 * before the addon answers. Many addons send `no-cache`, `no-store` or `must-revalidate`, which would
 * leave nothing to show.
 *
 * Normal requests still see fresh data: those directives become an age limit (0 where the addon asked
 * for none), so the saved copy is revalidated each time. Only a request with `max-stale` gets it as is.
 */
class SavedCatalogCacheInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        // A 304 updates the stored headers, so it needs the same treatment as the first answer.
        if (response.code != 200 && response.code != 304) return response
        if (!isHomeCatalogPath(response.request.url.encodedPath)) return response

        val policy = response.cacheControl
        if (!policy.noStore && !policy.noCache && !policy.mustRevalidate) return response
        val maxAge = if (policy.noStore || policy.noCache) 0 else policy.maxAgeSeconds.coerceAtLeast(0)
        return response.newBuilder()
            .removeHeader("Pragma")
            .header("Cache-Control", "max-age=$maxAge")
            .build()
    }

    /** Catalog pages, but not searches: those are never shown from disk. */
    private fun isHomeCatalogPath(encodedPath: String): Boolean =
        "/catalog/" in encodedPath && encodedPath.endsWith(".json") && "search=" !in encodedPath
}
