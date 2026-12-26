package com.vivitv.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vivitv.app.data.DriveDiscovery
import com.vivitv.app.data.FileSystemBrowser
import com.vivitv.app.data.FsEntry
import com.vivitv.app.data.GitHubUpdater
import com.vivitv.app.data.MountedDrive
import com.vivitv.app.data.ReleaseUpdateInfo
import com.vivitv.app.data.SafDriveScanner
import com.vivitv.app.data.UpdateCheckResult
import com.vivitv.app.data.ViviRepository
import com.vivitv.core.MediaItem
import com.vivitv.core.MediaSourceRecord
import com.vivitv.core.MediaType
import com.vivitv.core.PinnedFolder
import com.vivitv.core.PlaylistDetail
import com.vivitv.core.PlaylistSummary
import com.vivitv.core.SourceKind
import com.vivitv.core.VideoBookmark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class TvNavTab(val label: String) {
    SEARCH("Search"),
    LIBRARY("Library"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists"),
    SOURCES("Drives & NAS")
}

data class PlaybackSession(
    val queue: List<MediaItem>,
    val currentIndex: Int,
    val startFromBeginning: Boolean = false
) {
    val currentItem: MediaItem? get() = queue.getOrNull(currentIndex)
}

data class ViviUiState(
    val activeTab: TvNavTab = TvNavTab.LIBRARY,
    val mediaFilter: MediaType? = null,
    val searchQuery: String = "",
    val searchResults: List<MediaItem> = emptyList(),
    val sources: List<MediaSourceRecord> = emptyList(),
    val detectedDrives: List<MountedDrive> = emptyList(),
    val hasStoragePermission: Boolean = true,
    val continueWatching: List<MediaItem> = emptyList(),
    val mediaItems: List<MediaItem> = emptyList(),
    val folders: List<String> = emptyList(),
    val selectedFolder: String? = null,
    val folderItems: List<MediaItem> = emptyList(),
    val fsRootPath: String? = null,
    val fsRootLabel: String? = null,
    val fsCurrentPath: String? = null,
    val fsEntries: List<FsEntry> = emptyList(),
    val fsHistory: List<String?> = emptyList(),
    val previousTab: TvNavTab? = null,
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylist: PlaylistDetail? = null,
    val pinnedFolders: List<PinnedFolder> = emptyList(),
    val isScanning: Boolean = false,
    val statusMessage: String? = null,
    val playbackSession: PlaybackSession? = null,
    val currentBookmarks: List<VideoBookmark> = emptyList(),
    val addToPlaylistTarget: MediaItem? = null,
    val showCreatePlaylistDialog: Boolean = false,
    val updateChecking: Boolean = false,
    val availableUpdate: ReleaseUpdateInfo? = null,
    val updateStatusText: String? = null,
    val updateDownloadProgress: Float? = null
)

class ViviTvViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = ViviRepository(application)
    private val _uiState = MutableStateFlow(ViviUiState())
    val uiState: StateFlow<ViviUiState> = _uiState.asStateFlow()

    init {
        discoverAndScanMountedDrives()
        checkForUpdates(silent = true)
    }

    fun selectTab(tab: TvNavTab) {
        val current = _uiState.value.activeTab
        _uiState.value = _uiState.value.copy(
            activeTab = tab,
            previousTab = if (tab != current) current else _uiState.value.previousTab
        )
        refreshAll()
    }

    fun setMediaFilter(filter: MediaType?) {
        _uiState.value = _uiState.value.copy(mediaFilter = filter)
        viewModelScope.launch {
            val items = repo.listMedia(mediaType = filter)
            _uiState.value = _uiState.value.copy(mediaItems = items)
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
        viewModelScope.launch {
            val results = if (query.isBlank()) {
                emptyList()
            } else {
                repo.listMedia(mediaType = null, searchQuery = query)
            }
            _uiState.value = _uiState.value.copy(searchResults = results)
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            val detected = DriveDiscovery.discoverMountedDrives(getApplication())
            val hasPerm = DriveDiscovery.hasAllFilesAccess()
            val sources = repo.listSources()
            val cw = repo.listContinueWatching(8u)
            val media = repo.listMedia(mediaType = _uiState.value.mediaFilter)
            val folders = repo.listFolders()
            val playlists = repo.listPlaylists()
            val pinnedFolders = repo.listPinnedFolders()
            val selectedPlId = _uiState.value.selectedPlaylist?.id ?: playlists.firstOrNull()?.id
            val selectedPl = selectedPlId?.let { runCatching { repo.getPlaylistDetail(it) }.getOrNull() }
            val folderItems = _uiState.value.selectedFolder?.let { repo.listMediaInFolder(it) } ?: emptyList()

            _uiState.value = _uiState.value.copy(
                sources = sources,
                detectedDrives = detected,
                hasStoragePermission = hasPerm,
                continueWatching = cw,
                mediaItems = media,
                folders = folders,
                folderItems = folderItems,
                playlists = playlists,
                selectedPlaylist = selectedPl,
                pinnedFolders = pinnedFolders
            )
        }
    }

    fun discoverAndScanMountedDrives() {
        viewModelScope.launch {
            val detected = DriveDiscovery.discoverMountedDrives(getApplication())
            val hasPerm = DriveDiscovery.hasAllFilesAccess()
            _uiState.value = _uiState.value.copy(
                detectedDrives = detected,
                hasStoragePermission = hasPerm,
                isScanning = true
            )

            // Mark previously registered filesystem sources offline if currently absent
            val mountedPaths = detected.map { it.path }.toSet()
            val existingSources = repo.listSources()
            for (src in existingSources) {
                if (src.rootUri.startsWith("/") && src.rootUri !in mountedPaths) {
                    repo.setSourceOnline(src.id, false)
                }
            }

            // Prioritize removable USB drives (and scan local storage if no USB drive is found)
            val targets = detected.filter { it.kind == SourceKind.USB_DRIVE }.ifEmpty { detected }
            for (drive in targets) {
                val src = repo.registerSource(drive.label, drive.kind, drive.path)
                if (drive.isReadable) {
                    runCatching {
                        repo.scanLocalDirectory(src.id, drive.path)
                    }
                }
            }

            _uiState.value = _uiState.value.copy(isScanning = false)
            refreshAll()
        }
    }

    fun scanSingleDrive(drive: MountedDrive) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true, statusMessage = "Scanning ${drive.label}…")
            try {
                val src = repo.registerSource(drive.label, drive.kind, drive.path)
                val report = repo.scanLocalDirectory(src.id, drive.path)
                _uiState.value = _uiState.value.copy(
                    isScanning = false,
                    statusMessage = "Scanned ${drive.label}: +${report.added} new, ${report.updated} updated"
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isScanning = false,
                    statusMessage = "Scan failed: ${e.message}"
                )
            }
            refreshAll()
        }
    }

    fun onUsbDrivePicked(treeUri: Uri, label: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true, statusMessage = "Scanning $label…")
            try {
                val src = repo.registerSource(label, SourceKind.USB_DRIVE, treeUri.toString())
                val scanned = SafDriveScanner.scanTree(getApplication(), treeUri)
                val report = repo.syncSourceFiles(src.id, scanned)
                _uiState.value = _uiState.value.copy(
                    isScanning = false,
                    statusMessage = "Indexed $label: +${report.added} new, ${report.updated} updated"
                )
                refreshAll()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isScanning = false,
                    statusMessage = "Scan failed: ${e.message}"
                )
            }
        }
    }

    fun rescanAllSources() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true, statusMessage = "Rescanning drives…")
            val sources = repo.listSources()
            var totalAdded = 0u
            for (src in sources) {
                if (src.kind == SourceKind.USB_DRIVE || src.kind == SourceKind.LOCAL_FOLDER) {
                    val uri = Uri.parse(src.rootUri)
                    if (SafDriveScanner.isTreeAccessible(getApplication(), uri)) {
                        val entries = SafDriveScanner.scanTree(getApplication(), uri)
                        val report = repo.syncSourceFiles(src.id, entries)
                        totalAdded += report.added
                    } else {
                        repo.setSourceOnline(src.id, false)
                    }
                }
            }
            _uiState.value = _uiState.value.copy(
                isScanning = false,
                statusMessage = "Rescan complete (+$totalAdded new)"
            )
            refreshAll()
        }
    }

    fun removeSource(sourceId: String) {
        viewModelScope.launch {
            repo.removeSource(sourceId)
            refreshAll()
        }
    }

    fun openFolder(folderPath: String?) {
        viewModelScope.launch {
            val items = if (folderPath != null) repo.listMediaInFolder(folderPath) else emptyList()
            _uiState.value = _uiState.value.copy(selectedFolder = folderPath, folderItems = items)
        }
    }

    fun openFsDrive(drive: MountedDrive) {
        viewModelScope.launch {
            val entries = FileSystemBrowser.listDirectory(drive.path)
            val prev = _uiState.value.fsCurrentPath
            _uiState.value = _uiState.value.copy(
                fsRootPath = drive.path,
                fsRootLabel = drive.label,
                fsCurrentPath = drive.path,
                fsEntries = entries,
                fsHistory = _uiState.value.fsHistory + listOf(prev)
            )
        }
    }

    fun openFsDirectory(path: String) {
        viewModelScope.launch {
            val entries = FileSystemBrowser.listDirectory(path)
            val prev = _uiState.value.fsCurrentPath
            _uiState.value = _uiState.value.copy(
                fsCurrentPath = path,
                fsEntries = entries,
                fsHistory = _uiState.value.fsHistory + listOf(prev)
            )
        }
    }

    fun openPinnedFolder(folder: PinnedFolder) {
        viewModelScope.launch {
            val entries = FileSystemBrowser.listDirectory(folder.path)
            val matchingDrive = _uiState.value.detectedDrives.find { folder.path.startsWith(it.path) }
            val cameFromTab = _uiState.value.activeTab
            val prevPath = _uiState.value.fsCurrentPath
            _uiState.value = _uiState.value.copy(
                activeTab = TvNavTab.FOLDERS,
                previousTab = if (cameFromTab != TvNavTab.FOLDERS) cameFromTab else _uiState.value.previousTab,
                fsRootPath = matchingDrive?.path ?: folder.path,
                fsRootLabel = matchingDrive?.label ?: folder.label,
                fsCurrentPath = folder.path,
                fsEntries = entries,
                fsHistory = if (cameFromTab == TvNavTab.FOLDERS) {
                    _uiState.value.fsHistory + listOf(prevPath)
                } else {
                    emptyList()
                }
            )
        }
    }

    fun togglePinCurrentFolder() {
        val currentPath = _uiState.value.fsCurrentPath ?: return
        val label = java.io.File(currentPath).name.ifBlank { _uiState.value.fsRootLabel ?: "Folder" }
        val alreadyPinned = _uiState.value.pinnedFolders.any { it.path == currentPath }
        viewModelScope.launch {
            if (alreadyPinned) {
                repo.unpinFolder(currentPath)
                _uiState.value = _uiState.value.copy(statusMessage = "Unpinned \"$label\"")
            } else {
                repo.pinFolder(currentPath, label)
                _uiState.value = _uiState.value.copy(statusMessage = "Pinned \"$label\" for quick access")
            }
            refreshAll()
        }
    }

    fun saveCurrentFolderAsPlaylist() {
        val currentPath = _uiState.value.fsCurrentPath ?: return
        val name = java.io.File(currentPath).name.ifBlank { _uiState.value.fsRootLabel ?: "Folder Playlist" }
        viewModelScope.launch {
            val summary = repo.createPlaylistFromFolder(name, currentPath)
            val detail = runCatching { repo.getPlaylistDetail(summary.id) }.getOrNull()
            _uiState.value = _uiState.value.copy(
                selectedPlaylist = detail,
                statusMessage = "Saved folder \"$name\" as playlist (${summary.itemCount} items)"
            )
            refreshAll()
        }
    }

    fun navigateFsUp(): Boolean {
        val state = _uiState.value
        if (state.fsHistory.isNotEmpty()) {
            val lastPath = state.fsHistory.last()
            val remaining = state.fsHistory.dropLast(1)
            if (lastPath == null) {
                _uiState.value = state.copy(
                    fsRootPath = null,
                    fsRootLabel = null,
                    fsCurrentPath = null,
                    fsEntries = emptyList(),
                    fsHistory = remaining
                )
            } else {
                viewModelScope.launch {
                    val entries = FileSystemBrowser.listDirectory(lastPath)
                    _uiState.value = _uiState.value.copy(
                        fsCurrentPath = lastPath,
                        fsEntries = entries,
                        fsHistory = remaining
                    )
                }
            }
            return true
        }
        if (state.previousTab != null && state.previousTab != TvNavTab.FOLDERS) {
            _uiState.value = state.copy(
                activeTab = state.previousTab,
                previousTab = null,
                fsRootPath = null,
                fsRootLabel = null,
                fsCurrentPath = null,
                fsEntries = emptyList()
            )
            return true
        }
        if (state.fsCurrentPath != null) {
            _uiState.value = state.copy(
                fsRootPath = null,
                fsRootLabel = null,
                fsCurrentPath = null,
                fsEntries = emptyList()
            )
            return true
        }
        return false
    }

    fun playFsFile(entry: FsEntry) {
        viewModelScope.launch {
            // Find matching indexed MediaItem in Rust SQLite (or create an ad-hoc item)
            val allMedia = repo.listMedia(null, null)
            val matched = allMedia.find { it.uri == entry.path }
            if (matched != null) {
                val siblings = _uiState.value.fsEntries
                    .filter { !it.isDirectory }
                    .mapNotNull { e -> allMedia.find { it.uri == e.path } }
                    .ifEmpty { listOf(matched) }
                val idx = siblings.indexOfFirst { it.id == matched.id }.coerceAtLeast(0)
                startPlayback(siblings, idx)
            } else {
                val adhoc = MediaItem(
                    id = entry.path,
                    sourceId = _uiState.value.fsRootPath ?: "local",
                    uri = entry.path,
                    relativePath = entry.name,
                    folderPath = _uiState.value.fsCurrentPath ?: "/",
                    filename = entry.name,
                    title = FileSystemBrowser.displayTitle(entry),
                    mediaType = entry.mediaType ?: MediaType.VIDEO,
                    sizeBytes = entry.sizeBytes,
                    durationMs = 0L,
                    positionMs = 0L,
                    watched = false,
                    isAvailable = true,
                    videoCodec = null,
                    audioCodec = null,
                    updatedAtEpoch = 0L
                )
                startPlayback(listOf(adhoc), 0)
            }
        }
    }

    fun promptAddFsFileToPlaylist(entry: FsEntry) {
        viewModelScope.launch {
            val allMedia = repo.listMedia(null, null)
            val matched = allMedia.find { it.uri == entry.path }
            if (matched != null) {
                promptAddToPlaylist(matched)
            } else {
                _uiState.value = _uiState.value.copy(statusMessage = "Scanning drive to add to playlist…")
                discoverAndScanMountedDrives()
            }
        }
    }

    fun selectPlaylist(playlistId: String) {
        viewModelScope.launch {
            val detail = runCatching { repo.getPlaylistDetail(playlistId) }.getOrNull()
            _uiState.value = _uiState.value.copy(selectedPlaylist = detail)
        }
    }

    fun openCreatePlaylistDialog(show: Boolean) {
        _uiState.value = _uiState.value.copy(showCreatePlaylistDialog = show)
    }

    fun createPlaylist(name: String, initialMediaId: String? = null) {
        viewModelScope.launch {
            val created = repo.createPlaylist(name)
            if (initialMediaId != null) {
                repo.addToPlaylist(created.id, initialMediaId)
            }
            val detail = repo.getPlaylistDetail(created.id)
            _uiState.value = _uiState.value.copy(
                selectedPlaylist = detail,
                showCreatePlaylistDialog = false,
                addToPlaylistTarget = null,
                statusMessage = "Created playlist \"${created.name}\""
            )
            refreshAll()
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            repo.deletePlaylist(playlistId)
            _uiState.value = _uiState.value.copy(selectedPlaylist = null, statusMessage = "Playlist deleted")
            refreshAll()
        }
    }

    fun promptAddToPlaylist(item: MediaItem?) {
        _uiState.value = _uiState.value.copy(addToPlaylistTarget = item)
    }

    fun addItemToPlaylist(playlistId: String, mediaId: String) {
        viewModelScope.launch {
            repo.addToPlaylist(playlistId, mediaId)
            _uiState.value = _uiState.value.copy(
                addToPlaylistTarget = null,
                statusMessage = "Added to playlist"
            )
            refreshAll()
        }
    }

    fun removeItemFromPlaylist(playlistId: String, mediaId: String) {
        viewModelScope.launch {
            repo.removeFromPlaylist(playlistId, mediaId)
            refreshAll()
        }
    }

    fun movePlaylistItem(playlistId: String, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            runCatching { repo.reorderPlaylistItem(playlistId, fromIndex, toIndex) }
            refreshAll()
        }
    }

    fun startPlayback(queue: List<MediaItem>, startIndex: Int = 0, startFromBeginning: Boolean = false) {
        val playable = queue.filter { it.isAvailable }
        if (playable.isEmpty()) {
            _uiState.value = _uiState.value.copy(statusMessage = "Drive is offline — reconnect USB drive to play")
            return
        }
        val target = queue.getOrNull(startIndex)
        val idx = playable.indexOfFirst { it.id == target?.id }.coerceAtLeast(0)
        _uiState.value = _uiState.value.copy(
            playbackSession = PlaybackSession(playable, idx, startFromBeginning),
            addToPlaylistTarget = null
        )
        loadBookmarksFor(playable[idx].id)
    }

    fun stepQueue(delta: Int) {
        val session = _uiState.value.playbackSession ?: return
        val next = (session.currentIndex + delta).coerceIn(0, session.queue.lastIndex)
        if (next != session.currentIndex) {
            _uiState.value = _uiState.value.copy(playbackSession = session.copy(currentIndex = next))
            loadBookmarksFor(session.queue[next].id)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val session = _uiState.value.playbackSession ?: return
        if (index in session.queue.indices) {
            _uiState.value = _uiState.value.copy(playbackSession = session.copy(currentIndex = index))
            loadBookmarksFor(session.queue[index].id)
        }
    }

    fun loadBookmarksFor(mediaId: String) {
        viewModelScope.launch {
            val list = runCatching { repo.listBookmarks(mediaId) }.getOrDefault(emptyList())
            _uiState.value = _uiState.value.copy(currentBookmarks = list)
        }
    }

    fun addBookmark(mediaId: String, positionMs: Long, label: String) {
        viewModelScope.launch {
            runCatching { repo.addBookmark(mediaId, positionMs, label) }
            loadBookmarksFor(mediaId)
        }
    }

    fun deleteBookmark(mediaId: String, bookmarkId: String) {
        viewModelScope.launch {
            runCatching { repo.deleteBookmark(bookmarkId) }
            loadBookmarksFor(mediaId)
        }
    }

    fun savePlaybackProgress(
        mediaId: String,
        positionMs: Long,
        durationMs: Long,
        videoCodec: String?,
        audioCodec: String?
    ) {
        viewModelScope.launch {
            runCatching {
                repo.updatePlaybackProgress(mediaId, positionMs, durationMs, videoCodec, audioCodec)
            }
            refreshAll()
        }
    }

    fun closePlayer() {
        _uiState.value = _uiState.value.copy(playbackSession = null)
        refreshAll()
    }

    fun clearStatus() {
        _uiState.value = _uiState.value.copy(statusMessage = null)
    }

    fun checkForUpdates(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _uiState.value = _uiState.value.copy(updateChecking = true, updateStatusText = "Checking GitHub Releases…")
            }
            when (val res = GitHubUpdater.checkLatestRelease()) {
                is UpdateCheckResult.Available -> {
                    _uiState.value = _uiState.value.copy(
                        updateChecking = false,
                        availableUpdate = res.info,
                        updateStatusText = "Update available: v${res.info.version}"
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.value = _uiState.value.copy(
                        updateChecking = false,
                        availableUpdate = null,
                        updateStatusText = if (silent) null else "Up to date (v${res.currentVersion})"
                    )
                }
                is UpdateCheckResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        updateChecking = false,
                        updateStatusText = if (silent) null else "Update check failed: ${res.message}"
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val info = _uiState.value.availableUpdate ?: return
        if (_uiState.value.updateDownloadProgress != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                updateDownloadProgress = 0f,
                updateStatusText = "Downloading v${info.version}…"
            )
            try {
                val apkFile = GitHubUpdater.downloadApk(getApplication(), info.apkDownloadUrl) { pct ->
                    _uiState.value = _uiState.value.copy(updateDownloadProgress = pct)
                }
                val launched = GitHubUpdater.installApk(getApplication(), apkFile)
                _uiState.value = _uiState.value.copy(
                    updateDownloadProgress = null,
                    updateStatusText = if (launched) {
                        "Launching installer for v${info.version}…"
                    } else {
                        "Enable 'Install unknown apps' for Vivi TV, then click Install again"
                    }
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    updateDownloadProgress = null,
                    updateStatusText = "Download failed: ${e.message}"
                )
            }
        }
    }
}
