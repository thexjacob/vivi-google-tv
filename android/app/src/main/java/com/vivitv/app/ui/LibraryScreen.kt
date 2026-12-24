package com.vivitv.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vivitv.app.ViviUiState
import com.vivitv.app.ui.theme.ViviCardShape
import com.vivitv.app.ui.theme.ViviColors
import com.vivitv.app.ui.theme.ViviFocusBorder
import com.vivitv.app.ui.theme.ViviSubtleBorder
import com.vivitv.core.MediaItem
import com.vivitv.core.MediaType

@Composable
fun LibraryScreen(
    uiState: ViviUiState,
    contentFocusRequester: FocusRequester,
    railFocusRequester: FocusRequester,
    onFilterChange: (MediaType?) -> Unit,
    onPlayItem: (List<MediaItem>, Int) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDrives: () -> Unit
) {
    val rows = remember(uiState.mediaItems) { uiState.mediaItems.chunked(3) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Header + Filter Chips
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Library", color = ViviColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${uiState.mediaItems.size} items • Hold OK on any item to add to playlist",
                        color = ViviColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        label = "🔍 Search",
                        selected = false,
                        modifier = Modifier
                            .focusRequester(contentFocusRequester)
                            .focusProperties { left = railFocusRequester },
                        onClick = onOpenSearch
                    )
                    FilterChip(
                        label = "All",
                        selected = uiState.mediaFilter == null,
                        onClick = { onFilterChange(null) }
                    )
                    FilterChip(
                        label = "Video",
                        selected = uiState.mediaFilter == MediaType.VIDEO,
                        onClick = { onFilterChange(MediaType.VIDEO) }
                    )
                    FilterChip(
                        label = "Audio",
                        selected = uiState.mediaFilter == MediaType.AUDIO,
                        onClick = { onFilterChange(MediaType.AUDIO) }
                    )
                }
            }
        }

        // Empty state when no drive has been added yet
        if (uiState.mediaItems.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ViviCardShape)
                        .background(ViviColors.CardSurface)
                        .border(ViviSubtleBorder, ViviCardShape)
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("No media indexed yet", color = ViviColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Connect your external USB drive in Drives & NAS to scan your movies, shows, and music into Vivi TV.",
                        color = ViviColors.TextSecondary,
                        fontSize = 14.sp
                    )
                    TvActionButton(
                        label = "Go to Drives & NAS →",
                        primary = true,
                        modifier = Modifier.focusProperties { left = railFocusRequester },
                        onClick = onOpenDrives
                    )
                }
            }
        }

        // Continue Watching Row
        if (uiState.continueWatching.isNotEmpty() && uiState.mediaFilter == null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "CONTINUE WATCHING",
                        color = ViviColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(
                            items = uiState.continueWatching,
                            key = { _, item -> "cw_${item.id}" }
                        ) { idx, item ->
                            MediaCard(
                                item = item,
                                modifier = Modifier
                                    .width(260.dp)
                                    .then(if (idx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier),
                                onPlay = { onPlayItem(uiState.continueWatching, idx) },
                                onAddToPlaylist = { onAddToPlaylist(item) }
                            )
                        }
                    }
                }
            }
        }

        // All Media Rows (3 columns per row for crisp 2D D-pad navigation)
        if (uiState.mediaItems.isNotEmpty()) {
            item {
                Text(
                    "ALL MEDIA",
                    color = ViviColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
            }
            itemsIndexed(
                items = rows,
                key = { _, rowItems -> rowItems.first().id }
            ) { rowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    rowItems.forEachIndexed { colIdx, item ->
                        val flatIndex = rowIdx * 3 + colIdx
                        MediaCard(
                            item = item,
                            modifier = Modifier
                                .weight(1f)
                                .then(if (colIdx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier),
                            onPlay = { onPlayItem(uiState.mediaItems, flatIndex) },
                            onAddToPlaylist = { onAddToPlaylist(item) }
                        )
                    }
                    repeat(3 - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun MediaCard(
    item: MediaItem,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    var cardFocused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .alpha(if (item.isAvailable) 1f else 0.55f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (cardFocused) ViviColors.CardSurface else Color.Transparent)
            .then(if (cardFocused) Modifier.border(ViviFocusBorder, RoundedCornerShape(14.dp)) else Modifier)
            .onFocusChanged { cardFocused = it.isFocused }
            .focusable()
            .tvClickable(
                onClick = onPlay,
                onLongClick = onAddToPlaylist
            )
            .padding(if (cardFocused) 6.dp else 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .clip(RoundedCornerShape(10.dp))
        ) {
            MediaThumbnail(
                filePath = item.uri,
                sizeBytes = item.sizeBytes,
                mediaType = item.mediaType,
                modifier = Modifier.fillMaxSize()
            )
            if (!item.isAvailable) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ViviColors.OfflineRed)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("OFFLINE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (item.positionMs > 0 && item.durationMs > 0) {
                val pct = (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = ViviColors.Orange,
                    trackColor = Color(0x66FFFFFF)
                )
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.title,
                color = ViviColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(
                    formatSize(item.sizeBytes).takeIf { it.isNotBlank() },
                    item.videoCodec
                ).joinToString(" • ").ifBlank { item.folderPath },
                color = ViviColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun FilterChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        selected -> ViviColors.Orange
        focused -> ViviColors.CardFocused
        else -> ViviColors.CardSurface
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(if (focused) ViviFocusBorder else ViviSubtleBorder, RoundedCornerShape(999.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun TvActionButton(
    label: String,
    primary: Boolean = false,
    outlinedOrange: Boolean = false,
    danger: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        danger && focused -> ViviColors.OfflineRed
        primary -> ViviColors.Orange
        outlinedOrange -> ViviColors.OrangePillBg
        focused -> ViviColors.CardFocused
        else -> ViviColors.PillSurface
    }
    val border = when {
        focused -> ViviFocusBorder
        outlinedOrange -> androidx.compose.foundation.BorderStroke(1.5.dp, ViviColors.Orange)
        else -> ViviSubtleBorder
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(border, RoundedCornerShape(999.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 9.dp)
    ) {
        Text(
            text = label,
            color = if (outlinedOrange && !focused) ViviColors.Orange else Color.White,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return "%.1f GB".format(gb)
    val mb = bytes / (1024.0 * 1024.0)
    return "%.0f MB".format(mb)
}
