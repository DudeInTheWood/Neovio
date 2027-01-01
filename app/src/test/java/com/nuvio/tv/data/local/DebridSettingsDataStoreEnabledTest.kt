package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.inMemoryStoreFactory
import com.nuvio.tv.profileManagerMock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridSettingsDataStoreEnabledTest {
    private val factory = inMemoryStoreFactory()
    private val dataStore = DebridSettingsDataStore(factory, profileManagerMock())

    private suspend fun canResolve() = dataStore.settings.first().canResolvePlayableLinks

    @Test
    fun `connecting an account lets it resolve links, also after a disconnect`() = runTest {
        assertFalse(canResolve())
        dataStore.setProviderApiKey(DebridProviders.TORBOX_ID, "key")
        assertTrue(canResolve())

        dataStore.setProviderApiKey(DebridProviders.TORBOX_ID, "")
        assertFalse(dataStore.settings.first().enabled)
        dataStore.setProviderApiKey(DebridProviders.TORBOX_ID, "key")
        assertTrue(canResolve())
    }

    @Test
    fun `an account connected before this was automatic starts resolving`() = runTest {
        factory.get(1, "debrid_settings").edit { it[stringPreferencesKey("torbox_api_key")] = "key" }
        assertTrue(canResolve())
    }

    @Test
    fun `turning it off is kept when a key is replaced or another account is added`() = runTest {
        dataStore.setProviderApiKey(DebridProviders.TORBOX_ID, "key")
        dataStore.setEnabled(false)
        dataStore.setProviderApiKey(DebridProviders.TORBOX_ID, "new key")
        dataStore.setProviderApiKey(DebridProviders.PREMIUMIZE_ID, "other")
        assertFalse(canResolve())
    }
}
