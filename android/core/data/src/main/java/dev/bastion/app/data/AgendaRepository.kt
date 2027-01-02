package dev.bastion.app.data

import dev.bastion.app.domain.DueAlert
import dev.bastion.app.domain.TaxRow
import dev.bastion.app.domain.TaxSummary
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONObject

interface AgendaRepository {
    suspend fun alerts(houseId: String): List<DueAlert>
    suspend fun addReminder(houseId: String, title: String, due: LocalDate, everyMonths: Int)
    suspend fun finishReminder(houseId: String, reminderId: String)
    suspend fun deleteReminder(houseId: String, reminderId: String)
    suspend fun tax(houseId: String, year: Int): TaxSummary

    /** Copies everything to the drive of the computer; [auto] skips a second copy a day. */
    suspend fun backup(auto: Boolean): String
}

class ApiAgendaRepository(private val api: ApiClient) : AgendaRepository {
    override suspend fun alerts(houseId: String): List<DueAlert> =
        api.list(listOf("houses", houseId, "alerts-due")) {
            DueAlert(
                it.getString("kind"), LocalDate.parse(it.getString("due")), it.text("subject"),
                it.money("amount"), it.text("reminder_id").ifEmpty { null },
            )
        }

    override suspend fun addReminder(
        houseId: String, title: String, due: LocalDate, everyMonths: Int,
    ) {
        api.post(
            listOf("houses", houseId, "reminders"),
            JSONObject().put("title", title).put("due", due.toString())
                .put("every_months", everyMonths),
        )
    }

    override suspend fun finishReminder(houseId: String, reminderId: String) {
        api.post(listOf("houses", houseId, "reminders", reminderId, "done"))
    }

    override suspend fun deleteReminder(houseId: String, reminderId: String) =
        api.delete(listOf("houses", houseId, "reminders", reminderId))

    override suspend fun tax(houseId: String, year: Int): TaxSummary {
        val text = api.get(listOf("houses", houseId, "tax", year.toString()))
        return api.read {
            val rows = JSONObject(text).getJSONArray("rows")
            TaxSummary(year, List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                TaxRow(
                    row.getString("group"),
                    row.text("day").ifEmpty { null }?.let(LocalDate::parse),
                    row.getString("text"), row.money("amount"), row.getBoolean("estimated"),
                )
            })
        }
    }

    override suspend fun backup(auto: Boolean): String {
        val text = api.post(listOf("backup"), query = mapOf("auto" to auto.toString()))
        return api.read { JSONObject(text).getString("file") }
    }
}

/** Invented data; nothing leaves the phone. */
class DemoAgendaRepository(private val today: () -> LocalDate = LocalDate::now) : AgendaRepository {
    private var next = 1
    private val reminders = mutableListOf(
        Triple("demo-0", demoText("Home insurance"), today().plusDays(20) to 12),
    )

    override suspend fun alerts(houseId: String): List<DueAlert> = reminders
        .map { (id, title, rest) -> DueAlert("reminder", rest.first, title, reminderId = id) }
        .sortedBy { it.due }

    override suspend fun addReminder(
        houseId: String, title: String, due: LocalDate, everyMonths: Int,
    ) {
        reminders += Triple("demo-${next++}", title.trim(), due to everyMonths)
    }

    override suspend fun finishReminder(houseId: String, reminderId: String) {
        val index = reminders.indexOfFirst { it.first == reminderId }
        if (index < 0) return
        val (id, title, rest) = reminders[index]
        if (rest.second == 0) reminders.removeAt(index)
        else reminders[index] = Triple(id, title, rest.first.plusMonths(rest.second.toLong()) to rest.second)
    }

    override suspend fun deleteReminder(houseId: String, reminderId: String) {
        reminders.removeAll { it.first == reminderId }
    }

    override suspend fun tax(houseId: String, year: Int): TaxSummary = TaxSummary(
        year,
        listOf(
            TaxRow("income", null, demoText("Example tenant B"), BigDecimal("10200.00"), true),
            TaxRow("expense", null, demoText("Condominium"), BigDecimal("360.00"), true),
        ),
    )

    override suspend fun backup(auto: Boolean): String = "demo"
}
