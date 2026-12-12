package ntu.ntth.grandsoniq.feature.discover.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.database.dao.CachedFeedDao
import ntu.ntth.grandsoniq.core.database.entity.CachedFeedEntity
import ntu.ntth.grandsoniq.core.database.mapper.CatalogCacheCodec
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import javax.inject.Inject
import javax.inject.Singleton

internal data class HomeCatalogSnapshot(
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList()
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
}

/**
 * Kho lưu cache cục bộ (Room `cached_feed`) cho dữ liệu Trang chủ và Khám phá.
 * Giúp ứng dụng hiển thị nội dung gần nhất thay vì màn hình trống khi mở app lúc mất mạng.
 */
@Singleton
class CatalogCacheStore @Inject constructor(
    private val cachedFeedDao: CachedFeedDao
) {
    internal suspend fun readHomeSnapshot(): HomeCatalogSnapshot? = withContext(Dispatchers.IO) {
        val songs = readSongs(KEY_HOME_SONGS)
        val albums = readList(KEY_HOME_ALBUMS, CatalogCacheCodec::decodeAlbums)
        val artists = readList(KEY_HOME_ARTISTS, CatalogCacheCodec::decodeArtists)
        val playlists = readList(KEY_HOME_PLAYLISTS, CatalogCacheCodec::decodePlaylists)
        val snapshot = HomeCatalogSnapshot(
            songs = songs,
            albums = albums,
            artists = artists,
            playlists = playlists
        )
        snapshot.takeUnless { it.isEmpty }
    }

    internal suspend fun saveHomeSnapshot(snapshot: HomeCatalogSnapshot) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        saveSongs(KEY_HOME_SONGS, snapshot.songs, now)
        upsertPayload(KEY_HOME_ALBUMS, CatalogCacheCodec.encodeAlbums(snapshot.albums), now)
        upsertPayload(KEY_HOME_ARTISTS, CatalogCacheCodec.encodeArtists(snapshot.artists), now)
        upsertPayload(KEY_HOME_PLAYLISTS, CatalogCacheCodec.encodePlaylists(snapshot.playlists), now)
    }

    suspend fun readSongs(sectionKey: String): List<Song> = withContext(Dispatchers.IO) {
        readList(sectionKey, CatalogCacheCodec::decodeSongs)
    }

    suspend fun saveSongs(
        sectionKey: String,
        songs: List<Song>,
        updatedAt: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        upsertPayload(sectionKey, CatalogCacheCodec.encodeSongs(songs), updatedAt)
    }

    suspend fun readGenres(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        readList(KEY_DISCOVER_GENRES, CatalogCacheCodec::decodeGenres)
    }

    suspend fun saveGenres(
        genres: List<Pair<String, String>>,
        updatedAt: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        upsertPayload(KEY_DISCOVER_GENRES, CatalogCacheCodec.encodeGenres(genres), updatedAt)
    }

    suspend fun readGenreShowcase(): List<Triple<String, String, String>> = withContext(Dispatchers.IO) {
        readList(KEY_DISCOVER_GENRES_SHOWCASE, CatalogCacheCodec::decodeGenreShowcase)
    }

    suspend fun saveGenreShowcase(
        genres: List<Triple<String, String, String>>,
        updatedAt: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        upsertPayload(KEY_DISCOVER_GENRES_SHOWCASE, CatalogCacheCodec.encodeGenreShowcase(genres), updatedAt)
    }

    suspend fun removePlaylistFromCache(playlistId: String) = withContext(Dispatchers.IO) {
        val cleanId = playlistId.trim()
        if (cleanId.isBlank()) return@withContext
        val existing = readList(KEY_HOME_PLAYLISTS, CatalogCacheCodec::decodePlaylists)
        if (existing.none { it.id == cleanId }) return@withContext
        val filtered = existing.filterNot { it.id == cleanId }
        upsertPayload(KEY_HOME_PLAYLISTS, CatalogCacheCodec.encodePlaylists(filtered), System.currentTimeMillis())
    }

    private suspend fun <T> readList(
        key: String,
        decode: (String) -> List<T>
    ): List<T> {
        val entity = cachedFeedDao.getByKey(key) ?: return emptyList()
        return runCatching { decode(entity.payloadJson) }.getOrDefault(emptyList())
    }

    private suspend fun upsertPayload(key: String, payloadJson: String, updatedAt: Long) {
        cachedFeedDao.upsert(
            CachedFeedEntity(
                sectionKey = key,
                payloadJson = payloadJson,
                updatedAt = updatedAt
            )
        )
    }

    companion object {
        const val KEY_HOME_SONGS = "home_songs"
        const val KEY_HOME_ALBUMS = "home_albums"
        const val KEY_HOME_ARTISTS = "home_artists"
        const val KEY_HOME_PLAYLISTS = "home_playlists"
        const val KEY_DISCOVER_CHART = "discover_chart"
        const val KEY_DISCOVER_RELEASES = "discover_releases"
        const val KEY_DISCOVER_GENRES = "discover_genres"
        const val KEY_DISCOVER_GENRES_SHOWCASE = "discover_genres_showcase"

        fun genreSongsKey(genreId: String): String = "discover_genre_${genreId.trim()}"
    }
}
