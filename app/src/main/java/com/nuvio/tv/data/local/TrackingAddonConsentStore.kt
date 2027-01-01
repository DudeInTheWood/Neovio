package com.nuvio.tv.data.local

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Addons the user has agreed may be told what they watch. An addon can start asking for that in a
 * later version, long after it was installed, so what its manifest asks for is not enough.
 */
@Singleton
class TrackingAddonConsentStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val preferences by lazy { context.getSharedPreferences("tracking_addon_consent", Context.MODE_PRIVATE) }

    fun grant(url: String) {
        preferences.edit().putBoolean(consentKey(url), true).apply()
    }

    fun isGranted(url: String): Boolean = preferences.getBoolean(consentKey(url), false)
}

internal fun consentKey(url: String): String {
    val trimmed = url.trim().replaceFirst(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
    val path = trimmed.substringBefore('?').trimEnd('/').removeSuffix("/manifest.json").trimEnd('/')
    val query = trimmed.substringAfter('?', "")
    return if (query.isEmpty()) path else "$path?$query"
}
