package dev.bastion.app.ui.works

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import dev.bastion.app.domain.SharedFile
import dev.bastion.app.domain.works.MAX_FILE_BYTES
import dev.bastion.app.domain.works.PickedFile
import dev.bastion.feature.works.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Enough to read small print; more only makes the upload and the reading slower. */
private const val MAX_SIDE = 2048

/** What is kept with the expense, and what the AI is sent. */
internal class Invoice(val file: PickedFile, val picture: ByteArray)

/** A picked picture or PDF. The original file is kept; the AI gets an upright JPEG. */
internal suspend fun pickedInvoice(context: Context, uri: Uri): kotlin.Pair<Invoice?, Notice?> {
    val (files, error) = readPicked(context, listOf(uri))
    val file = files.singleOrNull()
    if (file != null && file.name.endsWith(".pdf", ignoreCase = true)) {
        return Invoice(file, file.data) to null
    }
    val jpeg = uprightJpeg(context, uri)
        ?: return null to (error ?: Notice(R.string.works_file_unreadable))
    // A picture too large to keep is kept in the smaller form.
    val kept = file ?: PickedFile("invoice.jpg", jpeg)
    return Invoice(kept, jpeg) to null
}

/** The same, for a file another app shared. */
internal suspend fun sharedInvoice(context: Context, shared: SharedFile): Invoice? {
    if (shared.isPdf) {
        val file = PickedFile(shared.name, shared.data)
        return Invoice(file, shared.data)
    }
    val copy = File.createTempFile("shared", null, context.cacheDir)
    try {
        withContext(Dispatchers.IO) { copy.writeBytes(shared.data) }
        val jpeg = uprightJpeg(context, Uri.fromFile(copy)) ?: return null
        val kept = if (shared.data.size <= MAX_FILE_BYTES) PickedFile(shared.name, shared.data)
        else PickedFile("invoice.jpg", jpeg)
        return Invoice(kept, jpeg)
    } catch (e: IOException) {
        return null
    } finally {
        copy.delete()
    }
}

/** A photo just taken: the smaller JPEG is both kept and read. */
internal suspend fun takenInvoice(context: Context, uri: Uri, name: String): Invoice? =
    uprightJpeg(context, uri)?.let { Invoice(PickedFile(name, it), it) }

/** Turned as the camera held it and at most [MAX_SIDE] wide or high; null when unreadable. */
private suspend fun uprightJpeg(context: Context, uri: Uri): ByteArray? =
    withContext(Dispatchers.IO) {
        try {
            fun open() = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Cannot open")
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, size) }
            var sample = 1
            while (max(size.outWidth, size.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = open().use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@withContext null
            val turn = open().use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
            val scale = minOf(1f, MAX_SIDE.toFloat() / max(bitmap.width, bitmap.height))
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postRotate(turn)
            }
            val upright = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true,
            )
            val out = ByteArrayOutputStream()
            upright.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray().takeIf { it.size in 1..MAX_FILE_BYTES }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }
