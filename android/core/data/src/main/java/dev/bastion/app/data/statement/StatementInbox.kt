package dev.bastion.app.data.statement

import dev.bastion.app.data.RepositoryException
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The notification that a statement was read, so that the screen showing it can remove it. */
const val STATEMENT_NOTICE = 7301

sealed interface StatementReading {
    data object None : StatementReading
    data object Reading : StatementReading
    /** Lines to check; empty when no payment was found. Nothing is saved yet. */
    data class Ready(val text: String) : StatementReading
    data class Failed(val message: String) : StatementReading
}

/** [owner] is the account that asked; others must not see the reading. */
data class KeptReading(val owner: String?, val reading: StatementReading)

/** Runs the reading outside the screens, also with the app closed. */
interface StatementScheduler {
    fun schedule()
    fun cancel()
}

/**
 * One screenshot of a statement and what was read on it, in private storage, so that
 * leaving the screen or closing the app loses nothing.
 */
class StatementInbox(private val folder: File, private val scheduler: StatementScheduler) {
    private fun file(name: String) = File(folder, name)

    private fun text(name: String): String? = try {
        file(name).takeIf { it.isFile }?.readText()
    } catch (e: IOException) {
        null
    }

    private val mutable = MutableStateFlow(load())
    val state: StateFlow<KeptReading> = mutable.asStateFlow()

    private fun load(): KeptReading {
        val owner = text("owner")
        val reading = when {
            owner == null -> StatementReading.None
            file("image").isFile -> StatementReading.Reading
            else -> text("lines")?.let(StatementReading::Ready)
                ?: text("problem")?.let(StatementReading::Failed)
                ?: StatementReading.None
        }
        return KeptReading(owner, reading)
    }

    /** Replaces whatever was there. */
    @Synchronized
    fun submit(owner: String, image: ByteArray) {
        scheduler.cancel()
        folder.deleteRecursively()
        try {
            if (!folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot keep the file")
            file("owner").writeText(owner)
            file("id").writeText(UUID.randomUUID().toString())
            file("image").writeBytes(image)
        } catch (e: IOException) {
            folder.deleteRecursively()
            mutable.value = KeptReading(owner, StatementReading.Failed(e.message.orEmpty()))
            return
        }
        mutable.value = load()
        scheduler.schedule()
    }

    private fun finish(id: String, name: String, value: String): StatementReading? {
        // Cancelled or replaced while it was being read: the answer is dropped.
        if (text("id") != id || !file("image").isFile) return null
        file(name).writeText(value)
        file("image").delete()
        mutable.value = load()
        return mutable.value.reading
    }

    /** What to tell the owner, or null when there is nothing to tell. */
    suspend fun run(owner: String, read: suspend (ByteArray) -> String): StatementReading? {
        val id: String
        val image: ByteArray
        synchronized(this) {
            if (text("owner") != owner) {
                clear()
                return null
            }
            id = text("id") ?: return null
            if (!file("image").isFile) return null
            image = file("image").readBytes()
        }
        return try {
            val lines = read(image)
            synchronized(this) { finish(id, "lines", lines) }
        } catch (e: RepositoryException) {
            synchronized(this) { finish(id, "problem", e.message.orEmpty()) }
        }
    }

    /** The reading could not even start, for example without the server. */
    @Synchronized
    fun failed(message: String): StatementReading? = finish(text("id").orEmpty(), "problem", message)

    @Synchronized
    fun clear() {
        scheduler.cancel()
        folder.deleteRecursively()
        mutable.value = KeptReading(null, StatementReading.None)
    }
}
