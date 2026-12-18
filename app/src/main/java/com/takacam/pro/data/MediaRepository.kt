package com.takacam.pro.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.takacam.pro.model.RecordedClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MediaRepository(private val context: Context) {

    // Memory cache (~16 MB) for fast gallery & HUD thumbnail display
    private val thumbCache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun loadTakaCamClips(): List<RecordedClip> = withContext(Dispatchers.IO) {
        val clips = mutableListOf<RecordedClip>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DATE_ADDED
        )

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("DCIM/TakaCam%")
        } else {
            @Suppress("DEPRECATION")
            selection = "${MediaStore.Video.Media.DATA} LIKE ?"
            selectionArgs = arrayOf("%DCIM/TakaCam%")
        }

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val sizeBytes = cursor.getLong(sizeCol)
                    // Skip incomplete/empty 0-byte pending files
                    if (sizeBytes <= 0L) continue
                    clips.add(
                        RecordedClip(
                            id = id,
                            uri = uri,
                            displayName = cursor.getString(nameCol) ?: "TakaCam_$id.mp4",
                            durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                            sizeBytes = sizeBytes,
                            width = cursor.getInt(wCol).coerceAtLeast(0),
                            height = cursor.getInt(hCol).coerceAtLeast(0),
                            dateAddedSec = cursor.getLong(dateCol).coerceAtLeast(0L)
                        )
                    )
                }
            }
        }

        clips
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? {
        val key = uri.toString()
        thumbCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val bitmap = withContext(Dispatchers.IO) {
            // API 29+: fast system ContentResolver.loadThumbnail
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val loaded = runCatching {
                    context.contentResolver.loadThumbnail(uri, Size(360, 240), null)
                }.getOrNull()
                if (loaded != null) return@withContext loaded
            }

            // Fallback (API 26-28 or if loadThumbnail failed): MediaMetadataRetriever
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        if (bitmap != null && !bitmap.isRecycled) {
            thumbCache.put(key, bitmap)
        }
        return bitmap
    }

    fun evictThumbnail(uri: Uri) {
        thumbCache.remove(uri.toString())
    }

    companion object {
        fun formatDurationMs(durationMs: Long): String {
            val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L).toInt()
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format("%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format("%d:%02d", minutes, seconds)
            }
        }

        fun formatPlayerTimecode(positionMs: Long): String {
            val totalSeconds = (positionMs.coerceAtLeast(0L) / 1000L).toInt()
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return String.format("%02d:%02d", minutes, seconds)
        }

        fun formatFileSize(bytes: Long): String {
            val b = bytes.coerceAtLeast(0L).toDouble()
            return when {
                b >= 1024.0 * 1024.0 * 1024.0 -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
                b >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
                b >= 1024.0 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
                else -> "${bytes.coerceAtLeast(0L)} B"
            }
        }

        fun formatDateShort(dateAddedSec: Long): String {
            if (dateAddedSec <= 0L) return ""
            val fmt = SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault())
            return fmt.format(Date(dateAddedSec * 1000L))
        }
    }
}
