package dev.bastion.app.domain.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth

// Investments, net worth, compound growth and pasted bank statements, the same rules as
// client/logic/wealth.py. It shows figures and never says where to put money.

val INVESTMENT_KINDS = listOf("deposit", "ppr", "funds", "shares", "crypto", "other")
val CATEGORIES = listOf(
    "food", "house", "bills", "transport", "health", "leisure", "shopping", "other",
)
const val MAX_MOVEMENTS = 500
private const val MAX_HISTORY = 120

data class Investment(
    val kind: String,
    val name: String,
    val invested: BigDecimal,
    /** What it is worth now, as the owner last saw it. */
    val value: BigDecimal,
    val updated: LocalDate,
)

/** Money that went out. */
data class Movement(
    val on: LocalDate,
    val amount: BigDecimal,
    val category: String,
    val description: String = "",
)

data class Snapshot(val month: String, val total: BigDecimal)

private val WORDS = mapOf(
    "food" to listOf("continente", "pingo doce", "lidl", "auchan", "aldi", "mercadona",
        "intermarche", "minipreco", "mini preco", "supermercado", "talho", "padaria", "froiz"),
    "house" to listOf("renda", "prestacao", "condominio", "credito habitacao", "imi",
        "seguro casa", "leroy", "ikea"),
    "bills" to listOf("chatgpt", "openai", "claude", "anthropic", "gemini", "edp", "galp power", "endesa", "iberdrola", "goldenergy", "meo",
        "nos comun", "vodafone", "nowo", "digi", "agua", "epal", "simas"),
    "transport" to listOf("galp", "repsol", "prio", "bp ", "cepsa", "via verde", "uber", "bolt",
        "cp comboios", "metro", "carris", "portagem", "combustivel"),
    "health" to listOf("ginasio", "fitness", "solinca", "farmacia", "clinica", "hospital", "dentista", "wells", "medis"),
    "leisure" to listOf("restaurante", "cafe", "netflix", "spotify", "cinema", "glovo",
        "uber eats", "mcdonald", "hotel", "booking", "steam"),
    "shopping" to listOf("worten", "fnac", "zara", "primark", "decathlon", "amazon", "temu",
        "aliexpress"),
)
private val ACCENTS = Regex("""\p{Mn}+""")
private val LONG = Regex("""(\d[ -]?){9,}""")
private val DATE = Regex("""\b(?:(\d{4})-(\d{2})-(\d{2})|(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}))\b""")
private val AMOUNT = Regex(
    """^\s*([+-])?\s*(?:€\s*)?(\d{1,3}(?:[ .\u00a0]\d{3})*|\d+)[,.](\d{2})\s*(-)?\s*(?:€|EUR)?\s*$""")
private val GAPS = Regex("""\s{2,}|\s(?=[+-]?\d[\d .]*,\d{2}(?:\s|€|-|$))""")

private fun plain(text: String) =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(ACCENTS, "")

fun categoryOf(description: String): String {
    val words = plain(description) + " "
    // "uber eats" is a meal, not a journey.
    if ("uber eats" in words) return "leisure"
    return WORDS.entries.firstOrNull { (_, names) ->
        names.any { Regex("(?<![a-z])" + Regex.escape(it)).containsMatchIn(words) }
    }?.key ?: "other"
}

/** Without account or card numbers, and short. */
fun cleanDescription(text: String): String =
    text.replace(LONG, "••• ").split(Regex("""\s+""")).filter { it.isNotEmpty() }
        .joinToString(" ").take(60).trim()

private fun dateIn(text: String): LocalDate? {
    val found = DATE.find(text)?.groupValues ?: return null
    return try {
        if (found[1].isNotEmpty()) {
            LocalDate.of(found[1].toInt(), found[2].toInt(), found[3].toInt())
        } else {
            LocalDate.of(found[6].toInt(), found[5].toInt(), found[4].toInt())
        }
    } catch (e: DateTimeException) {
        null
    }
}

private fun amountIn(text: String): BigDecimal? {
    val found = AMOUNT.find(text)?.groupValues ?: return null
    val whole = found[2].replace(Regex("""[ .\u00a0]"""), "")
    val value = "$whole.${found[3]}".toBigDecimalOrNull() ?: return null
    return if (found[1] == "-" || found[4] == "-") value.negate() else value
}

private fun cells(line: String): List<String> {
    for (mark in listOf('\t', ';')) {
        if (mark in line) return line.split(mark).map { it.trim().trim('"') }
    }
    return line.trim().split(GAPS).map { it.trim() }
}

private class Row(val on: LocalDate, val name: String, val out: BigDecimal?, val value: BigDecimal?)

/**
 * The money that went out. With a debit column, that column; otherwise the first amount of a
 * line, and only negative ones when the text has any.
 */
fun readStatement(text: String): List<Movement> {
    var debit = -1
    var credit = -1
    val rows = mutableListOf<Row>()
    for (line in text.take(200_000).lines()) {
        val cells = cells(line)
        val names = cells.map(::plain)
        if (names.any { it.startsWith("debito") }) {
            debit = names.indexOfFirst { it.startsWith("debito") }
            credit = names.indexOfFirst { it.startsWith("credito") }
            continue
        }
        val on = cells.firstOrNull()?.let(::dateIn) ?: continue
        val name = cleanDescription(cells.drop(1)
            .filter { it.isNotEmpty() && amountIn(it) == null && dateIn(it) == null }
            .maxByOrNull { it.length }.orEmpty())
        if (debit >= 0) {
            val out = cells.getOrNull(debit)?.let(::amountIn)
            if (out != null && out.signum() != 0) rows += Row(on, name, out.abs(), null)
        } else {
            val value = cells.drop(1).firstNotNullOfOrNull(::amountIn)
            if (value != null && value.signum() != 0) rows += Row(on, name, null, value)
        }
    }
    val signed = rows.any { (it.value?.signum() ?: 0) < 0 }
    return rows.mapNotNull { row ->
        val out = row.out ?: row.value!!.takeUnless { signed && it.signum() > 0 }?.abs()
        out?.let { Movement(row.on, it, categoryOf(row.name), row.name) }
    }
}

/**
 * Adds what is not there yet; pasting the same statement twice adds nothing. Two equal
 * purchases on a day stay two. The newest are kept.
 */
fun addMovements(budget: Budget, new: List<Movement>): Pair<Budget, Int> {
    fun key(m: Movement) = Triple(m.on, m.amount.stripTrailingZeros(), m.description)
    val have = budget.movements.groupingBy(::key).eachCount().toMutableMap()
    val fresh = new.filter { m ->
        val left = have[key(m)] ?: 0
        if (left > 0) have[key(m)] = left - 1
        left == 0
    }
    val kept = (budget.movements + fresh).sortedByDescending { it.on }.take(MAX_MOVEMENTS)
    return budget.copy(movements = kept) to fresh.size
}

/** What went out in a month, by category, largest first. */
fun spending(budget: Budget, month: String): List<Pair<String, BigDecimal>> =
    budget.movements.filter { YearMonth.from(it.on).toString() == month }
        .groupBy { it.category }
        .map { (category, rows) -> category to rows.map { it.amount }.total() }
        .sortedWith(compareByDescending<Pair<String, BigDecimal>> { it.second }.thenBy { it.first })

fun monthsWithSpending(budget: Budget): List<String> =
    budget.movements.map { YearMonth.from(it.on).toString() }.distinct().sortedDescending()

/** Where the money is now: accounts, certificates and each kind of investment. */
fun allocation(budget: Budget): List<Pair<String, BigDecimal>> {
    val totals = mutableMapOf<String, BigDecimal>()
    fun add(kind: String, amount: BigDecimal) {
        if (amount.signum() > 0) totals[kind] = (totals[kind] ?: NIL) + amount
    }
    budget.accounts.forEach { add("accounts", it.balance) }
    budget.certificates.forEach { add("certificates", it.amount) }
    budget.investments.forEach { add(it.kind, it.value) }
    return totals.toList()
        .sortedWith(compareByDescending<Pair<String, BigDecimal>> { it.second }.thenBy { it.first })
}

fun worthOf(budget: Budget): BigDecimal = allocation(budget).map { it.second }.total()

/** Keeps this month's total, to draw how it evolves. */
fun snapshot(budget: Budget, today: LocalDate): Budget {
    val stamp = YearMonth.from(today).toString()
    val total = worthOf(budget)
    val others = budget.history.filter { it.month != stamp }
    if (total.signum() == 0 && others.size == budget.history.size) return budget
    return budget.copy(history = (others + Snapshot(stamp, total)).sortedBy { it.month }
        .takeLast(MAX_HISTORY))
}

/** [final] is before tax; [net] after 28% on what was earned. */
data class Growth(val put: BigDecimal, val final: BigDecimal, val net: BigDecimal)

/** Compound interest by the month at a yearly rate the owner chooses. */
fun grow(start: BigDecimal, monthly: BigDecimal, rate: BigDecimal, years: Int): Growth {
    val step = BigDecimal.ONE + rate.over(BigDecimal(1200))
    var value = start
    repeat(years * 12) {
        value = (value * step + monthly).setScale(12, RoundingMode.HALF_UP)
    }
    val put = start + monthly * (years * 12).toBigDecimal()
    val final = cents(value)
    val earned = (final - put).max(NIL)
    return Growth(cents(put), final, cents(final - (earned * WITHHOLDING).over(HUNDRED)))
}

/** The most the owner wants to spend a month on a category. */
data class Limit(val category: String, val amount: BigDecimal)

/** Investments by how the money is held. Facts about access, not advice. */
val GROUPS = listOf(
    "available" to listOf("accounts", "certificates", "deposit"),
    "retirement" to listOf("ppr"),
    "markets" to listOf("funds", "shares"),
    "crypto" to listOf("crypto"),
    "rest" to listOf("other"),
)

private val SUBWORDS = mapOf(
    "food" to listOf(
        "supermarket" to listOf("continente", "pingo doce", "lidl", "auchan", "aldi",
            "mercadona", "intermarche", "minipreco", "froiz", "supermercado"),
        "butcher_bakery" to listOf("talho", "padaria"),
    ),
    "bills" to listOf(
        "energy" to listOf("edp", "galp power", "endesa", "iberdrola", "goldenergy"),
        "water" to listOf("agua", "epal", "simas"),
        "telecom" to listOf("meo", "nos comun", "vodafone", "nowo", "digi"),
    ),
    "transport" to listOf(
        "rides" to listOf("uber", "bolt"),
        "fuel" to listOf("galp", "repsol", "prio", "bp ", "cepsa", "combustivel"),
        "tolls" to listOf("via verde", "portagem"),
        "public" to listOf("cp comboios", "metro", "carris"),
    ),
    "leisure" to listOf(
        "eating_out" to listOf("uber eats", "restaurante", "cafe", "glovo", "mcdonald"),
        "subscriptions" to listOf("netflix", "spotify", "steam"),
        "travel" to listOf("hotel", "booking"),
    ),
)

/** A finer name inside a category, or "" when the words do not tell. */
fun subcategoryOf(category: String, description: String): String {
    val words = plain(description) + " "
    return SUBWORDS[category].orEmpty().firstOrNull { (_, names) ->
        names.any { Regex("(?<![a-z])" + Regex.escape(it)).containsMatchIn(words) }
    }?.first.orEmpty()
}

fun subdivisions(budget: Budget, month: String, category: String): List<Pair<String, BigDecimal>> {
    val totals = budget.movements
        .filter { it.category == category && YearMonth.from(it.on).toString() == month }
        .groupBy { subcategoryOf(category, it.description) }
        .map { (name, rows) -> name to rows.map { it.amount }.total() }
    if (totals.none { it.first.isNotEmpty() }) return emptyList()
    return totals.sortedWith(
        compareByDescending<Pair<String, BigDecimal>> { it.second }.thenBy { it.first })
}

fun limitOf(budget: Budget, category: String): BigDecimal? =
    budget.limits.firstOrNull { it.category == category }?.amount

/**
 * Payments with the same name and a similar amount in two or more months: (name, latest
 * amount). Supermarkets repeat but are not a subscription.
 */
fun recurring(budget: Budget): List<Pair<String, BigDecimal>> =
    budget.movements.sortedBy { it.on }
        .filter { it.description.isNotEmpty() && it.category != "food" }
        .groupBy { it.description }
        .mapNotNull { (name, rows) ->
            val months = rows.associate { YearMonth.from(it.on) to it.amount }.values.toList()
            val steady = months.size >= 2 &&
                months.maxOf { it } <= months.minOf { it } * BigDecimal("1.2")
            if (steady) name to months.last() else null
        }
        .sortedWith(compareByDescending<Pair<String, BigDecimal>> { it.second }.thenBy { it.first })

/** One payment typed by hand; without a category the words decide. */
fun addExpense(budget: Budget, on: LocalDate, amount: BigDecimal, description: String,
               category: String = ""): Budget {
    val name = cleanDescription(description)
    val new = Movement(on, amount, category.ifEmpty { categoryOf(name) }, name)
    val rows = (listOf(new) + budget.movements).sortedByDescending { it.on }
    return budget.copy(movements = rows.take(MAX_MOVEMENTS))
}

/** Bills and subscriptions the owner can give a monthly allowance, found by name. */
val BILLS = listOf(
    "electricity" to listOf("edp", "endesa", "iberdrola", "goldenergy", "eletricidade", "luz "),
    "water" to listOf("agua", "epal", "simas"),
    "gas" to listOf("galp gas", "gas natural", "lisboagas"),
    "internet" to listOf("meo", "nos comun", "vodafone", "nowo", "digi", "internet"),
    "gym" to listOf("ginasio", "fitness", "gym", "holmes place", "solinca"),
    "netflix" to listOf("netflix"),
    "spotify" to listOf("spotify"),
    "ai" to listOf("chatgpt", "openai", "claude", "anthropic", "gemini", "copilot", "plano ai"),
)

fun billOf(description: String): String {
    val words = plain(description) + " "
    return BILLS.firstOrNull { (_, names) ->
        names.any { Regex("(?<![a-z])" + Regex.escape(it)).containsMatchIn(words) }
    }?.first.orEmpty()
}

fun billSpent(budget: Budget, month: String, key: String): BigDecimal = budget.movements
    .filter { YearMonth.from(it.on).toString() == month && billOf(it.description) == key }
    .map { it.amount }.total()
