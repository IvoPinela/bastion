package dev.bastion.app.ui.works

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.bastion.app.domain.works.MAX_FILE_BYTES
import dev.bastion.app.domain.works.PickedFile
import dev.bastion.app.domain.works.isUploadable
import dev.bastion.feature.works.R
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val PICKABLE_TYPES = arrayOf(
    "application/pdf", "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif",
)

private val EXTENSION_OF = mapOf(
    "application/pdf" to "pdf", "image/jpeg" to "jpg", "image/png" to "png",
    "image/webp" to "webp", "image/heic" to "heic", "image/heif" to "heif",
)

/** The files chosen with the system picker, and why one of them was left out. */
internal suspend fun readPicked(context: Context, uris: List<Uri>): kotlin.Pair<List<PickedFile>, Notice?> =
    withContext(Dispatchers.IO) {
        val files = mutableListOf<PickedFile>()
        var error: Notice? = null
        for (uri in uris) {
            try {
                val name = fileName(context, uri)
                val data = read(context, uri)
                if (data != null && isUploadable(name, data.size)) files += PickedFile(name, data)
                else error = Notice(R.string.works_file_refused, name)
            } catch (e: IOException) {
                error = Notice(R.string.works_file_unreadable)
            } catch (e: SecurityException) {
                error = Notice(R.string.works_file_unreadable)
            }
        }
        files to error
    }

private fun fileName(context: Context, uri: Uri): String {
    val shown = context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        ?: "invoice"
    if ('.' in shown) return shown
    val extension = EXTENSION_OF[context.contentResolver.getType(uri)] ?: return shown
    return "$shown.$extension"
}

/** Null when the file is larger than the server accepts. */
private fun read(context: Context, uri: Uri): ByteArray? {
    val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open")
    return stream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() <= MAX_FILE_BYTES) {
            val count = input.read(buffer)
            if (count < 0) return@use out.toByteArray()
            out.write(buffer, 0, count)
        }
        null
    }
}
