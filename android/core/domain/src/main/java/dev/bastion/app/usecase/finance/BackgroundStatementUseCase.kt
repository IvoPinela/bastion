package dev.bastion.app.usecase.finance

import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.statement.StatementInbox
import dev.bastion.app.data.statement.StatementReading
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Reading a screenshot of a statement while the owner does something else. */
class BackgroundStatementUseCase @Inject constructor(
    private val inbox: StatementInbox,
    private val manager: SessionManager,
) {
    private val owner: String? get() = manager.session?.client?.owner

    val reading: Flow<StatementReading> = inbox.state.map {
        if (it.owner == owner) it.reading else StatementReading.None
    }

    /** False in the demo, which has no computer to read it. */
    fun start(image: ByteArray): Boolean {
        inbox.submit(owner ?: return false, image)
        return true
    }

    /** The lines were used, or are not wanted. */
    fun done() = inbox.clear()
}
