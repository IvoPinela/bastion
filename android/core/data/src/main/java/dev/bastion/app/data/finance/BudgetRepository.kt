package dev.bastion.app.data.finance

import dev.bastion.app.data.demoText
import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.ConflictException
import dev.bastion.app.data.FreshOnly
import dev.bastion.app.domain.finance.BudgetChangedException
import dev.bastion.app.data.money
import dev.bastion.app.domain.finance.Account
import dev.bastion.app.domain.finance.Budget
import dev.bastion.app.domain.finance.Certificate
import dev.bastion.app.domain.finance.Due
import dev.bastion.app.domain.finance.Investment
import dev.bastion.app.domain.finance.Limit
import dev.bastion.app.domain.finance.Movement
import dev.bastion.app.domain.finance.Snapshot
import dev.bastion.app.domain.finance.categoryOf
import dev.bastion.app.domain.finance.snapshot
import java.time.YearMonth
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val ATTEMPTS = 3

/** [write] saves over the version its argument carries, or throws [BudgetChangedException]. */
internal suspend fun changeBudget(
    read: suspend () -> Budget,
    write: suspend (Budget) -> Budget,
    base: Long?,
    change: (Budget) -> Budget,
): Budget {
    var attempt = 1
    while (true) {
        val old = read()
        if (base != null && old.version != base) throw BudgetChangedException()
        var new = change(old)
        if (new != old) new = snapshot(new, LocalDate.now())
        if (new == old) return old
        try {
            return write(new)
        } catch (e: BudgetChangedException) {
            if (base != null || attempt++ == ATTEMPTS) throw e
        }
    }
}

/** The budget of the signed-in person, not of a house. */
interface BudgetRepository {
    suspend fun budget(): Budget

    /**
     * Reads, changes and saves as one step. An unchanged budget is not sent.
     *
     * [base] is the version the person was looking at, for a [change] that replaces
     * figures: if the saved budget has moved on, [BudgetChangedException] is thrown
     * and nothing is saved. Without it the [change] must be safe over any newer
     * budget, such as adding one line; it is applied again if another save got in.
     */
    suspend fun update(base: Long? = null, change: (Budget) -> Budget): Budget

    /** Lines of text seen in a screenshot of a statement; null without a server. */
    suspend fun readImage(image: ByteArray): String? = null
}

class DemoBudgetRepository(today: LocalDate = LocalDate.now()) : BudgetRepository {
    private val changing = Mutex()
    private var kept = Budget(
        salary = BigDecimal("1450.00"), holiday = BigDecimal("1450.00"),
        christmas = BigDecimal("1450.00"), mealDay = BigDecimal("9.60"),
        flex = BigDecimal("80.00"), food = BigDecimal("260.00"),
        flexSpending = BigDecimal("60.00"), other = BigDecimal("190.00"),
        accounts = listOf(
            Account("main", BigDecimal("900.00")), Account("savings", BigDecimal("2500.00")),
        ),
        certificates = listOf(
            Certificate("aforro", "F", BigDecimal("3000.00"),
                LocalDate.of(today.year - 1, today.month, 1), BigDecimal("2.5")),
        ),
        payments = listOf(
            Due("Internet", BigDecimal("35.00"), 8),
            Due(demoText("Car insurance"), BigDecimal("240.00"), 15, today.monthValue % 12 + 1),
        ),
        investments = listOf(
            Investment("ppr", demoText("Example PPR"), BigDecimal("1500.00"), BigDecimal("1610.00"), today),
            Investment("funds", demoText("Example world fund"), BigDecimal("2000.00"),
                BigDecimal("2240.00"), today),
        ),
        movements = listOf(
            "Continente" to "84.30", "Galp" to "60.00", "EDP" to "47.15",
            "Farmacia Central" to "18.90", "Netflix" to "11.99",
        ).map { (name, amount) ->
            Movement(today.withDayOfMonth(1), BigDecimal(amount), categoryOf(name), name)
        } + listOf("EDP" to "44.80", "Netflix" to "11.99").map { (name, amount) ->
            Movement(today.withDayOfMonth(1).minusMonths(1), BigDecimal(amount),
                categoryOf(name), name)
        },
        limits = listOf(
            Limit("food", BigDecimal("250.00")), Limit("transport", BigDecimal("50.00")),
            Limit("electricity", BigDecimal("60.00")), Limit("gym", BigDecimal("35.00")),
            Limit("netflix", BigDecimal("12.00")),
        ),
        history = listOf(
            Snapshot(YearMonth.from(today).minusYears(1).toString(), BigDecimal("7400.00")),
        ),
    )

    override suspend fun budget() = kept
    override suspend fun update(base: Long?, change: (Budget) -> Budget) = changing.withLock {
        changeBudget({ kept }, ::save, base, change)
    }

    private fun save(new: Budget): Budget {
        if (new.version != kept.version) throw BudgetChangedException()
        kept = new.copy(version = new.version + 1)
        return kept
    }
}

class ApiBudgetRepository(private val client: ApiClient) : BudgetRepository {
    private val changing = Mutex()

    override suspend fun budget(): Budget =
        client.optional(client.get(listOf("budget")), ::budgetOf) ?: Budget()

    override suspend fun readImage(image: ByteArray): String {
        val answer = client.upload(listOf("budget", "statement-image"), image, emptyMap(),
            patient = true)
        return client.read { JSONObject(answer).getString("text") }
    }

    override suspend fun update(base: Long?, change: (Budget) -> Budget): Budget =
        // A change is never made on a saved copy of the budget.
        changing.withLock {
            withContext(FreshOnly) { changeBudget(::budget, ::save, base, change) }
        }

    private suspend fun save(new: Budget): Budget {
        val answer = try {
            client.put(listOf("budget"), new.toJson())
        } catch (e: ConflictException) {
            throw BudgetChangedException()
        }
        return client.read { budgetOf(JSONObject(answer)) }
    }
}

private fun budgetOf(json: JSONObject): Budget {
    val empty = Budget()
    fun amount(name: String) = if (json.isNull(name)) BigDecimal("0.00") else json.money(name)
    return Budget(
        salary = amount("salary"),
        holiday = amount("holiday"),
        holidayMonth = json.optInt("holiday_month", empty.holidayMonth),
        christmas = amount("christmas"),
        christmasMonth = json.optInt("christmas_month", empty.christmasMonth),
        mealDay = amount("meal_day"),
        mealDays = json.optInt("meal_days", empty.mealDays),
        mealMode = json.optString("meal_mode", empty.mealMode),
        flex = amount("flex"),
        food = amount("food"),
        flexSpending = amount("flex_spending"),
        other = amount("other"),
        saveRate = json.optInt("save_rate", empty.saveRate),
        confirmed = json.optString("confirmed"),
        accounts = json.optJSONArray("accounts")?.rows {
            Account(it.getString("kind"), it.money("balance"))
        }.orEmpty(),
        certificates = json.optJSONArray("certificates")?.rows {
            Certificate(
                it.getString("kind"), it.optString("series"), it.money("amount"),
                LocalDate.parse(it.getString("bought")), it.money("rate"),
            )
        }.orEmpty(),
        payments = json.optJSONArray("payments")?.rows {
            Due(it.getString("name"), it.money("amount"), it.getInt("day"), it.optInt("month"))
        }.orEmpty(),
        investments = json.optJSONArray("investments")?.rows {
            Investment(it.getString("kind"), it.getString("name"), it.money("invested"),
                it.money("value"), LocalDate.parse(it.getString("updated")))
        }.orEmpty(),
        movements = json.optJSONArray("movements")?.rows {
            Movement(LocalDate.parse(it.getString("on")), it.money("amount"),
                it.getString("category"), it.optString("description"))
        }.orEmpty(),
        history = json.optJSONArray("history")?.rows {
            Snapshot(it.getString("month"), it.money("total"))
        }.orEmpty(),
        limits = json.optJSONArray("limits")?.rows {
            Limit(it.getString("category"), it.money("amount"))
        }.orEmpty(),
        version = json.optLong("version"),
        applied = json.optJSONArray("applied")
            ?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty(),
    )
}

private fun Budget.toJson(): JSONObject = JSONObject()
    .put("version", version)
    // Left out when empty: the server keeps what it has.
    .apply { if (applied.isNotEmpty()) put("applied", JSONArray(applied)) }
    .put("salary", salary.toPlainString())
    .put("holiday", holiday.toPlainString())
    .put("holiday_month", holidayMonth)
    .put("christmas", christmas.toPlainString())
    .put("christmas_month", christmasMonth)
    .put("meal_day", mealDay.toPlainString())
    .put("meal_days", mealDays)
    .put("meal_mode", mealMode)
    .put("flex", flex.toPlainString())
    .put("food", food.toPlainString())
    .put("flex_spending", flexSpending.toPlainString())
    .put("other", other.toPlainString())
    .put("save_rate", saveRate)
    .put("confirmed", confirmed)
    .put("accounts", JSONArray(accounts.map {
        JSONObject().put("kind", it.kind).put("balance", it.balance.toPlainString())
    }))
    .put("certificates", JSONArray(certificates.map {
        JSONObject().put("kind", it.kind).put("series", it.series)
            .put("amount", it.amount.toPlainString()).put("bought", it.bought.toString())
            .put("rate", it.rate.toPlainString())
    }))
    .put("payments", JSONArray(payments.map {
        JSONObject().put("name", it.name).put("amount", it.amount.toPlainString())
            .put("day", it.day).put("month", it.month)
    }))
    .put("investments", JSONArray(investments.map {
        JSONObject().put("kind", it.kind).put("name", it.name)
            .put("invested", it.invested.toPlainString()).put("value", it.value.toPlainString())
            .put("updated", it.updated.toString())
    }))
    .put("movements", JSONArray(movements.map {
        JSONObject().put("on", it.on.toString()).put("amount", it.amount.toPlainString())
            .put("category", it.category).put("description", it.description)
    }))
    .put("history", JSONArray(history.map {
        JSONObject().put("month", it.month).put("total", it.total.toPlainString())
    }))
    .put("limits", JSONArray(limits.map {
        JSONObject().put("category", it.category).put("amount", it.amount.toPlainString())
    }))
