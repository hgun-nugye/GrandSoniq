package ntu.ntth.grandsoniq.feature.discover.domain

import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song

internal data class HomePersonalizationSignals(
    val preferredArtistIds: Set<String> = emptySet(),
    val favoriteSongIds: Set<String> = emptySet(),
    val recentSongIds: List<String> = emptyList(),
    val savedAlbumIds: Set<String> = emptySet(),
    val weeklyArtistPlayCounts: Map<String, Int> = emptyMap(),
    val weeklyGenrePlayCounts: Map<String, Int> = emptyMap(),
    val weeklySongPlayCounts: Map<String, Int> = emptyMap()
) {
    val hasSignals: Boolean
        get() = preferredArtistIds.isNotEmpty() ||
            favoriteSongIds.isNotEmpty() ||
            recentSongIds.isNotEmpty() ||
            savedAlbumIds.isNotEmpty() ||
            weeklyArtistPlayCounts.isNotEmpty() ||
            weeklyGenrePlayCounts.isNotEmpty() ||
            weeklySongPlayCounts.isNotEmpty()
}

internal sealed interface PlaylistMatchReason {
    data class Artist(val artistName: String) : PlaylistMatchReason
    data object FavoriteSongs : PlaylistMatchReason
    data object RecentSongs : PlaylistMatchReason
    data class Genre(val genreName: String) : PlaylistMatchReason
    data object Taste : PlaylistMatchReason
}

internal data class PersonalizedPlaylistItem(
    val playlist: Playlist,
    val displayCoverUrl: String,
    val songCount: Int,
    val matchScore: Int,
    val matchReason: PlaylistMatchReason?
)

internal object HomePersonalization {

    fun selectPersonalizedPlaylists(
        playlists: List<Playlist>,
        songs: List<Song>,
        artists: List<Artist>,
        signals: HomePersonalizationSignals,
        limit: Int
    ): List<PersonalizedPlaylistItem> {
        if (playlists.isEmpty()) return emptyList()

        val songById = songs.associateBy { it.id }
        val artistNameById = artists.associate { it.id to it.name }
        val tasteProfile = buildTasteProfile(songs, signals)

        return playlists
            .filter { it.isCuratedForHome }
            .distinctBy { it.id }
            .map { playlist ->
                val resolvedSongs = resolvePlaylistSongs(playlist, songs, songById)
                val coverUrl = playlist.coverUrl.trim().ifBlank {
                    resolvedSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                }
                val songCount = maxOf(playlist.songIds.size, resolvedSongs.size)

                val scoreResult = scorePlaylist(
                    playlist = playlist,
                    playlistSongs = resolvedSongs,
                    tasteProfile = tasteProfile,
                    signals = signals,
                    artistNameById = artistNameById
                )

                PersonalizedPlaylistItem(
                    playlist = playlist,
                    displayCoverUrl = coverUrl,
                    songCount = songCount,
                    matchScore = scoreResult.first,
                    matchReason = scoreResult.second
                )
            }
            .sortedWith(
                compareByDescending<PersonalizedPlaylistItem> { it.matchScore }
                    .thenByDescending { it.songCount > 0 }
                    .thenByDescending { it.displayCoverUrl.isNotBlank() }
                    .thenByDescending { it.songCount }
                    .thenByDescending { it.playlist.createdAt }
            )
            .take(limit)
    }

    fun selectPersonalizedSongs(
        songs: List<Song>,
        signals: HomePersonalizationSignals,
        limit: Int
    ): List<Song> {
        if (songs.isEmpty()) return emptyList()
        val distinctSongs = songs.distinctBy { it.id }
        if (!signals.hasSignals) {
            return distinctSongs
                .sortedWith(compareByDescending<Song> { it.createdAt }.thenByDescending { it.playCount })
                .take(limit)
        }

        val taste = buildTasteProfile(distinctSongs, signals)
        return distinctSongs
            .map { song -> song to scoreSong(song, taste, signals) }
            .sortedWith(
                compareByDescending<Pair<Song, Int>> { it.second }
                    .thenByDescending { it.first.playCount }
                    .thenByDescending { it.first.createdAt }
            )
            .map { it.first }
            .take(limit)
    }

    fun selectPersonalizedArtists(
        artists: List<Artist>,
        songs: List<Song>,
        signals: HomePersonalizationSignals,
        limit: Int
    ): List<Artist> {
        if (artists.isEmpty()) return emptyList()
        val taste = buildTasteProfile(songs, signals)
        val songCountByArtist = buildMap<String, Int> {
            songs.forEach { song ->
                song.resolvedArtistIds().forEach { artistId ->
                    put(artistId, (get(artistId) ?: 0) + 1)
                }
            }
        }

        return artists
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<Artist> { it.id in signals.preferredArtistIds }
                    .thenByDescending { taste.artistScores[it.id] ?: 0 }
                    .thenByDescending { it.isVerified }
                    .thenByDescending { it.followerCount }
                    .thenByDescending { songCountByArtist[it.id] ?: 0 }
                    .thenByDescending { it.avatarUrl.isNotBlank() }
            )
            .take(limit)
    }

    fun selectPersonalizedAlbums(
        albums: List<Album>,
        songs: List<Song>,
        signals: HomePersonalizationSignals,
        limit: Int
    ): List<Album> {
        if (albums.isEmpty()) return emptyList()
        val taste = buildTasteProfile(songs, signals)
        val songById = songs.associateBy { it.id }

        return albums
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<Album> { album ->
                    scoreAlbum(album, songById, taste, signals)
                }
                    .thenByDescending { it.songIds.isNotEmpty() }
                    .thenByDescending { it.coverUrl.isNotBlank() }
                    .thenByDescending { it.songIds.size }
                    .thenByDescending { it.releaseDate }
            )
            .take(limit)
    }

    private data class TasteProfile(
        val artistScores: Map<String, Int>,
        val genreScores: Map<String, Int>,
        val albumScores: Map<String, Int>,
        val recentRankBySongId: Map<String, Int>
    )

    private fun buildTasteProfile(
        catalogSongs: List<Song>,
        signals: HomePersonalizationSignals
    ): TasteProfile {
        val songById = catalogSongs.associateBy { it.id }
        val artistScores = mutableMapOf<String, Int>()
        val genreScores = mutableMapOf<String, Int>()
        val albumScores = mutableMapOf<String, Int>()
        val recentRank = mutableMapOf<String, Int>()

        signals.preferredArtistIds.forEach { artistId ->
            artistScores[artistId] = (artistScores[artistId] ?: 0) + 18
        }

        signals.weeklyArtistPlayCounts.forEach { (artistId, plays) ->
            if (artistId.isNotBlank() && plays > 0) {
                artistScores[artistId] = (artistScores[artistId] ?: 0) + (plays.coerceAtMost(20) * 4)
            }
        }

        signals.weeklyGenrePlayCounts.forEach { (genre, plays) ->
            val clean = genre.trim().lowercase()
            if (clean.isNotBlank() && plays > 0) {
                genreScores[clean] = (genreScores[clean] ?: 0) + (plays.coerceAtMost(20) * 4)
            }
        }

        signals.savedAlbumIds.forEach { albumId ->
            if (albumId.isNotBlank()) {
                albumScores[albumId] = (albumScores[albumId] ?: 0) + 16
            }
        }

        signals.favoriteSongIds.forEach { songId ->
            songById[songId]?.let { song ->
                song.resolvedArtistIds().forEach { artistId ->
                    artistScores[artistId] = (artistScores[artistId] ?: 0) + 8
                }
                val g = song.genre.trim().lowercase()
                if (g.isNotBlank()) genreScores[g] = (genreScores[g] ?: 0) + 7
                if (song.albumId.isNotBlank()) {
                    albumScores[song.albumId] = (albumScores[song.albumId] ?: 0) + 6
                }
            }
        }

        signals.recentSongIds.forEachIndexed { index, songId ->
            val recencyBonus = (12 - index).coerceAtLeast(2)
            recentRank.putIfAbsent(songId, recencyBonus)
            songById[songId]?.let { song ->
                song.resolvedArtistIds().forEach { artistId ->
                    artistScores[artistId] = (artistScores[artistId] ?: 0) + (recencyBonus / 2 + 2)
                }
                val g = song.genre.trim().lowercase()
                if (g.isNotBlank()) {
                    genreScores[g] = (genreScores[g] ?: 0) + (recencyBonus / 2 + 2)
                }
                if (song.albumId.isNotBlank()) {
                    albumScores[song.albumId] = (albumScores[song.albumId] ?: 0) + 4
                }
            }
        }

        return TasteProfile(
            artistScores = artistScores,
            genreScores = genreScores,
            albumScores = albumScores,
            recentRankBySongId = recentRank
        )
    }

    private fun resolvePlaylistSongs(
        playlist: Playlist,
        catalogSongs: List<Song>,
        songById: Map<String, Song>
    ): List<Song> {
        val fromIds = playlist.songIds.mapNotNull { songById[it] }
        val seenIds = fromIds.mapTo(mutableSetOf()) { it.id }
        val fromBackLinks = catalogSongs.filter { it.id !in seenIds && playlist.id in it.playlistIds }
        return fromIds + fromBackLinks
    }

    private fun scorePlaylist(
        playlist: Playlist,
        playlistSongs: List<Song>,
        tasteProfile: TasteProfile,
        signals: HomePersonalizationSignals,
        artistNameById: Map<String, String>
    ): Pair<Int, PlaylistMatchReason?> {
        if (!signals.hasSignals) return 0 to null

        var score = 0
        var matchedFavSongs = 0
        var matchedRecentSongs = 0
        var matchedArtistId: String? = null
        var bestArtistScore = 0
        val matchedGenres = mutableSetOf<String>()

        if (playlist.ownerId in signals.preferredArtistIds) {
            score += 24
            matchedArtistId = playlist.ownerId
            bestArtistScore = Int.MAX_VALUE
        }

        playlistSongs.forEach { song ->
            if (song.id in signals.favoriteSongIds) {
                score += 14
                matchedFavSongs++
            }
            val recency = tasteProfile.recentRankBySongId[song.id]
            if (recency != null) {
                score += 6 + recency
                matchedRecentSongs++
            }
            val weeklySongPlays = signals.weeklySongPlayCounts[song.id] ?: 0
            if (weeklySongPlays > 0) {
                score += weeklySongPlays.coerceAtMost(10) * 3
            }
            song.resolvedArtistIds().forEach { artistId ->
                val aScore = tasteProfile.artistScores[artistId] ?: 0
                if (aScore > 0) {
                    score += if (artistId in signals.preferredArtistIds) 14 else aScore.coerceAtMost(12)
                    if (aScore > bestArtistScore) {
                        bestArtistScore = aScore
                        matchedArtistId = artistId
                    }
                }
            }
            val genreLower = song.genre.trim().lowercase()
            if (genreLower.isNotBlank() && (tasteProfile.genreScores[genreLower] ?: 0) > 0) {
                score += (tasteProfile.genreScores[genreLower] ?: 0).coerceAtMost(10)
                matchedGenres += song.genre.trim()
            }
            if (song.albumId.isNotBlank() && (tasteProfile.albumScores[song.albumId] ?: 0) > 0) {
                score += 6
            }
        }

        if (score == 0) {
            val categoryLower = playlist.category.trim().lowercase()
            if (categoryLower.isNotBlank() && (tasteProfile.genreScores[categoryLower] ?: 0) > 0) {
                score += 8
            }
        }

        val reason: PlaylistMatchReason? = when {
            score <= 0 -> null
            matchedArtistId != null && !artistNameById[matchedArtistId].isNullOrBlank() ->
                PlaylistMatchReason.Artist(artistNameById[matchedArtistId].orEmpty())
            matchedFavSongs > 0 -> PlaylistMatchReason.FavoriteSongs
            matchedRecentSongs > 0 -> PlaylistMatchReason.RecentSongs
            matchedGenres.isNotEmpty() -> PlaylistMatchReason.Genre(matchedGenres.first())
            else -> PlaylistMatchReason.Taste
        }

        return score to reason
    }

    private fun scoreSong(
        song: Song,
        taste: TasteProfile,
        signals: HomePersonalizationSignals
    ): Int {
        var score = 0
        song.resolvedArtistIds().forEach { artistId ->
            if (artistId in signals.preferredArtistIds) score += 26
            score += (taste.artistScores[artistId] ?: 0).coerceAtMost(24)
        }
        val genreKey = song.genre.trim().lowercase()
        if (genreKey.isNotBlank()) {
            score += (taste.genreScores[genreKey] ?: 0).coerceAtMost(18)
        }
        if (song.albumId.isNotBlank()) {
            if (song.albumId in signals.savedAlbumIds) score += 16
            score += (taste.albumScores[song.albumId] ?: 0).coerceAtMost(14)
        }
        if (song.id in signals.favoriteSongIds) score += 10
        val weeklyPlays = signals.weeklySongPlayCounts[song.id] ?: 0
        if (weeklyPlays > 0) score += weeklyPlays.coerceAtMost(8) * 2
        if (song.id in taste.recentRankBySongId) score += 5
        return score
    }

    private fun scoreAlbum(
        album: Album,
        songById: Map<String, Song>,
        taste: TasteProfile,
        signals: HomePersonalizationSignals
    ): Int {
        if (!signals.hasSignals) return 0
        var score = 0
        if (album.id in signals.savedAlbumIds) score += 28
        if (album.artistId in signals.preferredArtistIds) score += 24
        score += (taste.artistScores[album.artistId] ?: 0).coerceAtMost(20)
        album.songIds.forEach { songId ->
            val song = songById[songId] ?: return@forEach
            val genreKey = song.genre.trim().lowercase()
            if (genreKey.isNotBlank()) {
                score += ((taste.genreScores[genreKey] ?: 0) / 2).coerceAtMost(8)
            }
            if (song.id in signals.favoriteSongIds) score += 6
        }
        return score
    }
}
