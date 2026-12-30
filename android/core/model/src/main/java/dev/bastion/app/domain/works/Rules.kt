package dev.bastion.app.domain.works

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer

/* The same figures as client/core/money.py and client/core/summary.py: change both together. */

val ZERO_EUROS: BigDecimal = BigDecimal("0.00")
val MAX_AMOUNT = BigDecimal("9999999999.99") // numeric(12,2)
val MAX_RATE = BigDecimal("999.99") // numeric(5,2)

const val MAX_FILE_BYTES = 10 * 1024 * 1024 // the server refuses more
val FILE_EXTENSIONS = setOf("pdf", "jpg", "jpeg", "png", "webp", "heic", "heif")

fun isUploadable(name: String, size: Int): Boolean =
    name.substringAfterLast('.', "").lowercase() in FILE_EXTENSIONS && size in 1..MAX_FILE_BYTES

/** VAT of a line, from a percentage rate, rounded half up to cents. */
fun computeVat(net: BigDecimal, rate: BigDecimal): BigDecimal =
    (net * rate).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)

private val PLAIN = Regex("""\d+([.,]\d{1,2})?""")
private val GROUPED_COMMA = Regex("""\d{1,3}(,\d{3})+(\.\d{1,2})?""")
private val GROUPED_DOT = Regex("""\d{1,3}(\.\d{3})+,\d{1,2}""")

/**
 * Reads '1234.5', '1,234.50', '12,50' or '1.234,50'. Null when unclear: '1.234' could be
 * one thousand or a mistyped amount.
 */
fun parseEuros(typed: String): BigDecimal? {
    var text = typed.filterNot { it == '€' || it == '%' || it.isWhitespace() || it == '\u00A0' }
    text = when {
        GROUPED_COMMA.matches(text) -> text.replace(",", "")
        GROUPED_DOT.matches(text) -> text.replace(".", "").replace(',', '.')
        PLAIN.matches(text) -> text.replace(',', '.')
        else -> return null
    }
    return BigDecimal(text).setScale(2, RoundingMode.HALF_UP)
}

/** A budget field: blank means "not set". Null when it cannot be used. */
fun parseBudget(typed: String): BigDecimal? =
    if (typed.isBlank()) ZERO_EUROS else parseEuros(typed)?.takeIf { it <= MAX_AMOUNT }

data class Totals(val net: BigDecimal = ZERO_EUROS, val vat: BigDecimal = ZERO_EUROS) {
    val total: BigDecimal get() = net + vat
    operator fun plus(line: ExpenseLine) = Totals(net + line.net, vat + line.vat)
}

/** Budget against spending. A zero budget means "not set" and is never exceeded. */
data class Balance(val budget: BigDecimal, val spent: Totals) {
    val isSet: Boolean get() = budget.signum() > 0
    val variance: BigDecimal get() = budget - spent.total
    val over: Boolean get() = isSet && variance.signum() < 0

    /** Filled part of a progress bar, from 0 to 1. */
    val fraction: Float
        get() = if (!isSet) 0f else (spent.total.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
}

data class RoomBalance(val room: Room, val balance: Balance)

data class Summary(
    val house: Balance,
    val rooms: List<RoomBalance>,
    /** Lines without a room. Included in the house totals. */
    val unassigned: Totals,
    val byKind: Map<LineKind, Totals>,
    /** The null key holds lines without a material. */
    val byMaterial: Map<String?, Totals>,
)

fun summarise(houseBudget: BigDecimal, rooms: List<Room>, expenses: List<Expense>): Summary {
    val byRoom = rooms.associate { it.id to Totals() }.toMutableMap()
    var house = Totals()
    var unassigned = Totals()
    val byKind = mutableMapOf<LineKind, Totals>()
    val byMaterial = mutableMapOf<String?, Totals>()
    for (line in expenses.flatMap { it.lines }) {
        house += line
        val room = line.roomId?.let { byRoom[it] }
        if (room == null) unassigned += line else byRoom[line.roomId!!] = room + line
        byKind[line.kind] = (byKind[line.kind] ?: Totals()) + line
        byMaterial[line.materialId] = (byMaterial[line.materialId] ?: Totals()) + line
    }
    return Summary(
        house = Balance(houseBudget, house),
        rooms = rooms.map { RoomBalance(it, Balance(it.budget, byRoom.getValue(it.id))) },
        unassigned = unassigned,
        byKind = byKind,
        byMaterial = byMaterial,
    )
}

/** Ordered steps to a fully set up house; creating it counts as the first. */
enum class SetupStep { HOUSE_CREATED, HOUSE_BUDGET, ROOMS, ROOM_BUDGETS, FIRST_EXPENSE }

fun setupSteps(
    house: WorksHouse, rooms: List<Room>, expenses: List<Expense>,
): List<Pair<SetupStep, Boolean>> = listOf(
    SetupStep.HOUSE_CREATED to true,
    SetupStep.HOUSE_BUDGET to (house.budget.signum() > 0),
    SetupStep.ROOMS to rooms.isNotEmpty(),
    SetupStep.ROOM_BUDGETS to (rooms.isNotEmpty() && rooms.all { it.budget.signum() > 0 }),
    SetupStep.FIRST_EXPENSE to expenses.isNotEmpty(),
)

/** Distinct suppliers, newest first. Expects expenses newest first. */
fun recentSuppliers(expenses: List<Expense>, limit: Int = 4): List<String> =
    expenses.map { it.supplier }.distinctBy { it.lowercase() }.take(limit)

private val MARKS = Regex("""\p{Mn}+""")

private fun folded(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

/**
 * Expenses matching every word typed (supplier, note, description, room or material,
 * ignoring accents) and having a line in [roomId] and of [kind], when given.
 */
fun filterExpenses(
    expenses: List<Expense>,
    rooms: List<Room>,
    materials: List<Material>,
    query: String = "",
    roomId: String? = null,
    kind: LineKind? = null,
): List<Expense> {
    val roomNames = rooms.associate { it.id to it.name }
    val materialNames = materials.associate { it.id to it.name }
    val words = folded(query).split(' ').filter { it.isNotBlank() }
    return expenses.filter { expense ->
        val text = folded(
            buildList {
                add(expense.supplier)
                add(expense.note.orEmpty())
                expense.lines.forEach {
                    add(it.description)
                    add(roomNames[it.roomId].orEmpty())
                    add(materialNames[it.materialId].orEmpty())
                }
            }.joinToString(" "),
        )
        words.all { it in text } &&
            expense.lines.any {
                (roomId == null || it.roomId == roomId) && (kind == null || it.kind == kind)
            }
    }
}

/** By day, newest first. */
fun newestFirst(expenses: List<Expense>): List<Expense> =
    expenses.sortedWith(compareByDescending<Expense> { it.spentOn }.thenBy { it.id })
