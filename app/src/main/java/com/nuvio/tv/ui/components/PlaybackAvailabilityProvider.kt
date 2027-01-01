package com.nuvio.tv.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.streams.PlaybackAvailability
import com.nuvio.tv.core.searchsources.SearchSourceSettings
import com.nuvio.tv.core.searchsources.TorboxAccountFiles
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.PluginDataStore
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.ServerStreams
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal val LocalPlaybackAvailability = compositionLocalOf { PlaybackAvailability() }

@HiltViewModel
internal class PlaybackAvailabilityViewModel @Inject constructor(
    addonRepository: AddonRepository,
    pluginDataStore: PluginDataStore,
    metaRepository: MetaRepository,
    usenetSettings: UsenetSourceSettings,
    serverRepository: ServerRepository,
    serverStreams: ServerStreams,
    searchSettings: SearchSourceSettings,
    accountFiles: TorboxAccountFiles
) : ViewModel() {
    private val enabledScrapers = if (AppFeaturePolicy.pluginsEnabled) {
        combine(
            pluginDataStore.scrapers,
            pluginDataStore.repositories,
            pluginDataStore.pluginsEnabled
        ) { scrapers, repos, enabled ->
            if (!enabled) return@combine emptyList()
            val repoIds = repos.mapTo(HashSet(repos.size)) { it.id }
            scrapers.filter { it.enabled && it.repositoryId in repoIds }
        }
    } else {
        flowOf(emptyList())
    }

    // Reading the settings decrypts them: keep it off the main thread, and only pass on changes.
    private val usenetReady = usenetSettings.snapshots.map { (_, result) -> result.getOrNull()?.ready == true }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    private val searchReady = searchSettings.snapshots.map { (_, result) -> result.getOrNull()?.ready == true }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    /** A new value each time the files in the Torbox account were read and differ. */
    private val accountRevision = channelFlow {
        launch { accountFiles.account.collect { accountFiles.refresh(it) } }
        accountFiles.revision.collect { send(it) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    val availability = combine(
        addonRepository.getInstalledAddons(),
        enabledScrapers,
        serverRepository.uiState,
        combine(usenetReady, searchReady) { usenet, search -> usenet to search },
        accountRevision
    ) { addons, scrapers, _, (usenet, search), revision ->
        PlaybackAvailability(
            addons,
            scrapers,
            isLoaded = true,
            usenetReady = usenet,
            searchReady = search,
            accountRevision = revision,
            cachedMeta = metaRepository::getCachedMeta,
            serverStreams = serverStreams::canServe,
            accountHas = accountFiles::has
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackAvailability())
}

@Composable
internal fun PlaybackAvailabilityProvider(content: @Composable () -> Unit) {
    val viewModel: PlaybackAvailabilityViewModel = hiltViewModel()
    val availability by viewModel.availability.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalPlaybackAvailability provides availability, content = content)
}

/** Why a title cannot play, as a message that says what to do when a source is missing. */
@get:StringRes
internal val PlaybackAvailability.unavailableMessage: Int
    get() = if (needsStreamSource) R.string.playback_add_source_message else R.string.playback_unavailable_message

internal fun PlaybackAvailability.canStream(item: ContinueWatchingItem): Boolean = when (item) {
    is ContinueWatchingItem.InProgress -> canStream(
        item.progress.contentType, item.progress.videoId, item.progress.contentId
    )
    is ContinueWatchingItem.NextUp -> canStream(
        item.info.contentType, item.info.videoId, item.info.contentId
    )
}
