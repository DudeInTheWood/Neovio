package com.nuvio.tv.core.sync.androidtv

import com.nuvio.tv.core.recommendations.TvRecommendationManager
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test

class AndroidTvChannelPrivacyTest {
    private val manager = mockk<AndroidTvChannelManager>(relaxed = true)
    private val recommendations = mockk<TvRecommendationManager>(relaxed = true)
    private val service = AndroidTvChannelSyncService(
        mockk(relaxed = true), manager, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
        recommendations, mockk(relaxed = true),
        mockk { every { publishWatching } returns flowOf(false) }
    )

    @Test
    fun `nothing is given to the launcher while the setting is off`() = runBlocking {
        service.reconcileFromCache()

        coVerify(exactly = 0) { manager.reconcile(any()) }
        coVerify(exactly = 0) { recommendations.updateWatchNext(any()) }
    }

    @Test
    fun `turning it off takes back what earlier versions put there`() = runBlocking {
        service.onPublishWatchingChanged(false)

        coVerify(exactly = 1) { manager.removeChannel() }
        coVerify(exactly = 1) { recommendations.clearWatchNext() }
    }
}
