package com.vistra.app.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MediaEntry(val uri: Uri, val video: Boolean, val date: Long, val name: String)

object MediaStoreUtil {
    val tabs = listOf("Photos", "Videos", "360", "360 Video", "Imported")

    private fun load(ctx: Context, video: Boolean, path: String): List<MediaEntry> {
        val coll = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val out = ArrayList<MediaEntry>()
        ctx.contentResolver.query(
            coll,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED),
            MediaStore.MediaColumns.RELATIVE_PATH + "=?", arrayOf(path),
            MediaStore.MediaColumns.DATE_ADDED + " DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(MediaEntry(ContentUris.withAppendedId(coll, c.getLong(0)), video, c.getLong(2), c.getString(1) ?: ""))
            }
        }
        return out
    }

    fun query(ctx: Context, tab: Int): List<MediaEntry> = when (tab) {
        0 -> load(ctx, false, "Pictures/Vistra/")
        1 -> load(ctx, true, "Movies/Vistra/")
        2 -> load(ctx, false, "Pictures/Vistra/360/")
        3 -> load(ctx, true, "Movies/Vistra/360/")
        else -> (load(ctx, false, "Pictures/Vistra/Imported/") + load(ctx, true, "Movies/Vistra/Imported/")).sortedByDescending { it.date }
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun saveJpeg(ctx: Context, bytes: ByteArray, relPath: String, prefix: String): Uri? {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${prefix}_${stamp()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return null
        return try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IllegalStateException("no stream")
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            ctx.contentResolver.delete(uri, null, null); null
        }
    }

    /** Copies a picked image/video into the Vistra "Imported" album. */
    fun importFrom(ctx: Context, src: Uri): Uri? {
        val mime = ctx.contentResolver.getType(src) ?: return null
        val video = mime.startsWith("video")
        if (!video && !mime.startsWith("image")) return null
        val ext = if (video) "mp4" else "jpg"
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMPORT_${stamp()}.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/Vistra/Imported" else "Pictures/Vistra/Imported")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val coll = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = ctx.contentResolver.insert(coll, v) ?: return null
        return try {
            ctx.contentResolver.openInputStream(src)!!.use { i -> ctx.contentResolver.openOutputStream(uri)!!.use { o -> i.copyTo(o) } }
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            ctx.contentResolver.delete(uri, null, null); null
        }
    }
}
