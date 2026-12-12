package ntu.ntth.grandsoniq.feature.discover.viewmodel

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.LocalDeviceSong
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song

enum class SearchResultTab(@param:StringRes val labelRes: Int) {
    ALL(R.string.search_tab_all),
    LOCAL(R.string.search_tab_local),
    SONGS(R.string.search_tab_songs),
    ARTISTS(R.string.search_tab_artists),
    ALBUMS(R.string.search_tab_albums),
    PLAYLISTS(R.string.search_tab_playlists)
}

sealed interface QuickEntityItem {
    val id: String
    val title: String
    val secondaryText: String
    val imageUrl: String

    data class SongItem(val song: Song) : QuickEntityItem {
        override val id: String = "song_${song.id}"
        override val title: String = song.title.ifBlank { song.id }
        override val secondaryText: String = song.artistName
        override val imageUrl: String = song.coverUrl
    }

    data class ArtistItem(val artist: Artist) : QuickEntityItem {
        override val id: String = "artist_${artist.id}"
        override val title: String = artist.name
        override val secondaryText: String = ""
        override val imageUrl: String = artist.avatarUrl
    }

    data class AlbumItem(val album: Album) : QuickEntityItem {
        override val id: String = "album_${album.id}"
        override val title: String = album.title
        override val secondaryText: String = album.artistName
        override val imageUrl: String = album.coverUrl
    }

    data class PlaylistItem(val playlist: Playlist) : QuickEntityItem {
        override val id: String = "playlist_${playlist.id}"
        override val title: String = playlist.name
        override val secondaryText: String = playlist.ownerName
        override val imageUrl: String = playlist.coverUrl
    }
}

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val showAllResults: Boolean = false,
    val selectedTab: SearchResultTab = SearchResultTab.ALL,
    val recentSearches: List<String> = emptyList(),
    val suggestionTexts: List<String> = emptyList(),
    val quickEntities: List<QuickEntityItem> = emptyList(),
    val topResult: QuickEntityItem? = null,
    val titleMatchedSongs: List<Song> = emptyList(),
    val lyricsMatchedSongs: List<Song> = emptyList(),
    val matchedLyricsSnippets: Map<String, String> = emptyMap(),
    val songs: List<Song> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val localSongs: List<LocalDeviceSong> = emptyList(),
    val errorMessage: String? = null
) {
    val isEmptyResult: Boolean
        get() = query.isNotBlank() && !isLoading &&
            songs.isEmpty() && artists.isEmpty() && albums.isEmpty() &&
            playlists.isEmpty() && localSongs.isEmpty()
}
