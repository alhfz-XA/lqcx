package com.velora.camera.storage

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MediaStoreSaver(private val context: Context) {
    fun saveJpeg(bytes: ByteArray): String? {
        val name = "VELORA_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/VeloraCamera")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = context.contentResolver.insert(collection, values) ?: return null
        try {
            val stream = context.contentResolver.openOutputStream(uri, "w")
                ?: throw IllegalStateException("Storage stream unavailable")
            stream.use { it.write(bytes) }
            if (Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
            }
            return uri.toString()
        } catch (error: Exception) {
            try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            throw error
        }
    }

    fun saveVideo(file: java.io.File): String? {
        val name = "VELORA_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/VeloraCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            val output = context.contentResolver.openOutputStream(uri, "w")
                ?: throw IllegalStateException("Video storage stream unavailable")
            output.use { out -> file.inputStream().use { input -> input.copyTo(out, 64 * 1024) } }
            if (Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
            }
            return uri.toString()
        } catch (error: Exception) {
            try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            throw error
        }
    }
}
