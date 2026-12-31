package dev.bastion.app.usecase

import dev.bastion.app.data.AgendaRepository
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import javax.inject.Inject

class GetDueAlertsUseCase @Inject constructor(private val repository: AgendaRepository) {
    suspend operator fun invoke(houseId: String) = repository.alerts(houseId)
}

class AddReminderUseCase @Inject constructor(private val repository: AgendaRepository) {
    /** False when the title or the date (day/month/year) cannot be used. */
    suspend operator fun invoke(houseId: String, title: String, date: String, every: Int): Boolean {
        val due = try {
            LocalDate.parse(date.trim(), FORMAT)
        } catch (e: DateTimeParseException) {
            return false
        }
        if (title.isBlank() || title.length > 120) return false
        repository.addReminder(houseId, title.trim(), due, every)
        return true
    }

    private companion object {
        val FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)
    }
}

class CloseReminderUseCase @Inject constructor(private val repository: AgendaRepository) {
    suspend fun done(houseId: String, id: String) = repository.finishReminder(houseId, id)
    suspend fun delete(houseId: String, id: String) = repository.deleteReminder(houseId, id)
}

class GetTaxSummaryUseCase @Inject constructor(private val repository: AgendaRepository) {
    suspend operator fun invoke(houseId: String, year: Int) = repository.tax(houseId, year)
}

class BackupUseCase @Inject constructor(private val repository: AgendaRepository) {
    suspend operator fun invoke(auto: Boolean = false) = repository.backup(auto)
}
