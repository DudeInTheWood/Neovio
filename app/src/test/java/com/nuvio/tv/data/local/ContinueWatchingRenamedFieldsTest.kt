package com.nuvio.tv.data.local

import android.content.Context
import com.nuvio.tv.cachedNextUp
import com.nuvio.tv.profileManagerMock
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContinueWatchingRenamedFieldsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun cache() = ContinueWatchingEnrichmentCache(
        mockk<Context>(relaxed = true) { every { filesDir } returns folder.root },
        profileManagerMock()
    )

    @Test
    fun `a snapshot saved with fields renamed by R8 is ignored instead of read as nulls`() = runTest {
        cache().saveNextUpSnapshot(listOf(cachedNextUp("tt1")), force = true)
        assertEquals(listOf("tt1"), cache().getNextUpSnapshot().map { it.contentId })

        val file = folder.root.walkTopDown().single { it.isFile }
        file.writeText("""[{"a":"tt1","b":"series","c":"Show","h":1,"i":2}]""")
        assertEquals(emptyList<CachedNextUpItem>(), cache().getNextUpSnapshot())
    }
}
