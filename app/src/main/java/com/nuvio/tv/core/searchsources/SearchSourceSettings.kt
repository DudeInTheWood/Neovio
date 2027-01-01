package com.nuvio.tv.core.searchsources

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Each profile's search sources, encrypted on this device because they hold API keys. Never synced. */
@Singleton
class SearchSourceSettings @Inject constructor(
    @ApplicationContext context: Context,
    private val profiles: Lazy<ProfileManager>
) : ProfileScopedCredentialStore {
    private val preferences = context.getSharedPreferences("search_sources", Context.MODE_PRIVATE)
    private val revision = MutableStateFlow(0)
    private val json = Json { ignoreUnknownKeys = true }
    private val decrypted = HashMap<Int, SearchSourceConfiguration>()

    /** Reading decrypts: collect off the main thread. */
    val snapshots: Flow<Pair<Int, Result<SearchSourceConfiguration>>>
        get() = combine(profiles.get().activeProfileId, revision) { id, _ -> id to runCatching { read(id) } }

    @Synchronized
    fun read(profileId: Int = profiles.get().activeProfileId.value): SearchSourceConfiguration {
        decrypted[profileId]?.let { return it }
        val encrypted = preferences.getString(name(profileId), null) ?: return SearchSourceConfiguration()
        val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(name(profileId).toByteArray())
        val text = cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)).toString(Charsets.UTF_8)
        return json.decodeFromString<SearchSourceConfiguration>(text).also { decrypted[profileId] = it }
    }

    /** Changes what is saved for the active profile, or [profile]; throws when that cannot be read, or the result is not valid. */
    @Synchronized
    fun update(
        profile: Int? = null,
        change: (SearchSourceConfiguration) -> SearchSourceConfiguration
    ): SearchSourceConfiguration {
        val profileId = profile ?: profiles.get().activeProfileId.value
        val value = change(read(profileId))
        value.validate()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name(profileId).toByteArray())
        val bytes = cipher.iv + cipher.doFinal(json.encodeToString(value).toByteArray())
        check(preferences.edit().putString(name(profileId), Base64.encodeToString(bytes, Base64.NO_WRAP)).commit()) {
            "Could not save the search sources"
        }
        decrypted[profileId] = value
        revision.value += 1
        return value
    }

    @Synchronized
    override fun removeProfile(profileId: Int) {
        decrypted.remove(profileId)
        check(preferences.edit().remove(name(profileId)).commit())
        revision.value += 1
    }

    @Synchronized
    override fun clearAllProfiles() {
        decrypted.clear()
        check(preferences.edit().clear().commit())
        revision.value += 1
    }

    private fun name(profileId: Int) = "profile_$profileId"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "neovio_search_sources_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
