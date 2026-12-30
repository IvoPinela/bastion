package dev.bastion.app.ui.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.max

/** The server and the storage bucket enforce the same limit. */
internal const val MAX_UPLOAD_BYTES = 10 * 1024 * 1024
private const val MAX_SIDE = 2560
private const val CAMERA_FOLDER = "camera"
private const val STALE_MILLIS = 60 * 60 * 1000L

internal class TooLargeException : Exception()
internal class BadTypeException : Exception()

internal class Upload(val name: String, val data: ByteArray)

internal fun newCameraFile(context: Context): File {
    val folder = File(context.cacheDir, CAMERA_FOLDER).apply { mkdirs() }
    return File.createTempFile("photo-", ".jpg", folder)
}

/** Removes photos left behind when the app was closed while the camera was open. */
internal fun clearStaleCameraFiles(context: Context) {
    val limit = System.currentTimeMillis() - STALE_MILLIS
    File(context.cacheDir, CAMERA_FOLDER).listFiles()
        ?.filter { it.lastModified() < limit }
        ?.forEach { it.delete() }
}

/**
 * Redraws a picture as JPEG, no larger than [MAX_SIDE]. Only the pixels are kept, so the
 * location and every other EXIF field are gone; the orientation is applied to the pixels.
 */
internal fun readPhoto(context: Context, uri: Uri, name: String): Upload {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open(context, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = max(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) throw BadTypeException()

    var sample = 1
    while (longest / (sample * 2) >= MAX_SIDE) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = open(context, uri).use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw BadTypeException()

    val matrix = Matrix()
    val scale = minOf(1f, MAX_SIDE.toFloat() / max(decoded.width, decoded.height))
    matrix.postScale(scale, scale)
    orient(matrix, orientation(context, uri))
    var picture = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    if (picture !== decoded) decoded.recycle()

    // JPEG has no transparency: without a white ground it would turn black.
    if (picture.hasAlpha()) {
        val flat = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(picture, 0f, 0f, null)
        }
        picture.recycle()
        picture = flat
    }

    val out = ByteArrayOutputStream()
    val written = picture.compress(Bitmap.CompressFormat.JPEG, 85, out)
    picture.recycle()
    if (!written) throw BadTypeException()
    if (out.size() > MAX_UPLOAD_BYTES) throw TooLargeException()
    return Upload(name.substringBeforeLast('.') + ".jpg", out.toByteArray())
}

/** A PDF is sent as it is, after checking its first bytes and its size. */
internal fun readPdf(context: Context, uri: Uri): Upload {
    val data = open(context, uri).use { readLimited(it) }
    if (!data.copyOfRange(0, minOf(5, data.size)).contentEquals("%PDF-".toByteArray())) {
        throw BadTypeException()
    }
    return Upload(displayName(context, uri) ?: "document.pdf", data)
}

internal fun displayName(context: Context, uri: Uri): String? =
    context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        ?.takeLast(200)
        ?.takeIf { it.isNotBlank() }

private fun open(context: Context, uri: Uri): InputStream =
    context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the file")

private fun readLimited(input: InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > MAX_UPLOAD_BYTES) throw TooLargeException()
        out.write(buffer, 0, count)
    }
}

/** A picture without readable EXIF is taken as upright. */
private fun orientation(context: Context, uri: Uri): Int =
    try {
        open(context, uri).use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    } catch (e: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

private fun orient(matrix: Matrix, orientation: Int) {
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
    }
}
