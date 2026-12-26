package com.vivitv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vivitv.app.BuildConfig
import com.vivitv.app.ViviUiState
import com.vivitv.app.data.MountedDrive
import com.vivitv.app.ui.theme.ViviCardShape
import com.vivitv.app.ui.theme.ViviColors
import com.vivitv.app.ui.theme.ViviSubtleBorder

@Composable
fun SourcesScreen(
    uiState: ViviUiState,
    contentFocusRequester: FocusRequester,
    railFocusRequester: FocusRequester,
    onScanAllDrives: () -> Unit,
    onScanDrive: (MountedDrive) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRemoveSource: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Drives & NAS", color = ViviColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "External USB drives mounted directly on TV filesystem • Rust native scanner",
                        color = ViviColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        label = if (uiState.isScanning) "Scanning…" else "↻ Scan Drives",
                        primary = true,
                        modifier = Modifier
                            .focusRequester(contentFocusRequester)
                            .focusProperties { left = railFocusRequester },
                        onClick = onScanAllDrives
                    )
                    if (!uiState.hasStoragePermission) {
                        TvActionButton(
                            label = "Grant File Access",
                            onClick = onRequestStoragePermission
                        )
                    }
                }
            }
        }

        // Live detected filesystem drives (e.g. /storage/102D-0904, /storage/emulated/0)
        if (uiState.detectedDrives.isNotEmpty()) {
            item {
                Text(
                    "MOUNTED TV STORAGE (${uiState.detectedDrives.size})",
                    color = ViviColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
            }
            itemsIndexed(uiState.detectedDrives) { _, drive ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ViviCardShape)
                        .background(ViviColors.CardSurface)
                        .border(ViviSubtleBorder, ViviCardShape)
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DriveVectorIcon(size = 18.dp, color = ViviColors.Orange)
                            Text(drive.label, color = ViviColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (drive.isReadable) "READABLE" else "NEEDS PERMISSION",
                                color = if (drive.isReadable) ViviColors.OnlineGreen else ViviColors.Orange,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(drive.path, color = ViviColors.TextSecondary, fontSize = 13.sp)
                    }
                    TvActionButton(
                        label = "Scan Now",
                        primary = true,
                        modifier = Modifier.focusProperties { left = railFocusRequester },
                        onClick = { onScanDrive(drive) }
                    )
                }
            }
        }

        // Indexed Library Sources in Rust SQLite
        if (uiState.sources.isNotEmpty()) {
            item {
                Text(
                    "INDEXED LIBRARY SOURCES",
                    color = ViviColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
            }
            itemsIndexed(uiState.sources) { _, source ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ViviCardShape)
                        .background(ViviColors.CardSurface)
                        .border(ViviSubtleBorder, ViviCardShape)
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(source.label, color = ViviColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (source.isOnline) "ONLINE" else "OFFLINE",
                                color = if (source.isOnline) ViviColors.OnlineGreen else ViviColors.OfflineRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "${source.itemCount} media files • ${source.rootUri}",
                            color = ViviColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    TvActionButton(
                        label = "Remove",
                        danger = true,
                        modifier = Modifier.focusProperties { left = railFocusRequester },
                        onClick = { onRemoveSource(source.id) }
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ViviCardShape)
                    .background(ViviColors.CardSurface)
                    .border(ViviSubtleBorder, ViviCardShape)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "App Updates (GitHub)",
                            color = ViviColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = uiState.updateStatusText
                                ?: "Installed: v${BuildConfig.VERSION_NAME} • thexjacob/vivi-google-tv",
                            color = if (uiState.availableUpdate != null) ViviColors.Orange else ViviColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (uiState.availableUpdate != null) {
                            TvActionButton(
                                label = if (uiState.updateDownloadProgress != null) "Downloading…" else "Download & Install v${uiState.availableUpdate.version}",
                                primary = true,
                                modifier = Modifier.focusProperties { left = railFocusRequester },
                                onClick = onInstallUpdate
                            )
                        }
                        TvActionButton(
                            label = if (uiState.updateChecking) "Checking…" else "Check for Updates",
                            outlinedOrange = uiState.availableUpdate == null,
                            modifier = Modifier.focusProperties { left = railFocusRequester },
                            onClick = onCheckUpdates
                        )
                    }
                }

                uiState.updateDownloadProgress?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = ViviColors.Orange,
                        trackColor = Color(0x33FFFFFF)
                    )
                }

                uiState.availableUpdate?.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    Text(
                        text = notes.take(280),
                        color = ViviColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ViviCardShape)
                    .background(ViviColors.CardSurface)
                    .border(ViviSubtleBorder, ViviCardShape)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Network Share (NAS — SMB / WebDAV)", color = ViviColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Prepared in the Rust database schema so future NAS shares integrate seamlessly with your USB library and playlists.",
                    color = ViviColors.TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
    }
}
