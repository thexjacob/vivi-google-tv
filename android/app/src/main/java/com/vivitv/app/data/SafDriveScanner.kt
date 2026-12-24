package com.vivitv.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.vivitv.core.ScannedFileEntry
import com.vivitv.core.classifyMediaFilename
import com.vivitv.core.formatMediaTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Walks an Android Storage Access Framework (SAF) directory tree on an external USB drive
 * and produces [ScannedFileEntry] records for Rust [com.vivitv.core.ViviCore.syncSourceFiles].
 */
object SafDriveScanner {

    suspend fun scanTree(context: Context, treeUri: Uri): List<ScannedFileEntry> =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
            val results = mutableListOf<ScannedFileEntry>()
            walk(root, currentFolder = "/", results = results)
            results
        }

    fun isTreeAccessible(context: Context, treeUri: Uri): Boolean {
        return try {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            root != null && root.exists() && root.canRead()
        } catch (_: Exception) {
            false
        }
    }

    private fun walk(
        dir: DocumentFile,
        currentFolder: String,
        results: MutableList<ScannedFileEntry>
    ) {
        val children = try {
            dir.listFiles()
        } catch (_: Exception) {
            return
        }

        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue

            if (child.isDirectory) {
                val nextFolder = if (currentFolder == "/") "/$name" else "$currentFolder/$name"
                walk(child, nextFolder, results)
            } else if (child.isFile) {
                val mediaType = classifyMediaFilename(name) ?: continue
                val relativePath = if (currentFolder == "/") name else "${currentFolder.removePrefix("/")}/$name"
                results += ScannedFileEntry(
                    uri = child.uri.toString(),
                    relativePath = relativePath,
                    folderPath = currentFolder,
                    filename = name,
                    title = formatMediaTitle(name),
                    mediaType = mediaType,
                    sizeBytes = child.length().coerceAtLeast(0L),
                    durationMs = 0L,
                    videoCodec = null,
                    audioCodec = null
                )
            }
        }
    }
}
