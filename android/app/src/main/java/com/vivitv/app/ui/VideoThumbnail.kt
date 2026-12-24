package com.vivitv.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.vivitv.core.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Memory + disk cached async thumbnail & embedded album art loader for Google TV.
 * - Extracts 16:9 video frames (with fallback to 0s sync frame + Android ThumbnailUtils)
 * - Extracts embedded cover art from FLAC/MP3/M4A audio files
 * - Uses 160ms settle debounce and 2-thread IO pool for silky 60fps TV scrolling
 */
object VideoThumbnailCache {
    private val memoryCache = LruCache<String, ImageBitmap>(180)
    private val failedKeys = HashSet<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val thumbDispatcher = Dispatchers.IO.limitedParallelism(2)

    fun getFromMemory(filePath: String, sizeBytes: Long): ImageBitmap? {
        return memoryCache.get(hashKey("$filePath|$sizeBytes"))
    }

    suspend fun load(
        context: Context,
        filePath: String,
        sizeBytes: Long,
        mediaType: MediaType
    ): ImageBitmap? {
        val key = hashKey("$filePath|$sizeBytes")
        memoryCache.get(key)?.let { return it }
        synchronized(failedKeys) {
            if (key in failedKeys) return null
        }

        // Brief settle delay so rapid D-pad scrolling doesn't saturate USB I/O
        delay(160)

        return withContext(thumbDispatcher) {
            memoryCache.get(key)?.let { return@withContext it }

            val cacheDir = File(context.cacheDir, "vivi_thumbs").apply { mkdirs() }
            val diskFile = File(cacheDir, "$key.jpg")

            // 1. Disk cache
            if (diskFile.exists() && diskFile.length() > 0L) {
                val bmp = BitmapFactory.decodeFile(diskFile.absolutePath)
                if (bmp != null) {
                    val img = bmp.asImageBitmap()
                    memoryCache.put(key, img)
                    return@withContext img
                }
            }

            val sourceFile = File(filePath)
            if (!sourceFile.exists() || !sourceFile.canRead()) return@withContext null

            val extracted: Bitmap? = if (mediaType == MediaType.AUDIO) {
                extractAudioCoverArt(filePath)
            } else {
                extractVideoFrame(sourceFile)
            }

            if (extracted != null) {
                runCatching {
                    FileOutputStream(diskFile).use { out ->
                        extracted.compress(Bitmap.CompressFormat.JPEG, 78, out)
                    }
                }
                val img = extracted.asImageBitmap()
                memoryCache.put(key, img)
                img
            } else {
                synchronized(failedKeys) { failedKeys.add(key) }
                null
            }
        }
    }

    private fun extractAudioCoverArt(filePath: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            val art = retriever.embeddedPicture ?: return null
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeByteArray(art, 0, art.size, opts)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractVideoFrame(sourceFile: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val fromRetriever: Bitmap? = try {
            retriever.setDataSource(sourceFile.absolutePath)
            val frameTimeUs = 15_000_000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 144)
                    ?: retriever.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_NEXT_SYNC, 256, 144)
            } else {
                retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_NEXT_SYNC)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }

        if (fromRetriever != null) return fromRetriever

        // Fallback to Android Q+ ThumbnailUtils for containers where MMR returned null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return runCatching {
                ThumbnailUtils.createVideoThumbnail(sourceFile, Size(256, 144), null)
            }.getOrNull()
        }
        return null
    }

    private fun hashKey(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

@Composable
fun MediaThumbnail(
    filePath: String,
    sizeBytes: Long,
    mediaType: MediaType,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(filePath, sizeBytes) {
        mutableStateOf(VideoThumbnailCache.getFromMemory(filePath, sizeBytes))
    }

    LaunchedEffect(filePath, sizeBytes, mediaType) {
        if (bitmap == null) {
            bitmap = VideoThumbnailCache.load(context, filePath, sizeBytes, mediaType)
        }
    }

    Box(
        modifier = modifier.background(Color(0xFF1A1E29)),
        contentAlignment = Alignment.Center
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = if (mediaType == MediaType.AUDIO) "🎵" else "🎬",
                fontSize = 22.sp
            )
        }
    }
}
