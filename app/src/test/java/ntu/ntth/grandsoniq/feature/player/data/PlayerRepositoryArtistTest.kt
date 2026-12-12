package ntu.ntth.grandsoniq.feature.player.data

import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRepositoryArtistTest {

    @Test
    fun `mergeResolvedArtists preserves multi-artist order and uses cached Firestore profiles`() {
        val song = Song(
            id = "song_1",
            title = "Collab Track",
            artistIds = listOf("art_1", "art_2"),
            artistNames = listOf("Sơn Tùng M-TP", "HIEUTHUHAI")
        )
        val cached = mapOf(
            "art_1" to Artist(
                id = "art_1",
                name = "Sơn Tùng M-TP Official",
                avatarUrl = "https://cdn.example.com/art1.jpg",
                followerCount = 500_000L,
                isVerified = true
            ),
            "art_2" to Artist(
                id = "art_2",
                name = "",
                avatarUrl = "",
                followerCount = 120_000L,
                isVerified = false
            )
        )

        val merged = PlayerRepositoryImpl.mergeResolvedArtists(song, cached)

        assertEquals(2, merged.size)
        assertEquals("art_1", merged[0].id)
        assertEquals("Sơn Tùng M-TP Official", merged[0].name)
        assertEquals("https://cdn.example.com/art1.jpg", merged[0].avatarUrl)
        assertTrue(merged[0].isVerified)

        // Blank Firestore name falls back to song.artistNames entry; blank avatar stays empty safely.
        assertEquals("art_2", merged[1].id)
        assertEquals("HIEUTHUHAI", merged[1].name)
        assertEquals("", merged[1].avatarUrl)
        assertEquals(120_000L, merged[1].followerCount)
    }

    @Test
    fun `mergeResolvedArtists handles missing artist docs and legacy name-only songs`() {
        val missingDocSong = Song(
            id = "song_2",
            artistId = "missing_art",
            artistName = "Bùi Công Nam"
        )
        val missingMerged = PlayerRepositoryImpl.mergeResolvedArtists(missingDocSong, emptyMap())
        assertEquals(1, missingMerged.size)
        assertEquals("missing_art", missingMerged[0].id)
        assertEquals("Bùi Công Nam", missingMerged[0].name)
        assertEquals("", missingMerged[0].avatarUrl)

        val nameOnlySong = Song(
            id = "song_3",
            artistName = "JustaTee, Phương Ly"
        )
        val nameOnlyMerged = PlayerRepositoryImpl.mergeResolvedArtists(nameOnlySong, emptyMap())
        assertEquals(2, nameOnlyMerged.size)
        assertEquals("", nameOnlyMerged[0].id)
        assertEquals("JustaTee", nameOnlyMerged[0].name)
        assertEquals("", nameOnlyMerged[1].id)
        assertEquals("Phương Ly", nameOnlyMerged[1].name)
    }

    @Test
    fun `scoreSimilarSongs prioritizes genreId artistIds and albumId while excluding played tracks`() {
        val seed = Song(
            id = "s_seed",
            genreID = "ballad",
            artistIds = listOf("art_1"),
            albumId = "alb_1"
        )
        val bestMatch = Song(
            id = "s_best",
            genreID = "ballad",
            artistIds = listOf("art_1"),
            albumId = "alb_1",
            playCount = 100L
        )
        val genreArtistMatch = Song(
            id = "s_mid",
            genreID = "ballad",
            artistIds = listOf("art_1"),
            albumId = "alb_other",
            playCount = 999L
        )
        val genreOnly = Song(
            id = "s_low",
            genreID = "ballad",
            artistIds = listOf("art_2"),
            playCount = 5_000L
        )
        val excluded = Song(
            id = "s_excluded",
            genreID = "ballad",
            artistIds = listOf("art_1"),
            albumId = "alb_1",
            playCount = 10_000L
        )

        val ranked = PlayerRepositoryImpl.scoreSimilarSongs(
            seedSong = seed,
            pool = listOf(seed, genreOnly, excluded, genreArtistMatch, bestMatch),
            excludeIds = setOf("s_excluded"),
            limit = 5
        )

        assertEquals(listOf("s_best", "s_mid", "s_low"), ranked.map { it.id })
    }
}
