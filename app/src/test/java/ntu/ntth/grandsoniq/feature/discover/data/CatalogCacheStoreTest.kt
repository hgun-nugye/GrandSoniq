package ntu.ntth.grandsoniq.feature.discover.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import ntu.ntth.grandsoniq.core.database.dao.CachedFeedDao
import ntu.ntth.grandsoniq.core.database.entity.CachedFeedEntity
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeCachedFeedDao : CachedFeedDao {
    private val rows = MutableStateFlow<Map<String, CachedFeedEntity>>(emptyMap())

    override fun observeByKey(sectionKey: String): Flow<CachedFeedEntity?> =
        rows.map { it[sectionKey] }

    override suspend fun getByKey(sectionKey: String): CachedFeedEntity? =
        rows.value[sectionKey]

    override suspend fun upsert(item: CachedFeedEntity) {
        rows.value = rows.value + (item.sectionKey to item)
    }

    override suspend fun clearAll() {
        rows.value = emptyMap()
    }
}

class CatalogCacheStoreTest {

    @Test
    fun `home snapshot round trips songs with quotes unicode albums artists and playlists`() = runBlocking {
        val dao = FakeCachedFeedDao()
        val store = CatalogCacheStore(dao)
        assertNull(store.readHomeSnapshot())

        val publisher = Publisher(
            id = "pub_sony",
            name = "Sony Music Entertainment",
            logoUrl = "https://cdn.example/sony.png",
            isVerified = true,
            status = "active"
        )
        val song = Song(
            id = "s_1",
            title = "Để Mị Nói \"Cho\" Mà Nghe",
            artistId = "art_1",
            artistIds = listOf("art_1", "art_2"),
            artistName = "Hoàng Thùy Linh, Đen",
            artistNames = listOf("Hoàng Thùy Linh", "Đen"),
            albumId = "alb_1",
            playlistIds = listOf("pl_1"),
            genre = "Pop\nV-Pop",
            audioUrl = "https://cdn.example/s1.mp3",
            audioUrls = AudioUrls(
                normal = "https://cdn.example/s1-n.mp3",
                high = "https://cdn.example/s1-h.mp3",
                lossless = "https://cdn.example/s1.flac"
            ),
            coverUrl = "https://cdn.example/cover.jpg",
            duration = 215_000L,
            playCount = 12_500L,
            isPremium = true,
            createdAt = 1_700_000_000_000L,
            trackNumber = 3,
            publisherId = "pub_sony",
            publisher = publisher,
            moderationStatus = "approved"
        )
        val album = Album(
            id = "alb_1",
            title = "Hoàng",
            artistId = "art_1",
            artistName = "Hoàng Thùy Linh",
            songIds = listOf("s_1"),
            releaseDate = 1_650_000_000_000L,
            publisherId = "pub_sony",
            publisher = publisher,
            moderationStatus = "approved"
        )
        val artist = Artist(
            id = "art_1",
            name = "Hoàng Thùy Linh",
            followerCount = 99_000L,
            isVerified = true,
            updatedAt = 1_700_000_050_000L
        )
        val playlist = Playlist(
            id = "pl_1",
            name = "Top Hits Việt",
            ownerName = "GrandSoniq",
            songIds = listOf("s_1"),
            isPublic = true,
            createdAt = 1_700_000_123_000L
        )

        store.saveHomeSnapshot(
            HomeCatalogSnapshot(
                songs = listOf(song),
                albums = listOf(album),
                artists = listOf(artist),
                playlists = listOf(playlist)
            )
        )

        val restored = store.readHomeSnapshot()
        assertNotNull(restored)
        assertEquals(listOf(song), restored?.songs)
        assertEquals(listOf(album), restored?.albums)
        assertEquals(listOf(artist), restored?.artists)
        assertEquals(listOf(playlist), restored?.playlists)
    }

    @Test
    fun `discover chart and genres cache cleanly per section key`() = runBlocking {
        val dao = FakeCachedFeedDao()
        val store = CatalogCacheStore(dao)

        val genres = listOf("g1" to "V-Pop", "g2" to "Jazz & Lofi")
        store.saveGenres(genres)
        assertEquals(genres, store.readGenres())

        val chartSong = Song(
            id = "chart_1",
            title = "Top 1",
            artistName = "Ca sĩ A",
            artistNames = listOf("Ca sĩ A"),
            playCount = 5_000L
        )
        store.saveSongs(CatalogCacheStore.KEY_DISCOVER_CHART, listOf(chartSong))
        assertEquals(listOf(chartSong), store.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART))
    }
}
