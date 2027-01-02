package dev.bastion.app.statement

import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.SharedInbox
import dev.bastion.app.data.statement.StatementInbox
import dev.bastion.app.data.statement.StatementReading
import dev.bastion.app.data.statement.StatementScheduler
import dev.bastion.app.domain.sharedFile
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class Scheduled : StatementScheduler {
    var waiting = false
    override fun schedule() { waiting = true }
    override fun cancel() { waiting = false }
}

class InboxTest {
    private val folder = File(Files.createTempDirectory("inbox").toFile(), "statement")
    private val scheduler = Scheduled()
    private val inbox = StatementInbox(folder, scheduler)

    @Test
    fun theReadingIsKeptUntilItIsUsed() = runBlocking {
        inbox.submit("me", byteArrayOf(1))
        assertEquals(StatementReading.Reading, inbox.state.value.reading)
        assertEquals(StatementReading.Ready("a;b"), inbox.run("me") { "a;b" })
        // As after the app was closed.
        val again = StatementInbox(folder, scheduler)
        assertEquals(StatementReading.Ready("a;b"), again.state.value.reading)
        again.clear()
        assertEquals(StatementReading.None, again.state.value.reading)
    }

    @Test
    fun aCancelledOrForeignReadingIsDropped() = runBlocking {
        inbox.submit("me", byteArrayOf(1))
        assertNull(inbox.run("me") { inbox.clear(); "a" })
        assertEquals(StatementReading.None, inbox.state.value.reading)
        inbox.submit("me", byteArrayOf(1))
        assertNull(inbox.run("someone else") { "a" })
        assertEquals(StatementReading.None, inbox.state.value.reading)
        inbox.submit("me", byteArrayOf(1))
        assertEquals(
            StatementReading.Failed("off"),
            inbox.run("me") { throw RepositoryException("off") },
        )
    }

    @Test
    fun aSharedFileIsCheckedByContentAndForgottenInAnHour() {
        assertNull(sharedFile("a.pdf", "hello".toByteArray(), 100))
        assertNull(sharedFile("a.pdf", "%PDF-1.4 too long".toByteArray(), 5))
        val file = sharedFile("../../x.exe", "%PDF-1.4".toByteArray(), 100)!!
        assertEquals("x.pdf", file.name)
        var time = 0L
        val shared = SharedInbox(folder) { time }
        shared.put(file)
        assertEquals("x.pdf", shared.peek()?.name)
        time = 2 * 60 * 60 * 1000L
        assertNull(shared.peek())
    }
}
