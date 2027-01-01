package com.nuvio.tv.data.remote.api

import com.nuvio.tv.data.remote.dto.AddonManifestDto
import com.nuvio.tv.data.remote.dto.CatalogResponseDto
import com.nuvio.tv.data.remote.dto.MetaResponseDto
import com.nuvio.tv.data.remote.dto.MetaScheduleResponseDto
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import com.nuvio.tv.data.remote.dto.SubtitleResponseDto
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Url

interface AddonApi {

    @GET
    suspend fun getManifest(@Url manifestUrl: String): Response<AddonManifestDto>

    @GET
    suspend fun getCatalog(@Url catalogUrl: String): Response<CatalogResponseDto>

    /**
     * The last saved copy of a catalog, whatever its age, without touching the network. Answers 504
     * when there is none. A plain [Call] so it can run with `execute()`, outside the per-host request
     * limit that network requests to the same addon may have used up.
     */
    @GET
    @Headers("Cache-Control: only-if-cached, max-stale=2147483647")
    fun getSavedCatalog(@Url catalogUrl: String): Call<CatalogResponseDto>

    @GET
    suspend fun getMeta(@Url metaUrl: String): Response<MetaResponseDto>

    @GET
    suspend fun getMetaSchedule(@Url metaUrl: String): Response<MetaScheduleResponseDto>

    @GET
    suspend fun getStreams(@Url streamUrl: String): Response<StreamResponseDto>

    @GET
    suspend fun getSubtitles(@Url subtitleUrl: String): Response<SubtitleResponseDto>

    @GET
    @Headers("Cache-Control: no-cache")
    suspend fun sendEvent(@Url eventUrl: String): Response<ResponseBody>
}
