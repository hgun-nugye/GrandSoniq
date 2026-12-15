package ntu.ntth.grandsoniq.core.model

enum class ProfilePrivacySection(val field: String) {
    PLAYLISTS("show_playlists"),
    ARTISTS("show_recent_artists"),
    SONGS("show_recent_songs"),
    FOLLOWING("show_follow_lists")
}

data class ProfilePrivacy(
    val showPlaylists: Boolean = true,
    val showRecentArtists: Boolean = true,
    val showRecentSongs: Boolean = true,
    val showFollowLists: Boolean = true
) {
    fun with(section: ProfilePrivacySection, visible: Boolean): ProfilePrivacy = when (section) {
        ProfilePrivacySection.PLAYLISTS -> copy(showPlaylists = visible)
        ProfilePrivacySection.ARTISTS -> copy(showRecentArtists = visible)
        ProfilePrivacySection.SONGS -> copy(showRecentSongs = visible)
        ProfilePrivacySection.FOLLOWING -> copy(showFollowLists = visible)
    }

    companion object {
        fun from(data: Map<String, Any?>?): ProfilePrivacy {
            fun visible(section: ProfilePrivacySection) = data?.get(section.field) as? Boolean ?: true
            return ProfilePrivacy(
                showPlaylists = visible(ProfilePrivacySection.PLAYLISTS),
                showRecentArtists = visible(ProfilePrivacySection.ARTISTS),
                showRecentSongs = visible(ProfilePrivacySection.SONGS),
                showFollowLists = visible(ProfilePrivacySection.FOLLOWING)
            )
        }
    }
}

data class ProfileVisibility(
    val playlists: Boolean,
    val recentArtists: Boolean,
    val recentSongs: Boolean,
    val followLists: Boolean
) {
    val recent: Boolean get() = recentArtists || recentSongs

    companion object {
        fun from(privacy: ProfilePrivacy?, isOwner: Boolean) = ProfileVisibility(
            playlists = privacy?.showPlaylists == true,
            recentArtists = privacy?.showRecentArtists == true,
            recentSongs = privacy?.showRecentSongs == true,
            followLists = isOwner || privacy?.showFollowLists == true
        )
    }
}
