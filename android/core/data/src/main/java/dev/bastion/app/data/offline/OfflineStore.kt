package dev.bastion.app.data.offline

import dev.bastion.app.data.CachedRead
import dev.bastion.app.data.ReadCache
import dev.bastion.app.domain.offline.PendingExpense
import dev.bastion.app.domain.offline.PendingSpending
import dev.bastion.app.domain.offline.PendingWorks
import dev.bastion.app.domain.works.ExpenseLine
import dev.bastion.app.domain.works.LineKind
import dev.bastion.app.domain.works.NewExpense
import dev.bastion.app.domain.works.PickedFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.LocalDate

private const val FORMAT = 1

/**
 * Saved answers and expenses waiting to be sent, as plain files under [root], which
 * must be private to the app and left out of backups. Each owner (a person on a
 * server) has a folder of their own. No password or token is ever written here.
 */
class OfflineStore(private val root: File, private val now: () -> Long = System::currentTimeMillis) :
    ReadCache {

    private fun hash(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun folder(owner: String) = File(root, hash(owner))
    private fun reads(owner: String) = File(folder(owner), "reads")
    private fun queue(owner: String) = File(folder(owner), "queue")
    private fun remembered(address: String) = File(root, "user-" + hash(address))

    /** Written whole or not at all. */
    private fun write(file: File, content: (DataOutputStream) -> Unit) {
        val parent = checkNotNull(file.parentFile)
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create $parent")
        val part = File(parent, file.name + ".part")
        part.outputStream().use { raw ->
            val out = DataOutputStream(raw.buffered())
            content(out)
            out.flush()
            raw.fd.sync()
        }
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE)
    }

    private fun <T> read(file: File, content: (DataInputStream) -> T): T? = try {
        if (!file.isFile) null
        else DataInputStream(file.inputStream().buffered()).use(content)
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        null // Damaged, or written by another version.
    }

    // Saved answers.

    @Synchronized
    override fun get(owner: String, key: String): CachedRead? =
        read(File(reads(owner), hash(key))) {
            val savedAt = it.readLong()
            CachedRead(it.text(), savedAt)
        }

    @Synchronized
    override fun put(owner: String, key: String, text: String) {
        try {
            write(File(reads(owner), hash(key))) {
                it.writeLong(now())
                it.text(text)
            }
        } catch (e: IOException) {
            // A full disk only means there is nothing to show offline.
        }
    }

    @Synchronized
    override fun remove(owner: String, key: String) {
        File(reads(owner), hash(key)).delete()
    }

    @Synchronized
    override fun signedIn(address: String, user: String) {
        try {
            write(remembered(address)) { it.text(user) }
        } catch (e: IOException) {
            // Without it the app cannot be opened offline, nothing else.
        }
        // Unsent expenses of someone else stay for their next sign-in.
        val mine = folder("$address|$user").name
        root.listFiles { file -> file.isDirectory && file.name != mine }
            ?.forEach { File(it, "reads").deleteRecursively() }
    }

    /** Who signed in last to [address] and did not sign out. */
    @Synchronized
    fun userOf(address: String): String? = read(remembered(address)) { it.text() }

    /** Everything kept for [owner], including what was never sent. */
    @Synchronized
    fun clear(owner: String) {
        folder(owner).deleteRecursively()
        remembered(owner.substringBeforeLast('|')).delete()
    }

    // Expenses waiting to be sent.

    @Synchronized
    fun pending(owner: String): List<PendingExpense> =
        queue(owner).listFiles { file -> !file.name.endsWith(".part") }.orEmpty()
            .mapNotNull { read(it, ::readItem) }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))

    @Synchronized
    fun add(owner: String, item: PendingExpense) =
        write(File(queue(owner), item.id)) { writeItem(it, item) }

    /** Only an item still there: one discarded meanwhile does not come back. */
    @Synchronized
    fun change(owner: String, item: PendingExpense) {
        if (File(queue(owner), item.id).isFile) add(owner, item)
    }

    @Synchronized
    fun delete(owner: String, id: String) {
        File(queue(owner), id).delete()
    }

    private fun DataOutputStream.bytes(value: ByteArray) {
        writeInt(value.size)
        write(value)
    }

    private fun DataInputStream.bytes(): ByteArray {
        val size = readInt()
        if (size < 0 || size > available() + MAX_FIELD) throw IOException("Damaged")
        return ByteArray(size).also { readFully(it) }
    }

    private fun DataOutputStream.text(value: String) = bytes(value.toByteArray())
    private fun DataInputStream.text() = String(bytes())

    private fun DataOutputStream.optional(value: String?) {
        writeBoolean(value != null)
        if (value != null) text(value)
    }

    private fun DataInputStream.optional(): String? = if (readBoolean()) text() else null

    private fun writeItem(out: DataOutputStream, item: PendingExpense) = with(out) {
        writeInt(FORMAT)
        writeBoolean(item is PendingWorks)
        text(item.id)
        writeLong(item.createdAt)
        optional(item.refused)
        writeBoolean(item.filesOnly)
        when (item) {
            is PendingSpending -> {
                text(item.on.toString())
                text(item.amount.toPlainString())
                text(item.description)
                text(item.category)
            }
            is PendingWorks -> {
                text(item.houseId)
                val expense = item.expense
                text(expense.spentOn.toString())
                text(expense.supplier)
                optional(expense.note)
                writeInt(expense.lines.size)
                expense.lines.forEach {
                    text(it.net.toPlainString())
                    text(it.vatRate.toPlainString())
                    text(it.vat.toPlainString())
                    text(it.kind.name)
                    optional(it.roomId)
                    optional(it.materialId)
                    text(it.description)
                    optional(it.newMaterial)
                }
                writeInt(expense.files.size)
                expense.files.forEach {
                    text(it.name)
                    bytes(it.data)
                }
            }
        }
    }

    private fun readItem(input: DataInputStream): PendingExpense = with(input) {
        if (readInt() != FORMAT) throw IOException("Unknown format")
        val works = readBoolean()
        val id = text()
        val createdAt = readLong()
        val refused = optional()
        val filesOnly = readBoolean()
        if (!works) {
            return PendingSpending(
                id, createdAt, LocalDate.parse(text()), BigDecimal(text()), text(), text(),
                refused, filesOnly,
            )
        }
        val houseId = text()
        val spentOn = LocalDate.parse(text())
        val supplier = text()
        val note = optional()
        val lines = List(readInt()) {
            ExpenseLine(
                BigDecimal(text()), BigDecimal(text()), BigDecimal(text()),
                LineKind.valueOf(text()), optional(), optional(), text(), optional(),
            )
        }
        val files = List(readInt()) { PickedFile(text(), bytes()) }
        PendingWorks(id, createdAt, houseId, NewExpense(spentOn, supplier, lines, note, files),
            refused, filesOnly)
    }

    private companion object {
        /** Beyond what is buffered, no single field (a file of 10 MB) is larger. */
        const val MAX_FIELD = 64 * 1024 * 1024
    }
}
