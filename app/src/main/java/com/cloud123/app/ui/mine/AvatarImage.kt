package com.cloud123.app.ui.mine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/** 头像上传载荷：与鸿蒙 prepareAvatarImage 同口径，居中裁方图后压到 200KB 内 JPEG。 */
data class AvatarPayload(
    val data: ByteArray,
    val fileName: String,
    val contentType: String,
)

fun prepareAvatar(context: Context, uri: Uri): AvatarPayload? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val oriented = applyExifOrientation(decoded, orientation)

    var squared: Bitmap? = null
    var scaled: Bitmap? = null
    try {
        val side = min(oriented.width, oriented.height)
        val left = (oriented.width - side) / 2
        val top = (oriented.height - side) / 2
        squared = Bitmap.createBitmap(oriented, left, top, side, side)
        scaled = if (side > 512) Bitmap.createScaledBitmap(squared, 512, 512, true) else squared

        var quality = 90
        var bytes: ByteArray
        while (true) {
            val output = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
            bytes = output.toByteArray()
            if (bytes.size <= 200 * 1024 || quality <= 40) break
            quality -= 10
        }
        return AvatarPayload(bytes, "avatar.jpg", "image/jpeg")
    } finally {
        if (scaled != null && scaled !== squared && scaled !== oriented && scaled !== decoded) scaled.recycle()
        if (squared != null && squared !== oriented && squared !== decoded) squared.recycle()
        if (oriented !== decoded) oriented.recycle()
        decoded.recycle()
    }
}

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
        else -> return bitmap
    }
    return runCatching { Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true) }
        .getOrDefault(bitmap)
}
