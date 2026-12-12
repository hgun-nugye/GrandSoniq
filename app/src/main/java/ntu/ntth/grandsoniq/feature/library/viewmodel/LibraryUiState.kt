package ntu.ntth.grandsoniq.feature.library.viewmodel

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.LocalDeviceSong
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User

enum class LibraryFilter(@param:StringRes val labelRes: Int) {
    ALL(R.string.library_filter_all),
    PLAYLISTS(R.string.library_filter_playlists),
    ALBUMS(R.string.library_filter_albums),
    ARTISTS(R.string.library_filter_artists),
    FAVORITES(R.string.library_filter_favorites),
    LOCAL(R.string.library_filter_local)
}

data class LibraryUiState(
    val isLoading: Boolean = true,
    val isSignedIn: Boolean = false,
    val user: User = User(),
    val selectedFilter: LibraryFilter = LibraryFilter.ALL,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val playlists: List<Playlist> = emptyList(),
    val favoriteSongs: List<Song> = emptyList(),
    val recentSongs: List<Song> = emptyList(),
    val savedAlbums: List<Album> = emptyList(),
    val followingArtists: List<Artist> = emptyList(),
    val localDeviceSongs: List<LocalDeviceSong> = emptyList(),
    val isScanningLocal: Boolean = false,
    val hasScannedLocal: Boolean = false,
    val hasLocalAudioPermission: Boolean = false,
    val isLocalPermissionDenied: Boolean = false,
    val hasAskedSystemLocalPermission: Boolean = false,
    val showLocalPermissionDialog: Boolean = false,
    val downloadedCount: Int = 0,
    val downloadingCount: Int = 0,
    val downloadedBytes: Long = 0L,
    val downloadedSongIds: Set<String> = emptySet(),
    val isOfflineMode: Boolean = false,
    val isOfflineError: Boolean = false,
    val showCreatePlaylistDialog: Boolean = false,
    val isCreatingPlaylist: Boolean = false,
    val newlyCreatedPlaylistId: String? = null,
    val errorMessage: String? = null,
    val feedbackMessage: String? = null
) {
    val hasAnyContent: Boolean
        get() = playlists.isNotEmpty() || favoriteSongs.isNotEmpty() ||
            recentSongs.isNotEmpty() || savedAlbums.isNotEmpty() || followingArtists.isNotEmpty()
}
