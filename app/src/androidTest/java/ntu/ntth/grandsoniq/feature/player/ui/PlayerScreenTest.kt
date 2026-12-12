package ntu.ntth.grandsoniq.feature.player.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.media.data.LyricLine
import ntu.ntth.grandsoniq.feature.player.service.RepeatMode
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiState
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun playerScreen_displaysSongInfoAndInvokesControls() {
        var playPauseClicked = false
        var nextClicked = false
        var favoriteClicked = false
        var lyricsClicked = false
        var menuClicked = false
        var sleepTimerClicked = false
        var queueClicked = false
        var collapseClicked = false
        var outputDeviceClicked = false

        val state = PlayerUiState(
            currentSong = Song(
                id = "s1",
                title = "Chiều Hôm Ấy",
                artistId = "a1",
                artistName = "JayKii",
                duration = 240_000L
            ),
            queue = listOf(Song(id = "s1", title = "Chiều Hôm Ấy")),
            currentIndex = 0,
            isPlaying = true,
            isShuffle = false,
            repeatMode = RepeatMode.ALL,
            currentPositionMs = 60_000L,
            durationMs = 240_000L,
            progress = 0.25f,
            sourceTitle = "Top Hit Việt",
            audioQuality = AudioQuality.HIGH,
            isFavorite = true,
            lyrics = listOf(
                LyricLine(0L, "Lần đầu gặp gỡ dưới ánh chiều"),
                LyricLine(50_000L, "Câu ca còn đọng lại mãi")
            ),
            hasSyncedLyrics = true,
            activeLyricIndex = 1
        )

        composeRule.setContent {
            GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
                PlayerScreen(
                    state = state,
                    onCollapse = { collapseClicked = true },
                    onOpenMenu = { menuClicked = true },
                    onTogglePlayPause = { playPauseClicked = true },
                    onSeekTo = {},
                    onSkipNext = { nextClicked = true },
                    onSkipPrevious = {},
                    onToggleShuffle = {},
                    onCycleRepeatMode = {},
                    onToggleFavorite = { favoriteClicked = true },
                    onOpenLyrics = { lyricsClicked = true },
                    onOpenSleepTimer = { sleepTimerClicked = true },
                    onOpenQueue = { queueClicked = true },
                    onOpenOutputDevice = { outputDeviceClicked = true },
                    onArtistClick = {}
                )
            }
        }

        composeRule.onNodeWithTag("player_header_title").assertIsDisplayed().assertTextEquals("Chiều Hôm Ấy")
        composeRule.onNodeWithTag("player_song_title").assertIsDisplayed().assertTextEquals("Chiều Hôm Ấy")
        composeRule.onNodeWithText("Top Hit Việt").assertDoesNotExist()
        composeRule.onNodeWithTag("player_artist_line").assertTextEquals("JayKii")
        composeRule.onNodeWithText("1:00").assertIsDisplayed()
        composeRule.onNodeWithText("4:00").assertIsDisplayed()
        composeRule.onNodeWithTag("player_lyrics_card").performScrollTo()
        composeRule.onNodeWithText("Câu ca còn đọng lại mãi").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Tham gia thực hiện").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("player_play_pause_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_next_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_favorite_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_lyrics_card").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_menu_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_sleep_timer_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_queue_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_output_device_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_collapse_button").performScrollTo().performClick()

        assertTrue(playPauseClicked)
        assertTrue(nextClicked)
        assertTrue(favoriteClicked)
        assertTrue(lyricsClicked)
        assertTrue(menuClicked)
        assertTrue(sleepTimerClicked)
        assertTrue(queueClicked)
        assertTrue(outputDeviceClicked)
        assertTrue(collapseClicked)
    }

    @Test
    fun playerScreen_showsEmptyMessageAndErrorDismiss() {
        var dismissed = false
        val state = PlayerUiState(
            currentSong = null,
            errorMessage = "Không thể phát bài hát này"
        )

        composeRule.setContent {
            GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
                PlayerScreen(
                    state = state,
                    onCollapse = {},
                    onOpenMenu = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onToggleShuffle = {},
                    onCycleRepeatMode = {},
                    onToggleFavorite = {},
                    onOpenLyrics = {},
                    onOpenSleepTimer = {},
                    onOpenQueue = {},
                    onArtistClick = {},
                    onDismissError = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Không thể phát bài hát này").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Chưa có bài hát nào đang phát").assertIsDisplayed()
        assertTrue(dismissed)
    }
}
