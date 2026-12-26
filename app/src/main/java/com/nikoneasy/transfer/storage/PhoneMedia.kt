package com.nikoneasy.transfer.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.database.ContentObserver
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

internal data class PhoneMedia(val uri: Uri, val name: String, val mime: String, val added: Long, val size: Long) {
    val day: LocalDate get() = Instant.ofEpochSecond(added).atZone(ZoneId.systemDefault()).toLocalDate()
}

private val collections = listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)

internal fun ContentResolver.chirpDownloads(packageName: String) = callbackFlow {
    val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) { trySend(Unit) }
    }
    collections.forEach { registerContentObserver(it, true, observer) }
    trySend(Unit)
    awaitClose { unregisterContentObserver(observer) }
}.conflate().map {
    val projection = arrayOf(MediaColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.MIME_TYPE, MediaColumns.DATE_ADDED, MediaColumns.SIZE)
    val where = "${MediaColumns.IS_PENDING}=0 AND ${MediaColumns.OWNER_PACKAGE_NAME}=? AND " +
        "${MediaColumns.RELATIVE_PATH} IN (?,?,?,?)"
    val args = arrayOf(packageName, "Pictures/ChirpLink/", "DCIM/ChirpLink/", "Pictures/NikonD5600/", "DCIM/NikonD5600/")
    buildList {
        for (collection in collections) {
            query(collection, projection, where, args, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    add(PhoneMedia(ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        cursor.getString(1), cursor.getString(2) ?: "application/octet-stream", cursor.getLong(3), cursor.getLong(4)))
                }
            }
        }
    }.sortedByDescending { it.added }
}.flowOn(Dispatchers.IO)
