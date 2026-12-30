package com.snowline.skitracker.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.media.ExifInterface
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.snowline.skitracker.ui.components.ImageMemoryCache
import java.io.File
import java.util.UUID

/**
 * Manages durable internal storage and OOM-safe downsampled decoding for ski-day photos
 * captured via the camera or chosen from the gallery.
 */
object PhotoStorageHelper {

    private const val PHOTOS_DIR = "photos"

    fun createCameraPhotoTarget(context: Context): Pair<File, Uri> {
        val dir = File(context.filesDir, PHOTOS_DIR).apply { mkdirs() }
        val file = File(dir, "snowline_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
        val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to contentUri
    }

    fun copyGalleryUriToInternal(context: Context, sourceUri: Uri): String? = runCatching {
        val dir = File(context.filesDir, PHOTOS_DIR).apply { mkdirs() }
        val dest = File(dir, "snowline_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            dest.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: return null
        if (dest.length() <= 0L) {
            dest.delete()
            return null
        }
        Uri.fromFile(dest).toString()
    }.getOrNull()

    fun deleteInternalPhotoIfOwned(context: Context, uriString: String) {
        runCatching {
            val uri = uriString.toUri()
            if (uri.scheme == "file") {
                val path = uri.path ?: return
                val file = File(path)
                val photosDir = File(context.filesDir, PHOTOS_DIR).canonicalPath
                if (file.canonicalPath.startsWith(photosDir) && file.exists()) {
                    file.delete()
                }
            }
        }
    }

    fun loadLocalPhotoBitmap(context: Context, uriString: String, maxDimPx: Int): Bitmap? = runCatching {
        val cacheKey = "local_${uriString}_$maxDimPx"
        ImageMemoryCache.get(cacheKey)?.let { return it }

        val uri = uriString.toUri()
        val openStream = {
            if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null

        val rotationDeg = readExifRotationDegrees(context, uri)
        val rotated = if (rotationDeg != 0f) {
            val m = Matrix().apply { postRotate(rotationDeg) }
            val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            if (r !== decoded) decoded.recycle()
            r
        } else {
            decoded
        }

        ImageMemoryCache.put(cacheKey, rotated)
        rotated
    }.getOrNull()

    private fun readExifRotationDegrees(context: Context, uri: Uri): Float = runCatching {
        val orientation = if (uri.scheme == "file" && uri.path != null) {
            ExifInterface(uri.path!!).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } else {
            ExifInterface.ORIENTATION_NORMAL
        }
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)
}
