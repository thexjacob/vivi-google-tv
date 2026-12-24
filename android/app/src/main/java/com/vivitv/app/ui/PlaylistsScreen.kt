package com.vivitv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import com.vivitv.core.PinnedFolder
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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

@Composable
fun PlaylistsScreen(
    uiState: ViviUiState,
    contentFocusRequester: FocusRequester,
    railFocusRequester: FocusRequester,
    onSelectPlaylist: (String) -> Unit,
    onOpenPinnedFolder: (PinnedFolder) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlayQueue: (List<MediaItem>, Int) -> Unit,
    onMoveItem: (playlistId: String, fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveItem: (playlistId: String, mediaId: String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Playlists", color = ViviColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Stored in Rust SQLite • Preserved across USB unplug/replug", color = ViviColors.TextSecondary, fontSize = 13.sp)
            }
            TvActionButton(
                label = "+ New Playlist",
                primary = true,
                modifier = if (uiState.playlists.isEmpty()) {
                    Modifier.focusRequester(contentFocusRequester).focusProperties { left = railFocusRequester }
                } else Modifier,
                onClick = onCreatePlaylistClick
            )
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Left Playlist List (leftmost column -> D-pad Left jumps back to Nav Rail!)
            LazyColumn(
                modifier = Modifier.width(240.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(uiState.playlists) { idx, pl ->
                    var focused by remember { mutableStateOf(false) }
                    val selected = pl.id == uiState.selectedPlaylist?.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(contentFocusRequester) else Modifier)
                            .focusProperties { left = railFocusRequester }
                            .clip(ViviCardShape)
                            .background(
                                when {
                                    focused -> ViviColors.CardFocused
                                    selected -> ViviColors.OrangeSoft
                                    else -> ViviColors.CardSurface
                                }
                            )
                            .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                            .onFocusChanged { focused = it.isFocused }
                            .focusable()
                            .clickable { onSelectPlaylist(pl.id) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = pl.name,
                            color = ViviColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text("${pl.itemCount}", color = ViviColors.TextSecondary, fontSize = 12.sp)
                    }
                }

                // Pinned Folders quick-access right below playlists
                if (uiState.pinnedFolders.isNotEmpty()) {
                    item {
                        Text(
                            "SAVED FOLDERS",
                            color = ViviColors.Orange,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                        )
                    }
                    itemsIndexed(uiState.pinnedFolders) { _, folder ->
                        var focused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusProperties { left = railFocusRequester }
                                .clip(ViviCardShape)
                                .background(if (focused) ViviColors.CardFocused else ViviColors.OrangeSoft)
                                .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .clickable { onOpenPinnedFolder(folder) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FolderVectorIcon(size = 16.dp, color = ViviColors.Orange)
                            Text(
                                text = folder.label,
                                color = ViviColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Right Playlist Detail
            val detail = uiState.selectedPlaylist
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(ViviCardShape)
                    .background(ViviColors.CardSurface)
                    .border(ViviSubtleBorder, ViviCardShape)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (detail == null) {
                    Text(
                        "Create a playlist to organize your movies, episodes, or music.",
                        color = ViviColors.TextSecondary,
                        fontSize = 14.sp
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(detail.name, color = ViviColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            Text("${detail.items.size} items", color = ViviColors.TextSecondary, fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (detail.items.isNotEmpty()) {
                                TvActionButton(
                                    label = "Play All",
                                    primary = true,
                                    onClick = { onPlayQueue(detail.items, 0) }
                                )
                            }
                            TvActionButton(
                                label = "Delete",
                                danger = true,
                                onClick = { onDeletePlaylist(detail.id) }
                            )
                        }
                    }

                    if (detail.items.isEmpty()) {
                        Text(
                            "Playlist is empty. Use '+ PL' on any item in Library or Folders.",
                            color = ViviColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(detail.items) { idx, item ->
                                var focused by remember { mutableStateOf(false) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(ViviCardShape)
                                        .background(if (focused) ViviColors.CardFocused else ViviColors.Background)
                                        .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .clickable { onPlayQueue(detail.items, idx) },
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${idx + 1}.", color = ViviColors.TextMuted, fontSize = 13.sp)
                                        MediaThumbnail(
                                            filePath = item.uri,
                                            sizeBytes = item.sizeBytes,
                                            mediaType = item.mediaType,
                                            modifier = Modifier
                                                .width(80.dp)
                                                .height(45.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                        )
                                        Column {
                                            Text(
                                                text = item.title,
                                                color = ViviColors.TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (item.isAvailable) item.folderPath else "Drive offline (preserved)",
                                                color = if (item.isAvailable) ViviColors.TextSecondary else ViviColors.OfflineRed,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (idx > 0) {
                                            TvActionButton(label = "↑", compact = true, onClick = { onMoveItem(detail.id, idx, idx - 1) })
                                        }
                                        if (idx < detail.items.lastIndex) {
                                            TvActionButton(label = "↓", compact = true, onClick = { onMoveItem(detail.id, idx, idx + 1) })
                                        }
                                        TvActionButton(label = "✕", compact = true, danger = true, onClick = { onRemoveItem(detail.id, item.id) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
