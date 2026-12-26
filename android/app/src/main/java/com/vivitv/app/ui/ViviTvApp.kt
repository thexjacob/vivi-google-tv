package com.vivitv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.vivitv.app.TvNavTab
import com.vivitv.app.ViviTvViewModel
import com.vivitv.app.player.PlayerScreen
import com.vivitv.app.ui.theme.ViviCardShape
import com.vivitv.app.ui.theme.ViviColors
import com.vivitv.app.ui.theme.ViviFocusBorder
import com.vivitv.app.ui.theme.ViviSubtleBorder

@Composable
fun ViviTvApp(
    viewModel: ViviTvViewModel,
    onRequestStoragePermission: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    // Full-screen libmpv player takes over when a session is active
    val activeSession = uiState.playbackSession
    if (activeSession != null) {
        PlayerScreen(
            session = activeSession,
            playlists = uiState.playlists,
            bookmarks = uiState.currentBookmarks,
            onPrev = { viewModel.stepQueue(-1) },
            onNext = { viewModel.stepQueue(1) },
            onSelectQueueIndex = { viewModel.jumpToQueueIndex(it) },
            onAddCurrentToPlaylist = { plId, mediaId -> viewModel.addItemToPlaylist(plId, mediaId) },
            onAddBookmark = { mediaId, posMs, label -> viewModel.addBookmark(mediaId, posMs, label) },
            onDeleteBookmark = { mediaId, bmId -> viewModel.deleteBookmark(mediaId, bmId) },
            onSaveProgress = { id, pos, dur, vc, ac ->
                viewModel.savePlaybackProgress(id, pos, dur, vc, ac)
            },
            onClose = { viewModel.closePlayer() }
        )
        return
    }

    // 2D spatial focus requesters:
    // Hitting D-pad RIGHT on any left rail item jumps directly to the right content pane;
    // Hitting D-pad LEFT on the leftmost item in the right pane jumps directly back to the rail.
    val railFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { railFocusRequester.requestFocus() }
    }

    Box(modifier = Modifier.fillMaxSize().background(ViviColors.Background)) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left Navigation Rail (matches middle screenshot: clean VIVI TV brand + rounded orange active pill)
            Column(
                modifier = Modifier
                    .width(210.dp)
                    .fillMaxHeight()
                    .focusGroup()
                    .background(ViviColors.RailSurface)
                    .padding(horizontal = 16.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    // Brand
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        ViviLogoIcon(size = 24.dp, color = ViviColors.Orange)
                        Text(
                            text = "VIVI TV",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }

                    // Top Nav Items (Search, Library, Folders, Playlists)
                    val topTabs = listOf(TvNavTab.SEARCH, TvNavTab.LIBRARY, TvNavTab.FOLDERS, TvNavTab.PLAYLISTS)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        topTabs.forEach { tab ->
                            val isActive = uiState.activeTab == tab
                            var isFocused by remember { mutableStateOf(false) }
                            val iconColor = when {
                                isActive || isFocused -> ViviColors.Orange
                                else -> ViviColors.TextSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (isActive) Modifier.focusRequester(railFocusRequester) else Modifier)
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                                        ) {
                                            runCatching { contentFocusRequester.requestFocus() }.isSuccess
                                        } else {
                                            false
                                        }
                                    }
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        when {
                                            isFocused -> ViviColors.OrangePillBg
                                            isActive -> ViviColors.OrangePillBg
                                            else -> Color.Transparent
                                        }
                                    )
                                    .then(if (isFocused) Modifier.border(ViviFocusBorder, RoundedCornerShape(999.dp)) else Modifier)
                                    .onFocusChanged { isFocused = it.isFocused }
                                    .focusable()
                                    .clickable { viewModel.selectTab(tab) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                when (tab) {
                                    TvNavTab.SEARCH -> SearchVectorIcon(18.dp, iconColor)
                                    TvNavTab.LIBRARY -> HomeVectorIcon(18.dp, iconColor)
                                    TvNavTab.FOLDERS -> FolderVectorIcon(18.dp, iconColor)
                                    TvNavTab.PLAYLISTS -> PlaylistVectorIcon(18.dp, iconColor)
                                    TvNavTab.SOURCES -> DriveVectorIcon(18.dp, iconColor)
                                }
                                Text(
                                    text = tab.label,
                                    color = if (isActive || isFocused) Color.White else ViviColors.TextSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = if (isActive || isFocused) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // Bottom Drives & NAS item (like Settings in middle screenshot) + online dot
                run {
                    val isActive = uiState.activeTab == TvNavTab.SOURCES
                    var isFocused by remember { mutableStateOf(false) }
                    val onlineCount = uiState.sources.count { it.isOnline }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isActive) Modifier.focusRequester(railFocusRequester) else Modifier)
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                                ) {
                                    runCatching { contentFocusRequester.requestFocus() }.isSuccess
                                } else false
                            }
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isActive || isFocused) ViviColors.OrangePillBg else Color.Transparent)
                            .then(if (isFocused) Modifier.border(ViviFocusBorder, RoundedCornerShape(999.dp)) else Modifier)
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .clickable { viewModel.selectTab(TvNavTab.SOURCES) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DriveVectorIcon(18.dp, if (isActive || isFocused) ViviColors.Orange else ViviColors.TextSecondary)
                        Text(
                            text = "Drives & NAS",
                            color = if (isActive || isFocused) Color.White else ViviColors.TextSecondary,
                            fontSize = 14.sp,
                            fontWeight = if (isActive || isFocused) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    when {
                                        uiState.availableUpdate != null -> ViviColors.Orange
                                        onlineCount > 0 -> ViviColors.OnlineGreen
                                        else -> ViviColors.TextMuted
                                    }
                                )
                        )
                    }
                }
            }
            // Subtle vertical divider between rail and content
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(ViviColors.BorderSubtle))

            // Right Content Panel
            Box(modifier = Modifier.weight(1f).fillMaxHeight().focusGroup()) {
                when (uiState.activeTab) {
                    TvNavTab.SEARCH -> SearchScreen(
                        uiState = uiState,
                        contentFocusRequester = contentFocusRequester,
                        railFocusRequester = railFocusRequester,
                        onQueryChange = { viewModel.updateSearchQuery(it) },
                        onPlayItem = { list, idx -> viewModel.startPlayback(list, idx) },
                        onAddToPlaylist = { viewModel.promptAddToPlaylist(it) }
                    )
                    TvNavTab.LIBRARY -> LibraryScreen(
                        uiState = uiState,
                        contentFocusRequester = contentFocusRequester,
                        railFocusRequester = railFocusRequester,
                        onFilterChange = { viewModel.setMediaFilter(it) },
                        onPlayItem = { list, idx -> viewModel.startPlayback(list, idx) },
                        onAddToPlaylist = { viewModel.promptAddToPlaylist(it) },
                        onOpenDrives = { viewModel.selectTab(TvNavTab.SOURCES) }
                    )
                    TvNavTab.FOLDERS -> FoldersScreen(
                        uiState = uiState,
                        contentFocusRequester = contentFocusRequester,
                        railFocusRequester = railFocusRequester,
                        onOpenDrive = { viewModel.openFsDrive(it) },
                        onOpenDirectory = { viewModel.openFsDirectory(it) },
                        onOpenPinnedFolder = { viewModel.openPinnedFolder(it) },
                        onTogglePinFolder = { viewModel.togglePinCurrentFolder() },
                        onSaveFolderAsPlaylist = { viewModel.saveCurrentFolderAsPlaylist() },
                        onNavigateUp = { viewModel.navigateFsUp() },
                        onPlayFile = { viewModel.playFsFile(it) },
                        onAddFileToPlaylist = { viewModel.promptAddFsFileToPlaylist(it) }
                    )
                    TvNavTab.PLAYLISTS -> PlaylistsScreen(
                        uiState = uiState,
                        contentFocusRequester = contentFocusRequester,
                        railFocusRequester = railFocusRequester,
                        onSelectPlaylist = { viewModel.selectPlaylist(it) },
                        onOpenPinnedFolder = { viewModel.openPinnedFolder(it) },
                        onCreatePlaylistClick = { viewModel.openCreatePlaylistDialog(true) },
                        onDeletePlaylist = { viewModel.deletePlaylist(it) },
                        onPlayQueue = { list, idx -> viewModel.startPlayback(list, idx) },
                        onMoveItem = { plId, from, to -> viewModel.movePlaylistItem(plId, from, to) },
                        onRemoveItem = { plId, mId -> viewModel.removeItemFromPlaylist(plId, mId) }
                    )
                    TvNavTab.SOURCES -> SourcesScreen(
                        uiState = uiState,
                        contentFocusRequester = contentFocusRequester,
                        railFocusRequester = railFocusRequester,
                        onScanAllDrives = { viewModel.discoverAndScanMountedDrives() },
                        onScanDrive = { viewModel.scanSingleDrive(it) },
                        onRequestStoragePermission = onRequestStoragePermission,
                        onRemoveSource = { viewModel.removeSource(it) },
                        onCheckUpdates = { viewModel.checkForUpdates(silent = false) },
                        onInstallUpdate = { viewModel.downloadAndInstallUpdate() }
                    )
                }
            }
        }

        // Brief auto-dismissing status toast (for playlist/pin actions only)
        uiState.statusMessage?.let { msg ->
            LaunchedEffect(msg) {
                kotlinx.coroutines.delay(2500)
                viewModel.clearStatus()
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ViviColors.CardFocused)
                    .border(1.dp, ViviColors.Orange, RoundedCornerShape(10.dp))
                    .clickable { viewModel.clearStatus() }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 13.sp)
            }
        }
    }

    // Dialog: Long-Press Video Actions (Resume / Start from Beginning / Add to Playlist)
    val addTarget = uiState.addToPlaylistTarget
    if (addTarget != null) {
        Dialog(onDismissRequest = { viewModel.promptAddToPlaylist(null) }) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .clip(ViviCardShape)
                    .background(ViviColors.CardSurface)
                    .border(ViviSubtleBorder, ViviCardShape)
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(addTarget.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)

                if (addTarget.positionMs > 5_000L) {
                    val totalSec = addTarget.positionMs / 1000L
                    val h = totalSec / 3600
                    val m = (totalSec % 3600) / 60
                    val s = totalSec % 60
                    val ts = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
                    TvActionButton(
                        label = "Resume from $ts",
                        primary = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { viewModel.startPlayback(listOf(addTarget), 0, startFromBeginning = false) }
                    )
                }

                TvActionButton(
                    label = "Start from Beginning",
                    primary = addTarget.positionMs <= 5_000L,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { viewModel.startPlayback(listOf(addTarget), 0, startFromBeginning = true) }
                )

                Text(
                    "ADD TO PLAYLIST",
                    color = ViviColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp)
                )
                uiState.playlists.forEach { pl ->
                    TvActionButton(
                        label = "${pl.name} (${pl.itemCount})",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { viewModel.addItemToPlaylist(pl.id, addTarget.id) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    TvActionButton(
                        label = "+ New Playlist",
                        outlinedOrange = true,
                        onClick = { viewModel.openCreatePlaylistDialog(true) }
                    )
                    TvActionButton(label = "Cancel", onClick = { viewModel.promptAddToPlaylist(null) })
                }
            }
        }
    }

    // Dialog: Create New Playlist
    if (uiState.showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { viewModel.openCreatePlaylistDialog(false) }) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .clip(ViviCardShape)
                    .background(ViviColors.CardSurface)
                    .border(ViviSubtleBorder, ViviCardShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Create Playlist", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("e.g. Friday Night Movies") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        label = "Create",
                        primary = true,
                        onClick = {
                            val trimmed = name.trim().ifEmpty { "Playlist ${uiState.playlists.size + 1}" }
                            viewModel.createPlaylist(trimmed, initialMediaId = uiState.addToPlaylistTarget?.id)
                        }
                    )
                    TvActionButton(label = "Cancel", onClick = { viewModel.openCreatePlaylistDialog(false) })
                }
            }
        }
    }
}
