package com.vivitv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import com.vivitv.app.data.FsEntry
import com.vivitv.app.data.MountedDrive
import com.vivitv.app.ui.theme.ViviCardShape
import com.vivitv.app.ui.theme.ViviColors
import com.vivitv.app.ui.theme.ViviFocusBorder
import com.vivitv.app.ui.theme.ViviSubtleBorder
import com.vivitv.core.MediaType
import com.vivitv.core.PinnedFolder

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FoldersScreen(
    uiState: ViviUiState,
    contentFocusRequester: FocusRequester,
    railFocusRequester: FocusRequester,
    onOpenDrive: (MountedDrive) -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenPinnedFolder: (PinnedFolder) -> Unit,
    onTogglePinFolder: () -> Unit,
    onSaveFolderAsPlaylist: () -> Unit,
    onNavigateUp: () -> Unit,
    onPlayFile: (FsEntry) -> Unit,
    onAddFileToPlaylist: (FsEntry) -> Unit
) {
    BackHandler(enabled = uiState.fsCurrentPath != null || uiState.previousTab != null) {
        onNavigateUp()
    }

    val currentPath = uiState.fsCurrentPath
    val rootPath = uiState.fsRootPath
    var tiledLayout by remember { mutableStateOf(true) }
    val isCurrentPinned = currentPath != null && uiState.pinnedFolders.any { it.path == currentPath }
    val breadcrumb = remember(currentPath, rootPath, uiState.fsRootLabel) {
        if (currentPath == null) {
            "TV Storage & External Drives"
        } else {
            val rel = if (rootPath != null && currentPath.startsWith(rootPath)) {
                currentPath.removePrefix(rootPath).trimStart('/')
            } else currentPath
            val rootName = uiState.fsRootLabel ?: "Drive"
            if (rel.isEmpty()) rootName else "$rootName  ›  ${rel.replace("/", "  ›  ")}"
        }
    }

    val dirs = remember(uiState.fsEntries) { uiState.fsEntries.filter { it.isDirectory } }
    val files = remember(uiState.fsEntries) { uiState.fsEntries.filter { !it.isDirectory } }
    val dirRows = remember(dirs) { dirs.chunked(3) }
    val fileRows = remember(files) { files.chunked(3) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Breadcrumb + Quick Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Files", color = ViviColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = breadcrumb,
                        color = ViviColors.Orange,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (currentPath != null) {
                    Spacer(Modifier.width(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvActionButton(
                            label = "↑ Up",
                            modifier = Modifier
                                .focusRequester(contentFocusRequester)
                                .focusProperties { left = railFocusRequester },
                            onClick = onNavigateUp
                        )
                        TvActionButton(
                            label = if (tiledLayout) "☰ List" else "⊞ Tiles",
                            onClick = { tiledLayout = !tiledLayout }
                        )
                        TvActionButton(
                            label = if (isCurrentPinned) "★ Pinned" else "☆ Pin",
                            outlinedOrange = isCurrentPinned,
                            onClick = onTogglePinFolder
                        )
                        TvActionButton(
                            label = "+ Save as Playlist",
                            primary = true,
                            onClick = onSaveFolderAsPlaylist
                        )
                    }
                }
            }
        }

        if (currentPath == null) {
            // Pinned Folders Quick-Access Section
            if (uiState.pinnedFolders.isNotEmpty()) {
                item {
                    Text(
                        "★ PINNED FOLDERS",
                        color = ViviColors.Orange,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                }
                val pinnedRows = uiState.pinnedFolders.chunked(3)
                itemsIndexed(pinnedRows) { rowIdx, rowFolders ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowFolders.forEachIndexed { colIdx, pinned ->
                            var focused by remember { mutableStateOf(false) }
                            val isFirst = rowIdx == 0 && colIdx == 0
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (isFirst) Modifier.focusRequester(contentFocusRequester) else Modifier)
                                    .then(if (colIdx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier)
                                    .clip(ViviCardShape)
                                    .background(if (focused) ViviColors.CardFocused else ViviColors.OrangeSoft)
                                    .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                                    .onFocusChanged { focused = it.isFocused }
                                    .focusable()
                                    .clickable { onOpenPinnedFolder(pinned) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FolderVectorIcon(size = 20.dp, color = ViviColors.Orange)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pinned.label,
                                        color = ViviColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = pinned.path,
                                        color = ViviColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        repeat(3 - rowFolders.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            // Mounted Drives
            item {
                Text(
                    "MOUNTED DRIVES",
                    color = ViviColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (uiState.detectedDrives.isEmpty()) {
                item {
                    Text(
                        "No drives detected. Plug in a USB drive or check Drives & NAS.",
                        color = ViviColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            } else {
                val driveRows = uiState.detectedDrives.chunked(2)
                itemsIndexed(driveRows) { rowIdx, rowDrives ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        rowDrives.forEachIndexed { colIdx, drive ->
                            var focused by remember { mutableStateOf(false) }
                            val isFirst = uiState.pinnedFolders.isEmpty() && rowIdx == 0 && colIdx == 0
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (isFirst) Modifier.focusRequester(contentFocusRequester) else Modifier)
                                    .then(if (colIdx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier)
                                    .clip(ViviCardShape)
                                    .background(if (focused) ViviColors.CardFocused else ViviColors.CardSurface)
                                    .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                                    .onFocusChanged { focused = it.isFocused }
                                    .focusable()
                                    .clickable { onOpenDrive(drive) }
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DriveVectorIcon(size = 20.dp, color = ViviColors.Orange)
                                    Text(drive.label, color = ViviColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Text(drive.path, color = ViviColors.TextSecondary, fontSize = 12.sp)
                                Text(
                                    text = if (drive.isReadable) "Ready to browse" else "Needs All Files permission",
                                    color = if (drive.isReadable) ViviColors.OnlineGreen else ViviColors.OfflineRed,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        if (rowDrives.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            if (dirs.isEmpty() && files.isEmpty()) {
                item {
                    Text(
                        "Empty folder (or no supported media files here).",
                        color = ViviColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            }

            if (dirs.isNotEmpty()) {
                item {
                    Text(
                        "FOLDERS (${dirs.size})",
                        color = ViviColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                }
                itemsIndexed(
                    items = dirRows,
                    key = { _, rowDirs -> "dir_${rowDirs.first().path}" }
                ) { _, rowDirs ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowDirs.forEachIndexed { colIdx, dir ->
                            var focused by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (colIdx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier)
                                    .clip(ViviCardShape)
                                    .background(if (focused) ViviColors.CardFocused else ViviColors.CardSurface)
                                    .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                                    .onFocusChanged { focused = it.isFocused }
                                    .focusable()
                                    .clickable { onOpenDirectory(dir.path) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                FolderVectorIcon(size = 26.dp, color = ViviColors.Orange)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dir.name,
                                        color = ViviColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${dir.childCount} item${if (dir.childCount == 1) "" else "s"}",
                                        color = ViviColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                        repeat(3 - rowDirs.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            if (files.isNotEmpty()) {
                item {
                    Text(
                        "MEDIA FILES (${files.size})",
                        color = ViviColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (tiledLayout) {
                    itemsIndexed(
                        items = fileRows,
                        key = { _, rowFiles -> "f_${rowFiles.first().path}" }
                    ) { _, rowFiles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            rowFiles.forEachIndexed { colIdx, file ->
                                var focused by remember { mutableStateOf(false) }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(if (colIdx == 0) Modifier.focusProperties { left = railFocusRequester } else Modifier)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (focused) ViviColors.CardSurface else androidx.compose.ui.graphics.Color.Transparent)
                                        .then(if (focused) Modifier.border(ViviFocusBorder, RoundedCornerShape(14.dp)) else Modifier)
                                        .onFocusChanged { focused = it.isFocused }
                                        .focusable()
                                        .tvClickable(
                                            onClick = { onPlayFile(file) },
                                            onLongClick = { onAddFileToPlaylist(file) }
                                        )
                                        .padding(if (focused) 6.dp else 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MediaThumbnail(
                                        filePath = file.path,
                                        sizeBytes = file.sizeBytes,
                                        mediaType = file.mediaType ?: MediaType.VIDEO,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(132.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                    Column(
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = file.name,
                                            color = ViviColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = formatSize(file.sizeBytes),
                                            color = ViviColors.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                            repeat(3 - rowFiles.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = files,
                        key = { _, file -> "list_${file.path}" }
                    ) { _, file ->
                        var focused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusProperties { left = railFocusRequester }
                                .clip(ViviCardShape)
                                .background(if (focused) ViviColors.CardFocused else ViviColors.CardSurface)
                                .border(if (focused) ViviFocusBorder else ViviSubtleBorder, ViviCardShape)
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .tvClickable(
                                    onClick = { onPlayFile(file) },
                                    onLongClick = { onAddFileToPlaylist(file) }
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            MediaThumbnail(
                                filePath = file.path,
                                sizeBytes = file.sizeBytes,
                                mediaType = file.mediaType ?: MediaType.VIDEO,
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    color = ViviColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatSize(file.sizeBytes),
                                    color = ViviColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
