package com.vivitv.app.data

import android.content.Context
import android.util.Log
import com.vivitv.core.MediaItem
import com.vivitv.core.MediaSourceRecord
import com.vivitv.core.MediaType
import com.vivitv.core.PinnedFolder
import com.vivitv.core.PlaylistDetail
import com.vivitv.core.PlaylistSummary
import com.vivitv.core.ScannedFileEntry
import com.vivitv.core.SourceKind
import com.vivitv.core.SyncReport
import com.vivitv.core.VideoBookmark
import com.vivitv.core.ViviCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Thread-safe repository wrapping the Rust [ViviCore] UniFFI handle.
 * All database, library indexing, offline-preservation, and playlist operations
 * run inside Rust SQLite on [Dispatchers.IO].
 */
class ViviRepository(context: Context) {
    private val dbFile = File(context.filesDir, "vivi_library.db")
    private val core: ViviCore = ViviCore.open(dbFile.absolutePath)

    suspend fun listSources(): List<MediaSourceRecord> = withContext(Dispatchers.IO) {
        core.listSources()
    }

    suspend fun registerSource(
        label: String,
        kind: SourceKind,
        rootUri: String
    ): MediaSourceRecord = withContext(Dispatchers.IO) {
        core.registerSource(label, kind, rootUri)
    }

    suspend fun setSourceOnline(sourceId: String, online: Boolean) = withContext(Dispatchers.IO) {
        core.setSourceOnline(sourceId, online)
    }

    suspend fun removeSource(sourceId: String) = withContext(Dispatchers.IO) {
        core.removeSource(sourceId)
    }

    suspend fun syncSourceFiles(
        sourceId: String,
        entries: List<ScannedFileEntry>
    ): SyncReport = withContext(Dispatchers.IO) {
        Log.i("ViviRepository", "Syncing ${entries.size} files for source $sourceId")
        core.syncSourceFiles(sourceId, entries)
    }

    suspend fun scanLocalDirectory(
        sourceId: String,
        rootPath: String
    ): SyncReport = withContext(Dispatchers.IO) {
        Log.i("ViviRepository", "Rust native scan of $rootPath for source $sourceId")
        core.scanLocalDirectory(sourceId, rootPath)
    }

    suspend fun listMedia(
        mediaType: MediaType? = null,
        searchQuery: String? = null
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        core.listMedia(mediaType, searchQuery)
    }

    suspend fun listContinueWatching(limit: UInt = 10u): List<MediaItem> = withContext(Dispatchers.IO) {
        core.listContinueWatching(limit)
    }

    suspend fun listFolders(sourceId: String? = null): List<String> = withContext(Dispatchers.IO) {
        core.listFolders(sourceId)
    }

    suspend fun listMediaInFolder(folderPath: String, sourceId: String? = null): List<MediaItem> =
        withContext(Dispatchers.IO) {
            core.listMediaInFolder(folderPath, sourceId)
        }

    suspend fun updatePlaybackProgress(
        mediaId: String,
        positionMs: Long,
        durationMs: Long,
        videoCodec: String? = null,
        audioCodec: String? = null
    ) = withContext(Dispatchers.IO) {
        core.updatePlaybackProgress(mediaId, positionMs, durationMs, videoCodec, audioCodec)
    }

    suspend fun listPlaylists(): List<PlaylistSummary> = withContext(Dispatchers.IO) {
        core.listPlaylists()
    }

    suspend fun getPlaylistDetail(playlistId: String): PlaylistDetail = withContext(Dispatchers.IO) {
        core.getPlaylistDetail(playlistId)
    }

    suspend fun createPlaylist(name: String): PlaylistSummary = withContext(Dispatchers.IO) {
        core.createPlaylist(name)
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        core.deletePlaylist(playlistId)
    }

    suspend fun addToPlaylist(playlistId: String, mediaId: String) = withContext(Dispatchers.IO) {
        core.addToPlaylist(playlistId, mediaId)
    }

    suspend fun removeFromPlaylist(playlistId: String, mediaId: String) = withContext(Dispatchers.IO) {
        core.removeFromPlaylist(playlistId, mediaId)
    }

    suspend fun reorderPlaylistItem(playlistId: String, fromIndex: Int, toIndex: Int) =
        withContext(Dispatchers.IO) {
            core.reorderPlaylistItem(playlistId, fromIndex.toUInt(), toIndex.toUInt())
        }

    suspend fun createPlaylistFromFolder(name: String, folderPrefix: String): PlaylistSummary =
        withContext(Dispatchers.IO) {
            core.createPlaylistFromFolder(name, folderPrefix)
        }

    suspend fun pinFolder(path: String, label: String): PinnedFolder =
        withContext(Dispatchers.IO) {
            core.pinFolder(path, label)
        }

    suspend fun unpinFolder(path: String) = withContext(Dispatchers.IO) {
        core.unpinFolder(path)
    }

    suspend fun listPinnedFolders(): List<PinnedFolder> = withContext(Dispatchers.IO) {
        core.listPinnedFolders()
    }

    suspend fun addBookmark(mediaId: String, positionMs: Long, label: String): VideoBookmark =
        withContext(Dispatchers.IO) {
            core.addBookmark(mediaId, positionMs, label)
        }

    suspend fun listBookmarks(mediaId: String): List<VideoBookmark> = withContext(Dispatchers.IO) {
        core.listBookmarks(mediaId)
    }

    suspend fun deleteBookmark(bookmarkId: String) = withContext(Dispatchers.IO) {
        core.deleteBookmark(bookmarkId)
    }
}
