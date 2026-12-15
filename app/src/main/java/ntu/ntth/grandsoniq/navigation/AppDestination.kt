package ntu.ntth.grandsoniq.navigation

import android.net.Uri
import ntu.ntth.grandsoniq.feature.auth.data.PaymentOrigin

sealed class AppDestination(val route: String) {
    data object Home : AppDestination("home")
    data object Discover : AppDestination("discover")
    data object Library : AppDestination("library")
    data object Friends : AppDestination("friends")

    data object PlaylistDetail : AppDestination("playlist/{playlistId}?collab={collab}") {
        fun createRoute(playlistId: String, isCollabInvite: Boolean = false): String =
            "playlist/${Uri.encode(playlistId)}?collab=$isCollabInvite"
    }

    data object AlbumDetail : AppDestination("album/{albumId}") {
        fun createRoute(albumId: String): String = "album/${Uri.encode(albumId)}"
    }

    data object ArtistDetail : AppDestination("artist/{artistId}") {
        fun createRoute(artistId: String): String = "artist/${Uri.encode(artistId)}"
    }

    data object Premium : AppDestination("premium")
    data object PremiumManagement : AppDestination("premium_management")
    data object Player : AppDestination("player")
    data object Lyrics : AppDestination("lyrics")
    data object Auth : AppDestination("auth")
    data object Profile : AppDestination("profile")

    data object UserProfile : AppDestination("user-profile/{uid}") {
        fun createRoute(uid: String): String = "user-profile/${Uri.encode(uid)}"
    }

    data object FollowLists : AppDestination("follow-lists/{uid}/{followers}?name={name}") {
        fun createRoute(uid: String, name: String, followers: Boolean): String =
            "follow-lists/${Uri.encode(uid)}/$followers?name=${Uri.encode(name)}"
    }
    data object Settings : AppDestination("settings")
    data object PersonalData : AppDestination("personal_data")
    data object Offline : AppDestination("offline")
    data object MusicDna : AppDestination("music_dna")
    data object Notifications : AppDestination("notifications")
}

internal fun PaymentOrigin.destinationForPayment(): AppDestination = when (this) {
    PaymentOrigin.UPGRADE -> AppDestination.Premium
    PaymentOrigin.MANAGEMENT -> AppDestination.PremiumManagement
}
