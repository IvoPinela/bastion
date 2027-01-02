package dev.bastion.app.data

import dev.bastion.app.domain.SharedFile
import java.io.File
import java.io.IOException

private const val KEPT_MILLIS = 60 * 60 * 1000L

/**
 * The file another app shared, kept in private storage until the owner says what it is.
 * One at a time; forgotten after an hour so that it does not turn up as a surprise.
 */
class SharedInbox(private val folder: File, private val now: () -> Long = System::currentTimeMillis) {
    @Synchronized
    fun put(file: SharedFile) {
        clear()
        if (!folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot keep the file")
        File(folder, "data").writeBytes(file.data)
        File(folder, "name").writeText(file.name)
        File(folder, "at").writeText(now().toString())
    }

    @Synchronized
    fun peek(): SharedFile? {
        val file = try {
            val at = File(folder, "at").readText().toLong()
            if (now() - at > KEPT_MILLIS) null
            else SharedFile(File(folder, "name").readText(), File(folder, "data").readBytes())
        } catch (e: IOException) {
            null
        } catch (e: NumberFormatException) {
            null
        }
        if (file == null) clear()
        return file
    }

    @Synchronized
    fun clear() {
        folder.deleteRecursively()
    }
}
