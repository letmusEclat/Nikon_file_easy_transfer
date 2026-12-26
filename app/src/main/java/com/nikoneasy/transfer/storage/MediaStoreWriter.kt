package com.nikoneasy.transfer.storage

import android.content.ContentValues
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.ObjectKind
import com.nikoneasy.ptpip.PtpIpClient
import com.nikoneasy.ptpip.isMedia
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaStoreWriter(private val context: Context) {
    suspend fun download(
        client: PtpIpClient,
        item: CameraObject,
        destination: String,
        progress: (Long, Long) -> Unit
    ): Uri = withContext(Dispatchers.IO) {
        require(item.isMedia)
        val resolver = context.contentResolver
        val collection = when (item.kind) {
            ObjectKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val mime = when (item.kind) {
            ObjectKind.JPEG -> "image/jpeg"
            ObjectKind.RAW -> "image/x-nikon-nef"
            ObjectKind.VIDEO -> if (item.fileName.endsWith(".mp4", true)) "video/mp4" else "video/quicktime"
            ObjectKind.OTHER -> "application/octet-stream"
        }
        val album = if (destination == "ChirpLink") "ChirpLink" else "NikonD5600"
        val root = if (item.kind == ObjectKind.VIDEO || destination == "DCIM") "DCIM" else "Pictures"
        val path = "$root/$album/"
        findExisting(collection, item, path)?.let { return@withContext it }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("No se pudo crear el archivo en MediaStore")
        try {
            resolver.openOutputStream(uri, "w")?.use { output ->
                client.downloadObject(item.handle, output, item.size, progress)
            } ?: error("No se pudo abrir el archivo de destino")
            ensureActive()
            val published = resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            check(published == 1) { "No se pudo publicar la descarga" }
            uri
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    private fun findExisting(collection: Uri, item: CameraObject, path: String): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.SIZE}=? AND ${MediaStore.MediaColumns.IS_PENDING}=0 AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        val arguments = arrayOf(item.fileName, item.size.toString(), path)
        return context.contentResolver.query(collection, projection, selection, arguments, null)?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }
    }
}

