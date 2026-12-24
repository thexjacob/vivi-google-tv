package com.vivitv.app.data

import com.vivitv.core.MediaType
import com.vivitv.core.classifyMediaFilename
import com.vivitv.core.formatMediaTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class FsEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val mediaType: MediaType? = null,
    val sizeBytes: Long = 0L,
    val childCount: Int = 0
)

/**
 * Real hierarchical filesystem reader for Google TV storage & USB drives.
 * Lists immediate subdirectories first, then supported media files in the current directory.
 */
object FileSystemBrowser {

    private val hiddenSystemDirs = setOf(
        "Android", "LOST.DIR", "\$RECYCLE.BIN", "System Volume Information"
    )

    suspend fun listDirectory(dirPath: String): List<FsEntry> = withContext(Dispatchers.IO) {
        val dir = File(dirPath)
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()
        val children = dir.listFiles() ?: return@withContext emptyList()

        val folders = mutableListOf<FsEntry>()
        val files = mutableListOf<FsEntry>()

        for (child in children) {
            val name = child.name
            if (name.startsWith(".") || name in hiddenSystemDirs) continue

            if (child.isDirectory) {
                val count = child.list()?.count { !it.startsWith(".") } ?: 0
                folders += FsEntry(
                    name = name,
                    path = child.absolutePath,
                    isDirectory = true,
                    childCount = count
                )
            } else if (child.isFile) {
                val mt = classifyMediaFilename(name) ?: continue
                files += FsEntry(
                    name = name,
                    path = child.absolutePath,
                    isDirectory = false,
                    mediaType = mt,
                    sizeBytes = child.length().coerceAtLeast(0L)
                )
            }
        }

        folders.sortBy { it.name.lowercase() }
        files.sortBy { it.name.lowercase() }
        folders + files
    }

    fun displayTitle(entry: FsEntry): String =
        if (entry.isDirectory) entry.name else formatMediaTitle(entry.name)
}
