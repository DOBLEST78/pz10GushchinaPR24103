package com.example.pz10gushchinapr24103

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MediaEntry(
    val id: Long,
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val dateAdded: Long,
    val mimeType: String
)

suspend fun loadMedia(context: Context): List<MediaEntry> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val result = mutableListOf<MediaEntry>()
    val collections = listOf(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true
    )
    val projection = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.MediaColumns.VOLUME_NAME
    )
    for ((collection, isVideo) in collections) {
        try {
            resolver.query(collection, projection, null, null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val volume = cursor.getString(4) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                    val itemCollection = if (isVideo) MediaStore.Video.Media.getContentUri(volume)
                        else MediaStore.Images.Media.getContentUri(volume)
                    result.add(MediaEntry(id, ContentUris.withAppendedId(itemCollection, id),
                        cursor.getString(1) ?: "Медиафайл", isVideo, cursor.getLong(2),
                        cursor.getString(3) ?: if (isVideo) "video/mp4" else "image/jpeg"))
                }
            }
        } catch (_: SecurityException) {
        }
    }
    result.sortedByDescending { it.dateAdded }
}

suspend fun saveMedia(context: Context, source: Uri, name: String, mime: String, isVideo: Boolean): Uri =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = if (isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH,
                if (isVideo) Environment.DIRECTORY_MOVIES + "/MyGallery" else Environment.DIRECTORY_PICTURES + "/MyGallery")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val destination = resolver.insert(collection, values) ?: error("Не удалось создать файл")
        try {
            resolver.openInputStream(source).use { input ->
                checkNotNull(input) { "Не удалось прочитать файл" }
                resolver.openOutputStream(destination).use { output ->
                    checkNotNull(output) { "Не удалось записать файл" }
                    input.copyTo(output)
                }
            }
            resolver.update(destination, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            destination
        } catch (e: Exception) {
            resolver.delete(destination, null, null)
            throw e
        }
    }
