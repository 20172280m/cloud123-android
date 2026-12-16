package com.cloud123.app.ui.mine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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

    val side = min(decoded.width, decoded.height)
    val left = (decoded.width - side) / 2
    val top = (decoded.height - side) / 2
    val squared = Bitmap.createBitmap(decoded, left, top, side, side)
    val scaled = if (side > 512) Bitmap.createScaledBitmap(squared, 512, 512, true) else squared

    var quality = 90
    var bytes: ByteArray
    while (true) {
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
        bytes = output.toByteArray()
        if (bytes.size <= 200 * 1024 || quality <= 40) break
        quality -= 10
    }
    if (scaled !== squared) scaled.recycle()
    if (squared !== decoded) squared.recycle()
    decoded.recycle()
    return AvatarPayload(bytes, "avatar.jpg", "image/jpeg")
}
