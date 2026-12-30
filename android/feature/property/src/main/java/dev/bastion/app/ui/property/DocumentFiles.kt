package dev.bastion.app.ui.property

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import dev.bastion.app.domain.property.MAX_DOCUMENT_BYTES
import dev.bastion.app.domain.property.isPdf
import dev.bastion.feature.property.R
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.max

private const val MAX_SIDE = 2560

private fun open(context: Context, uri: Uri): InputStream =
    context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the file")

private fun displayName(context: Context, uri: Uri): String? =
    context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        ?.takeLast(200)
        ?.takeIf { it.isNotBlank() }

/**
 * A PDF is sent as it is. A photo is redrawn as JPEG, so that its location and every
 * other EXIF field stay on the phone.
 */
internal fun readDocument(context: Context, uri: Uri): PickedFile {
    val name = displayName(context, uri) ?: "document"
    val head = ByteArray(5)
    val read = open(context, uri).use { it.read(head) }
    if (read == head.size && isPdf(head)) {
        return PickedFile(name, open(context, uri).use { readLimited(it) })
    }
    return PickedFile(name.substringBeforeLast('.') + ".jpg", readPhoto(context, uri))
}

private fun readLimited(input: InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > MAX_DOCUMENT_BYTES) {
            throw FileProblem(R.string.property_file_too_large)
        }
        out.write(buffer, 0, count)
    }
}

private fun readPhoto(context: Context, uri: Uri): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open(context, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = max(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) throw FileProblem(R.string.property_file_bad_type)

    var sample = 1
    while (longest / (sample * 2) >= MAX_SIDE) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = open(context, uri).use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw FileProblem(R.string.property_file_bad_type)

    val matrix = Matrix()
    val scale = minOf(1f, MAX_SIDE.toFloat() / max(decoded.width, decoded.height))
    matrix.postScale(scale, scale)
    orient(matrix, orientation(context, uri))
    val turned = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    // JPEG has no transparency: without a white ground it would turn black.
    val flat = Bitmap.createBitmap(turned.width, turned.height, Bitmap.Config.ARGB_8888)
    Canvas(flat).apply {
        drawColor(Color.WHITE)
        drawBitmap(turned, 0f, 0f, null)
    }
    val out = ByteArrayOutputStream()
    val written = flat.compress(Bitmap.CompressFormat.JPEG, 85, out)
    flat.recycle()
    if (turned !== decoded) turned.recycle()
    decoded.recycle()
    if (!written) throw FileProblem(R.string.property_file_bad_type)
    if (out.size() > MAX_DOCUMENT_BYTES) throw FileProblem(R.string.property_file_too_large)
    return out.toByteArray()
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
