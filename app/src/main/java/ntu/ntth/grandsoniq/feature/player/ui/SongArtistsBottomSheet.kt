package ntu.ntth.grandsoniq.feature.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

/**
 * BottomSheet hiển thị toàn bộ nghệ sĩ tham gia bài hát đang phát,
 * hỗ trợ Follow/Following và điều hướng tới [ArtistDetailScreen].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongArtistsBottomSheet(
    song: Song,
    artists: List<Artist>,
    isLoading: Boolean,
    followingArtistIds: Set<String>,
    onSelectArtist: (String) -> Unit,
    onToggleFollow: (Artist) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
                .testTag("song_artists_sheet")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                GrandSoniqArtwork(
                    url = song.coverUrl,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(8.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.song_artists_sheet_title),
                        color = GrandSoniqTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = song.title.ifBlank { stringResource(R.string.song_artists_fallback_title) },
                        color = GrandSoniqTextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    color = GrandSoniqAccent,
                    trackColor = GrandSoniqElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            } else {
                HorizontalDivider(color = GrandSoniqDivider)
            }

            if (artists.isEmpty() && !isLoading) {
                Text(
                    text = stringResource(R.string.song_artists_empty),
                    color = GrandSoniqTextMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    itemsIndexed(
                        items = artists,
                        key = { index, artist -> "${artist.id}_${artist.name}_$index" }
                    ) { _, artist ->
                        val canNavigate = artist.id.isNotBlank()
                        val isFollowing = canNavigate && artist.id in followingArtistIds
                        SongArtistSheetRow(
                            artist = artist,
                            canNavigate = canNavigate,
                            isFollowing = isFollowing,
                            onClick = {
                                if (canNavigate) {
                                    onSelectArtist(artist.id)
                                }
                            },
                            onToggleFollow = { onToggleFollow(artist) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SongArtistSheetRow(
    artist: Artist,
    canNavigate: Boolean,
    isFollowing: Boolean,
    onClick: () -> Unit,
    onToggleFollow: () -> Unit
) {
    val context = LocalContext.current
    val displayName = artist.name.ifBlank { stringResource(R.string.common_artist) }
    val subtitle = when {
        !canNavigate -> stringResource(R.string.song_artists_unlinked)
        artist.followerCount > 0L -> stringResource(
            R.string.artist_followers_count,
            DateTimeUtils.formatFollowerCount(context, artist.followerCount)
        )
        else -> stringResource(R.string.song_artists_view_page)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canNavigate) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("song_artist_row_${artist.id.ifBlank { displayName }}")
    ) {
        GrandSoniqArtwork(
            url = artist.avatarUrl,
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            fallbackIcon = Icons.Rounded.Person,
            iconSizeFraction = 0.5f
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = displayName,
                    color = GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (artist.isVerified) {
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = stringResource(R.string.album_verified_artist_desc),
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = GrandSoniqTextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (canNavigate) {
            Spacer(modifier = Modifier.width(10.dp))
            OutlinedButton(
                onClick = onToggleFollow,
                shape = RoundedCornerShape(50),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isFollowing) GrandSoniqAccent else GrandSoniqDivider
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isFollowing) GrandSoniqElevated else Color.Transparent,
                    contentColor = if (isFollowing) GrandSoniqAccent else GrandSoniqTextPrimary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(
                    imageVector = if (isFollowing) Icons.Filled.Check else Icons.Outlined.PersonAdd,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(
                        if (isFollowing) R.string.now_playing_following else R.string.now_playing_follow
                    ),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
