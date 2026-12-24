package com.vivitv.app.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import com.vivitv.core.SourceKind
import java.io.File

data class MountedDrive(
    val label: String,
    val path: String,
    val kind: SourceKind,
    val isReadable: Boolean
)

/**
 * Discovers external USB drives and local TV storage directly on the Android TV filesystem
 * (e.g. `/storage/102D-0904`, `/storage/emulated/0`) without requiring a broken TV SAF picker.
 */
object DriveDiscovery {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    fun discoverMountedDrives(context: Context): List<MountedDrive> {
        val seenPaths = LinkedHashSet<String>()
        val drives = mutableListOf<MountedDrive>()

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        if (storageManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            for (vol in storageManager.storageVolumes) {
                val dir = vol.directory ?: continue
                if (vol.state != Environment.MEDIA_MOUNTED && vol.state != Environment.MEDIA_MOUNTED_READ_ONLY) {
                    continue
                }
                val path = dir.absolutePath
                if (seenPaths.add(path)) {
                    val label = vol.getDescription(context)?.takeIf { it.isNotBlank() } ?: dir.name
                    val kind = if (vol.isRemovable) SourceKind.USB_DRIVE else SourceKind.LOCAL_FOLDER
                    drives += MountedDrive(
                        label = label,
                        path = path,
                        kind = kind,
                        isReadable = dir.exists() && dir.canRead()
                    )
                }
            }
        }

        // Also inspect /storage directly to catch any USB mount not listed by StorageManager
        val storageRoot = File("/storage")
        storageRoot.listFiles()?.forEach { dir ->
            if (!dir.isDirectory) return@forEach
            val name = dir.name
            if (name == "self" || name == "emulated" || name.startsWith(".")) return@forEach
            val path = dir.absolutePath
            if (seenPaths.add(path)) {
                drives += MountedDrive(
                    label = "USB Drive ($name)",
                    path = path,
                    kind = SourceKind.USB_DRIVE,
                    isReadable = dir.exists() && dir.canRead()
                )
            }
        }

        // Sort removable USB drives first
        return drives.sortedBy { if (it.kind == SourceKind.USB_DRIVE) 0 else 1 }
    }
}
