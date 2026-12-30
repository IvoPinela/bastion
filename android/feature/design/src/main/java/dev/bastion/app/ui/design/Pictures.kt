package dev.bastion.app.ui.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import dev.bastion.app.domain.design.DesignException
import dev.bastion.app.domain.design.MAX_UPLOAD_BYTES
import dev.bastion.app.domain.design.Problem
import dev.bastion.app.usecase.design.PlanFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

internal const val MAX_PLAN_SIDE = 2000
internal const val MAX_PHOTO_VIEW_SIDE = 1600
private const val MAX_PHOTO_SIDE = 2560

internal class BadFileException : Exception()

/** A PDF goes as it is, with its first page drawn; a picture is redrawn as JPEG. */
internal fun readPlanFile(context: Context, uri: Uri): PlanFile {
    val name = displayName(context, uri) ?: "floor_plan"
    val start = open(context, uri).use { input ->
        val head = ByteArray(5)
        val count = input.read(head)
        head.copyOf(max(count, 0))
    }
    if (!start.contentEquals("%PDF-".toByteArray())) {
        return readPicture(context, uri, name, MAX_PLAN_SIDE)
    }
    val data = open(context, uri).use { readLimited(it) }
    val page = renderPdf(context, data) ?: throw BadFileException()
    val png = png(page)
    page.recycle()
    val pdfName = if (name.endsWith(".pdf", ignoreCase = true)) name else "$name.pdf"
    return PlanFile(pdfName, data, png)
}

internal fun readPhotoFile(context: Context, uri: Uri): PlanFile =
    readPicture(context, uri, displayName(context, uri) ?: "photo", MAX_PHOTO_SIDE)

/** Only the pixels are sent: the location and every other EXIF field are gone. */
private fun readPicture(context: Context, uri: Uri, name: String, maxSide: Int): PlanFile {
    val picture = decode(maxSide) { open(context, uri) } ?: throw BadFileException()
    val out = ByteArrayOutputStream()
    val written = picture.compress(Bitmap.CompressFormat.JPEG, 88, out)
    picture.recycle()
    if (!written) throw BadFileException()
    if (out.size() > MAX_UPLOAD_BYTES) throw DesignException(Problem.TOO_LARGE)
    return PlanFile(name.substringBeforeLast('.') + ".jpg", out.toByteArray())
}

internal fun decodePicture(data: ByteArray, maxSide: Int): Bitmap? =
    decode(maxSide) { data.inputStream() }

/** Upright, on white and no larger than [maxSide]; null when it is not a picture. */
private fun decode(maxSide: Int, open: () -> InputStream): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    val longest = max(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return null
    var sample = 1
    while (longest / (sample * 2) >= maxSide) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = open().use { BitmapFactory.decodeStream(it, null, options) } ?: return null

    val matrix = Matrix()
    val scale = minOf(1f, maxSide.toFloat() / max(decoded.width, decoded.height))
    matrix.postScale(scale, scale)
    orient(matrix, open)
    var picture = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    if (picture !== decoded) decoded.recycle()
    // JPEG has no transparency, and plans with a clear ground need white to be read.
    if (picture.hasAlpha()) {
        val flat = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(picture, 0f, 0f, null)
        }
        picture.recycle()
        picture = flat
    }
    return picture
}

private fun orient(matrix: Matrix, open: () -> InputStream) {
    val orientation = try {
        open().use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    } catch (e: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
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

/** The first page on white, or null when the file is damaged or protected. */
internal fun renderPdf(context: Context, data: ByteArray): Bitmap? {
    // PdfRenderer needs a file it can seek in.
    val file = File.createTempFile("plan-", ".pdf", context.cacheDir)
    return try {
        file.writeBytes(data)
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val renderer = PdfRenderer(descriptor)
            try {
                val page = renderer.openPage(0)
                try {
                    val scale = MAX_PLAN_SIDE.toFloat() / max(page.width, page.height)
                    val bitmap = Bitmap.createBitmap(
                        max(1, (page.width * scale).roundToInt()),
                        max(1, (page.height * scale).roundToInt()),
                        Bitmap.Config.ARGB_8888,
                    )
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                } finally {
                    page.close()
                }
            } finally {
                renderer.close()
            }
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    } finally {
        file.delete()
    }
}

private fun png(bitmap: Bitmap): ByteArray {
    val out = ByteArrayOutputStream()
    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw BadFileException()
    return out.toByteArray()
}

private fun open(context: Context, uri: Uri): InputStream =
    context.contentResolver.openInputStream(uri) ?: throw BadFileException()

private fun readLimited(input: InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > MAX_UPLOAD_BYTES) throw DesignException(Problem.TOO_LARGE)
        out.write(buffer, 0, count)
    }
}

private fun displayName(context: Context, uri: Uri): String? =
    context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        ?.takeLast(200)
        ?.takeIf { it.isNotBlank() }
