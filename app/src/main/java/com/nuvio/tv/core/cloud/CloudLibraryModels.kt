package com.nuvio.tv.core.cloud

import com.nuvio.tv.core.debrid.DebridProvider
import com.nuvio.tv.domain.model.Video

enum class CloudLibraryItemType {
    Torrent,
    Usenet,
    WebDownload,
    File
}

data class CloudLibraryFile(
    val id: String?,
    val name: String,
    val sizeBytes: Long? = null,
    val mimeType: String? = null,
    val playable: Boolean = true,
    val playbackUrl: String? = null
) {
    val stableKey: String
        get() = id ?: name
}

data class CloudLibraryItem(
    val providerId: String,
    val providerName: String,
    val id: String,
    val type: CloudLibraryItemType,
    val name: String,
    val status: String? = null,
    val sizeBytes: Long? = null,
    val progressFraction: Float? = null,
    val files: List<CloudLibraryFile> = emptyList(),
    /** A torrent's info hash, when the provider gives it. */
    val hash: String? = null
) {
    val stableKey: String
        get() = "$providerId:${type.name}:$id"

    val playableFiles: List<CloudLibraryFile>
        get() = files.filter { it.playable }
}

data class CloudLibraryProviderState(
    val provider: DebridProvider,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val items: List<CloudLibraryItem> = emptyList()
) {
    val providerId: String
        get() = provider.id

    val providerName: String
        get() = provider.displayName
}

data class CloudLibraryUiState(
    val isLoaded: Boolean = false,
    val isEnabled: Boolean = true,
    val isRefreshing: Boolean = false,
    val providers: List<CloudLibraryProviderState> = emptyList()
) {
    val items: List<CloudLibraryItem>
        get() = providers.flatMap { it.items }

    val hasConnectedProvider: Boolean
        get() = providers.isNotEmpty()
}

sealed interface CloudLibraryPlaybackResult {
    data class Success(
        val url: String,
        val filename: String? = null,
        val videoSizeBytes: Long? = null
    ) : CloudLibraryPlaybackResult

    data object MissingCredentials : CloudLibraryPlaybackResult
    data object NotPlayable : CloudLibraryPlaybackResult
    data class Failed(val message: String? = null) : CloudLibraryPlaybackResult
}

data class CloudLibraryPlaybackInfo(
    val item: CloudLibraryItem,
    val file: CloudLibraryFile,
    val url: String,
    val filename: String? = null,
    val videoSizeBytes: Long? = null,
    val sessionToken: String,
    val sequenceIndex: Int
)

data class CloudLibraryPlaybackContext(
    val item: CloudLibraryItem,
    val currentFileKey: String
) {
    val currentIndex: Int
        get() = item.playableFiles.indexOfFirst { it.stableKey == currentFileKey }

    val currentFile: CloudLibraryFile?
        get() = item.playableFiles.getOrNull(currentIndex)

    val nextFile: CloudLibraryFile?
        get() = item.playableFiles.getOrNull(currentIndex + 1)

    fun advanceTo(file: CloudLibraryFile): CloudLibraryPlaybackContext =
        copy(currentFileKey = file.stableKey)

    fun videoId(file: CloudLibraryFile): String = "${item.stableKey}:${file.stableKey}"

    fun fileForVideoId(videoId: String?): CloudLibraryFile? =
        videoId?.let { requestedId ->
            item.playableFiles.firstOrNull { file -> videoId(file) == requestedId }
        } ?: currentFile

    fun episodeNumber(file: CloudLibraryFile): Int? =
        item.playableFiles.indexOfFirst { it.stableKey == file.stableKey }
            .takeIf { it >= 0 }
            ?.plus(1)

    fun asVideos(): List<Video> = item.playableFiles.mapIndexed { index, file ->
        Video(
            id = videoId(file),
            title = file.name,
            released = null,
            thumbnail = null,
            season = 1,
            episode = index + 1,
            overview = null,
            available = true
        )
    }

    companion object {
        fun create(item: CloudLibraryItem, file: CloudLibraryFile): CloudLibraryPlaybackContext? {
            val context = CloudLibraryPlaybackContext(
                item = item,
                currentFileKey = file.stableKey
            )
            return context.takeIf { it.currentIndex >= 0 }
        }
    }
}
