package ntu.ntth.grandsoniq.feature.discover.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.LocalDeviceSong
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.AssetSvgIcon
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.feature.discover.viewmodel.QuickEntityItem
import ntu.ntth.grandsoniq.feature.discover.viewmodel.SearchResultTab
import ntu.ntth.grandsoniq.feature.discover.viewmodel.SearchViewModel

private val Panel = Color(0xFF191E1B)
private val Tile = Color(0xFF242B26)
private val Border = Color(0xFF343D36)
private val Foreground = Color(0xFFF3F5EF)
private val Muted = Color(0xFFB2BBB4)
private val Accent = Color(0xFFD5F47A)

@Composable
internal fun SearchScreen(
    viewModel: SearchViewModel,
    onBack: () -> Unit,
    onSongClick: (Song) -> Unit = {},
    onArtistClick: (Artist) -> Unit = {},
    onAlbumClick: (Album) -> Unit = {},
    onPlaylistClick: (Playlist) -> Unit = {},
    onLocalSongClick: (LocalDeviceSong) -> Unit = {}
) {
    val state = viewModel.uiState
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(16.dp)
    val searchVoice = rememberVoiceSearchController(
        onFinalResult = { recognizedText ->
            focusManager.clearFocus()
            viewModel.onQueryChange(recognizedText, openAllImmediately = true)
            viewModel.saveRecentSearch(recognizedText)
        }
    )


    BackHandler(enabled = state.showAllResults) {
        viewModel.backToSuggestions()
    }

    LaunchedEffect(Unit) {
        if (state.query.isBlank()) focusRequester.requestFocus()
    }

    Column(Modifier.fillMaxSize()) {
        // 1. Thanh tìm kiếm trên cùng
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = {
                if (state.showAllResults) viewModel.backToSuggestions() else onBack()
            }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.discover_back),
                    tint = Foreground
                )
            }

            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp)
                    .background(Panel, shape)
                    .border(1.dp, Border, shape)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AssetSvgIcon("discover/search.svg", 20.dp)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.discover_search_hint),
                            color = Muted,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = { viewModel.onQueryChange(it, openAllImmediately = false) },
                        singleLine = true,
                        textStyle = TextStyle(color = Foreground, fontSize = 15.sp),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focusManager.clearFocus()
                            viewModel.openAllResults(SearchResultTab.ALL)
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }
                if (state.query.isNotEmpty()) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = Muted,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { viewModel.onQueryChange("") }
                    )
                }
            }

            Box(
                Modifier
                    .size(50.dp)
                    .clip(shape)
                    .background(Tile, shape)
                    .border(1.dp, Border, shape)
                    .clickable { searchVoice.start() },
                contentAlignment = Alignment.Center
            ) {
                AssetSvgIcon(
                    "discover/recognize.svg",
                    22.dp,
                    stringResource(R.string.discover_recognize)
                )
            }
        }

        // 2. Hàng Menu Tabs sát thanh tìm kiếm (Tất cả, Trên máy bạn, Bài hát, Nghệ sĩ, Album, Playlist)
        if (state.showAllResults && state.query.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchResultTab.entries.forEach { tab ->
                    val isSelected = state.selectedTab == tab
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isSelected) Accent else Tile)
                            .border(1.dp, if (isSelected) Accent else Border, RoundedCornerShape(20.dp))
                            .clickable { viewModel.selectTab(tab) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(tab.labelRes),
                            color = if (isSelected) Color(0xFF101311) else Foreground,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // 3. Nội dung chính
        when {
            // TRẠNG THÁI A: Chưa nhập từ khóa -> Tìm kiếm gần đây + nút xóa
            state.query.isBlank() -> {
                if (state.recentSearches.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                        Text(
                            text = stringResource(R.string.search_recent_empty),
                            color = Muted,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.search_recent_title),
                                    color = Foreground,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.search_clear_all),
                                    color = Muted,
                                    fontSize = 13.sp,
                                    modifier = Modifier.clickable { viewModel.clearAllRecentSearches() }
                                )
                            }
                        }
                        items(state.recentSearches) { keyword ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusManager.clearFocus()
                                        viewModel.onQueryChange(keyword, openAllImmediately = true)
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, tint = Muted, modifier = Modifier.size(20.dp))
                                Text(
                                    text = keyword,
                                    color = Foreground,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.removeRecentSearch(keyword) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.search_remove_item_desc),
                                        tint = Muted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            state.isLoading -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = Accent)
            }
            state.errorMessage != null -> Column(Modifier.padding(20.dp)) {
                Text(text = state.errorMessage, color = Muted, fontSize = 14.sp)
                TextButton(onClick = viewModel::retry) {
                    Text(text = stringResource(R.string.discover_retry), color = Accent)
                }
            }
            // TRẠNG THÁI B: Gợi ý khi đang gõ (3 dòng chữ + 3 dòng chủ thể + Xem tất cả)
            !state.showAllResults -> {
                if (state.isEmptyResult) {
                    EmptyTabMessage(message = stringResource(R.string.search_no_results, state.query))
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.suggestionTexts) { text ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusManager.clearFocus()
                                        viewModel.onQueryChange(text, openAllImmediately = true)
                                        viewModel.saveRecentSearch(text)
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, tint = Muted, modifier = Modifier.size(20.dp))
                                Text(
                                    text = text,
                                    color = Foreground,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (state.suggestionTexts.isNotEmpty() && state.quickEntities.isNotEmpty()) {
                            item {
                                HorizontalDivider(
                                    color = Border.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }
                        items(state.quickEntities) { entity ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.saveRecentSearch(entity.title)
                                        when (entity) {
                                            is QuickEntityItem.SongItem -> onSongClick(entity.song)
                                            is QuickEntityItem.ArtistItem -> onArtistClick(entity.artist)
                                            is QuickEntityItem.AlbumItem -> onAlbumClick(entity.album)
                                            is QuickEntityItem.PlaylistItem -> onPlaylistClick(entity.playlist)
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Artwork(
                                    url = entity.imageUrl,
                                    modifier = Modifier.size(48.dp),
                                    shape = if (entity is QuickEntityItem.ArtistItem) CircleShape else RoundedCornerShape(8.dp)
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = entity.title,
                                        color = Foreground,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val entitySubtitle = when (entity) {
                                        is QuickEntityItem.SongItem ->
                                            stringResource(R.string.search_subtitle_song, entity.secondaryText)
                                        is QuickEntityItem.ArtistItem ->
                                            stringResource(R.string.common_artist)
                                        is QuickEntityItem.AlbumItem ->
                                            stringResource(R.string.search_subtitle_album, entity.secondaryText)
                                        is QuickEntityItem.PlaylistItem -> if (entity.secondaryText.isNotBlank()) {
                                            stringResource(R.string.search_subtitle_playlist, entity.secondaryText)
                                        } else {
                                            stringResource(R.string.home_playlist_fallback)
                                        }
                                    }
                                    Text(
                                        text = entitySubtitle,
                                        color = Muted,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        item {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusManager.clearFocus()
                                        viewModel.openAllResults(SearchResultTab.ALL)
                                    }
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.search_see_all_results),
                                    color = Accent,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
            // TRẠNG THÁI C: Trang danh sách đầy đủ theo từng Tab Menu
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (state.selectedTab) {
                        // TAB TẤT CẢ: Hiển thị đầy đủ các mục như Figma
                        SearchResultTab.ALL -> {
                            if (state.isEmptyResult) {
                                item {
                                    EmptyTabMessage(
                                        message = stringResource(R.string.search_no_results, state.query)
                                    )
                                }
                            } else {
                                // 1. Kết quả phù hợp nhất
                                state.topResult?.let { top ->
                                    item {
                                        SectionTitle(stringResource(R.string.search_top_result))
                                        Spacer(Modifier.height(10.dp))
                                        TopResultCard(
                                            item = top,
                                            onClick = {
                                                when (top) {
                                                    is QuickEntityItem.SongItem -> onSongClick(top.song)
                                                    is QuickEntityItem.ArtistItem -> onArtistClick(top.artist)
                                                    is QuickEntityItem.AlbumItem -> onAlbumClick(top.album)
                                                    is QuickEntityItem.PlaylistItem -> onPlaylistClick(top.playlist)
                                                }
                                            }
                                        )
                                    }
                                }
                                // 2. Bài hát
                                if (state.titleMatchedSongs.isNotEmpty()) {
                                    item { SectionTitle(stringResource(R.string.search_tab_songs)) }
                                    items(state.titleMatchedSongs.take(4)) { song ->
                                        SearchSongItemRow(song = song, onClick = { onSongClick(song) })
                                    }
                                }
                                // 3. Khớp trong lời bài hát
                                if (state.lyricsMatchedSongs.isNotEmpty()) {
                                    item { SectionTitle(stringResource(R.string.search_lyrics_matches)) }
                                    items(state.lyricsMatchedSongs.take(3)) { song ->
                                        val snippet = state.matchedLyricsSnippets[song.id].orEmpty()
                                        LyricsMatchCard(
                                            song = song,
                                            snippet = snippet,
                                            query = state.query,
                                            onClick = { onSongClick(song) }
                                        )
                                    }
                                }
                                // 4. Nghệ sĩ
                                if (state.artists.isNotEmpty()) {
                                    item { SectionTitle(stringResource(R.string.search_tab_artists)) }
                                    items(state.artists.take(3)) { artist ->
                                        SearchArtistRow(artist = artist, onClick = { onArtistClick(artist) })
                                    }
                                }
                                // 5. Album
                                if (state.albums.isNotEmpty()) {
                                    item { SectionTitle(stringResource(R.string.search_tab_albums)) }
                                    items(state.albums.take(3)) { album ->
                                        SearchAlbumRow(album = album, onClick = { onAlbumClick(album) })
                                    }
                                }
                                // 6. Playlist
                                if (state.playlists.isNotEmpty()) {
                                    item { SectionTitle(stringResource(R.string.search_tab_playlists)) }
                                    items(state.playlists.take(3)) { playlist ->
                                        SearchPlaylistRow(playlist = playlist, onClick = { onPlaylistClick(playlist) })
                                    }
                                }
                            }
                        }
                        SearchResultTab.LOCAL -> {
                            if (state.localSongs.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        message = stringResource(R.string.search_no_local_matches, state.query)
                                    )
                                }
                            } else {
                                items(state.localSongs) { localSong ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { onLocalSongClick(localSong) }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Artwork("", Modifier.size(52.dp), RoundedCornerShape(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = localSong.title,
                                                color = Foreground,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = localSong.artistName.ifBlank {
                                                    stringResource(R.string.search_unknown_artist)
                                                },
                                                color = Muted,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        SearchResultTab.SONGS -> {
                            if (state.songs.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        message = stringResource(R.string.search_no_songs, state.query)
                                    )
                                }
                            } else {
                                items(state.songs) { song ->
                                    SearchSongItemRow(song = song, onClick = { onSongClick(song) })
                                }
                            }
                        }
                        SearchResultTab.ARTISTS -> {
                            if (state.artists.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        message = stringResource(R.string.search_no_artists, state.query)
                                    )
                                }
                            } else {
                                items(state.artists) { artist ->
                                    SearchArtistRow(artist = artist, onClick = { onArtistClick(artist) })
                                }
                            }
                        }
                        SearchResultTab.ALBUMS -> {
                            if (state.albums.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        message = stringResource(R.string.search_no_albums, state.query)
                                    )
                                }
                            } else {
                                items(state.albums) { album ->
                                    SearchAlbumRow(album = album, onClick = { onAlbumClick(album) })
                                }
                            }
                        }
                        SearchResultTab.PLAYLISTS -> {
                            if (state.playlists.isEmpty()) {
                                item {
                                    EmptyTabMessage(
                                        message = stringResource(R.string.search_no_playlists, state.query)
                                    )
                                }
                            } else {
                                items(state.playlists) { playlist ->
                                    SearchPlaylistRow(playlist = playlist, onClick = { onPlaylistClick(playlist) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    searchVoice.content()
}
@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        color = Foreground,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold
    )
}
@Composable
private fun TopResultCard(item: QuickEntityItem, onClick: () -> Unit) {
    val song = (item as? QuickEntityItem.SongItem)?.song
    val availability = song?.let { songPlaybackAvailability(it) } ?: SongPlaybackAvailability.AVAILABLE
    val effectiveClick = song?.let { songPlaybackAvailabilityClick(it) { onClick() } } ?: onClick
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Panel)
            .border(1.dp, Border, RoundedCornerShape(16.dp))
            .clickable(onClick = effectiveClick)
            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Artwork(
            url = item.imageUrl,
            modifier = Modifier.size(72.dp),
            shape = if (item is QuickEntityItem.ArtistItem) CircleShape else RoundedCornerShape(10.dp)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = when (item) {
                    is QuickEntityItem.SongItem -> stringResource(R.string.search_badge_song)
                    is QuickEntityItem.ArtistItem -> stringResource(R.string.common_artist)
                    is QuickEntityItem.AlbumItem -> stringResource(R.string.home_album_fallback)
                    is QuickEntityItem.PlaylistItem -> stringResource(R.string.home_playlist_fallback)
                },
                color = Muted,
                fontSize = 12.sp
            )
            Text(
                text = item.title,
                color = Foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item !is QuickEntityItem.ArtistItem && item.secondaryText.isNotBlank()) {
                Text(
                    text = item.secondaryText,
                    color = Muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Accent),
            contentAlignment = Alignment.Center
        ) {
            if (availability == SongPlaybackAvailability.AVAILABLE) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.common_play),
                    tint = Color(0xFF101311),
                    modifier = Modifier.size(26.dp)
                )
            } else {
                SongPlaybackStatusIcon(availability)
            }
        }
    }
}
@Composable
private fun LyricsMatchCard(
    song: Song,
    snippet: String,
    query: String,
    onClick: () -> Unit
) {
    val availability = songPlaybackAvailability(song)
    val playClick = songPlaybackAvailabilityClick(song, onPlay = onClick)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Panel)
            .border(1.dp, Border, RoundedCornerShape(14.dp))
            .clickable(onClick = playClick)
            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Artwork(song.coverUrl, Modifier.size(44.dp), RoundedCornerShape(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = song.title.ifBlank { song.id },
                    color = Foreground,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artistName,
                    color = Muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SongPlaybackStatusIcon(availability)
        }
        if (snippet.isNotBlank()) {
            val annotatedSnippet = remember(snippet, query) {
                buildHighlightedLyricText(snippet = snippet, query = query)
            }
            Text(
                text = annotatedSnippet,
                color = Muted,
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun buildHighlightedLyricText(snippet: String, query: String) = buildAnnotatedString {
    append("'...")
    val cleanQuery = query.trim()
    if (cleanQuery.isEmpty()) {
        append(snippet)
        append("...'")
        return@buildAnnotatedString
    }

    // Tìm vị trí khớp từ khóa (không phân biệt hoa thường)
    val startIndex = snippet.indexOf(cleanQuery, ignoreCase = true)
    if (startIndex >= 0) {
        val endIndex = startIndex + cleanQuery.length
        append(snippet.substring(0, startIndex))
        withStyle(SpanStyle(color = Accent, fontWeight = FontWeight.Bold)) {
            append(snippet.substring(startIndex, endIndex))
        }
        append(snippet.substring(endIndex))
    } else {
        // Trường hợp người dùng gõ không dấu (vd: "sau con mua") khớp với lời có dấu ("sau cơn mưa")
        val normalizedQuery = normalizeForHighlight(cleanQuery)
        val normChars = mutableListOf<Char>()
        val origIndices = mutableListOf<Int>()

        for (i in snippet.indices) {
            val normPart = normalizeForHighlight(snippet[i].toString())
            for (ch in normPart) {
                normChars.add(ch)
                origIndices.add(i)
            }
        }
        val normalizedSnippet = normChars.joinToString("")
        val normStart = normalizedSnippet.indexOf(normalizedQuery)

        if (normStart >= 0 && normalizedQuery.isNotEmpty()) {
            val origStart = origIndices[normStart]
            val origEnd = origIndices[normStart + normalizedQuery.length - 1] + 1
            append(snippet.substring(0, origStart))
            withStyle(SpanStyle(color = Accent, fontWeight = FontWeight.Bold)) {
                append(snippet.substring(origStart, origEnd))
            }
            append(snippet.substring(origEnd))
        } else {
            append(snippet)
        }
    }
    append("...'")
}

private fun normalizeForHighlight(input: String): String {
    val temp = java.text.Normalizer.normalize(input.lowercase(), java.text.Normalizer.Form.NFD)
    return temp.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").replace("đ", "d")
}

@Composable
private fun SearchArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Artwork(artist.avatarUrl, Modifier.size(52.dp), CircleShape)
        Column(Modifier.weight(1f)) {
            Text(
                text = artist.name,
                color = Foreground,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = stringResource(R.string.common_artist), color = Muted, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Muted)
    }
}
@Composable
private fun SearchAlbumRow(album: Album, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Artwork(album.coverUrl, Modifier.size(52.dp), RoundedCornerShape(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = album.title,
                color = Foreground,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = album.artistName,
                color = Muted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Muted)
    }
}
@Composable
private fun SearchPlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Artwork(playlist.coverUrl, Modifier.size(52.dp), RoundedCornerShape(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = Foreground,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (playlist.ownerName.isNotBlank()) {
                    stringResource(R.string.search_subtitle_playlist, playlist.ownerName)
                } else {
                    stringResource(R.string.home_playlist_fallback)
                },
                color = Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Muted)
    }
}
@Composable
private fun EmptyTabMessage(message: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), Alignment.Center) {
        Text(text = message, color = Muted, fontSize = 14.sp)
    }
}
@Composable
private fun SearchSongItemRow(song: Song, onClick: () -> Unit) {
    val availability = songPlaybackAvailability(song)
    val playClick = songPlaybackAvailabilityClick(song, onPlay = onClick)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = playClick)
            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(song.coverUrl, Modifier.size(52.dp), RoundedCornerShape(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title.ifBlank { song.id },
                color = Foreground,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (song.artistName.isNotBlank()) {
                Text(
                    text = song.artistName,
                    color = Muted,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        SongPlaybackStatusIcon(availability)
    }
}
