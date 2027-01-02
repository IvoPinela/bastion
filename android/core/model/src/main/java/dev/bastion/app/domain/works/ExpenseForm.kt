package dev.bastion.app.domain.works

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/* The state and validation of the expense form, as in client/logic/forms.py. Text stays as typed. */

const val MAX_LINES = 200
const val MAX_NAME = 200
const val MAX_TEXT = 2000
const val DEFAULT_RATE = "23"

data class LineForm(
    val amount: String = "",
    val roomId: String? = null,
    val rate: String = DEFAULT_RATE,
    /** VAT printed on the invoice, only if it differs from the computed one. */
    val vat: String = "",
    val kind: LineKind = LineKind.MATERIAL,
    val materialId: String? = null,
    /** Not null while a material that is not in the list is being typed. */
    val newMaterial: String? = null,
    val description: String = "",
    /** The user typed the rate, so a read invoice leaves the line alone. */
    val rateChosen: Boolean = false,
)

data class ExpenseForm(
    val houseId: String,
    val spentOn: LocalDate,
    val supplier: String = "",
    val note: String = "",
    val lines: List<LineForm> = listOf(LineForm()),
    val files: List<PickedFile> = emptyList(),
    /** Stored files of an expense being edited that are kept. */
    val stored: List<Attachment> = emptyList(),
    /** Set when an existing expense is being edited. */
    val expenseId: String? = null,
    val id: String = UUID.randomUUID().toString(),
    /** The user picked the date, so a read invoice leaves it alone. */
    val dateChosen: Boolean = false,
) {
    /** Whether there is typed input worth keeping as a draft. */
    val hasContent: Boolean
        get() = supplier.isNotBlank() || note.isNotBlank() || files.isNotEmpty() || lines.any {
            it.amount.isNotBlank() || it.vat.isNotBlank() || it.description.isNotBlank() ||
                !it.newMaterial.isNullOrBlank()
        }
}

enum class Field { SUPPLIER, NOTE, AMOUNT, RATE, VAT, MATERIAL }

/** [line] is null for the fields of the whole invoice. */
data class FieldKey(val field: Field, val line: Int? = null)

data class Checked(val expense: NewExpense?, val errors: Set<FieldKey>)

data class LineValues(val net: BigDecimal, val rate: BigDecimal, val vat: BigDecimal) {
    val total: BigDecimal get() = net + vat
}

/** The figures of a line, or null while they cannot be computed. */
fun lineValues(line: LineForm): LineValues? {
    val net = parseEuros(line.amount) ?: return null
    val rate = parseEuros(line.rate) ?: return null
    if (net.signum() <= 0 || net > MAX_AMOUNT || rate > MAX_RATE) return null
    val vat = if (line.vat.isBlank()) computeVat(net, rate) else parseEuros(line.vat) ?: return null
    return LineValues(net, rate, vat)
}

/** Net and VAT of the lines that are complete enough to count. */
fun formTotals(form: ExpenseForm): Totals {
    val values = form.lines.mapNotNull(::lineValues)
    return Totals(
        values.fold(ZERO_EUROS) { sum, v -> sum + v.net },
        values.fold(ZERO_EUROS) { sum, v -> sum + v.vat },
    )
}

fun validate(form: ExpenseForm): Checked {
    val errors = mutableSetOf<FieldKey>()
    val supplier = form.supplier.trim()
    if (supplier.isEmpty() || supplier.length > MAX_NAME) errors += FieldKey(Field.SUPPLIER)
    val note = form.note.trim()
    if (note.length > MAX_TEXT) errors += FieldKey(Field.NOTE)

    val lines = form.lines.mapIndexedNotNull { index, line ->
        val before = errors.size
        val net = parseEuros(line.amount)
        if (net == null || net.signum() <= 0 || net > MAX_AMOUNT) {
            errors += FieldKey(Field.AMOUNT, index)
        }
        val rate = parseEuros(line.rate)
        if (rate == null || rate > MAX_RATE) errors += FieldKey(Field.RATE, index)
        var override: BigDecimal? = null
        if (line.vat.isNotBlank()) {
            override = parseEuros(line.vat)
            if (override == null || override > MAX_AMOUNT) errors += FieldKey(Field.VAT, index)
        }
        val newMaterial = line.newMaterial?.trim()
        if (newMaterial != null && (newMaterial.isEmpty() || newMaterial.length > MAX_NAME)) {
            errors += FieldKey(Field.MATERIAL, index)
        }
        if (errors.size != before || net == null || rate == null) null
        else ExpenseLine(
            net = net,
            vatRate = rate,
            vat = override ?: computeVat(net, rate),
            kind = line.kind,
            roomId = line.roomId,
            materialId = if (newMaterial == null) line.materialId else null,
            description = line.description.trim().take(MAX_TEXT),
            newMaterial = newMaterial,
        )
    }
    if (errors.isNotEmpty()) return Checked(null, errors)
    val expense = NewExpense(form.spentOn, supplier, lines, note.ifEmpty { null }, form.files)
    return Checked(expense, emptySet())
}

/** "23.00" is written "23". */
fun plainRate(rate: BigDecimal): String = rate.stripTrailingZeros().toPlainString()

/** A new form starting from the room, rate and kind used last. */
fun newForm(houseId: String, expenses: List<Expense>, rooms: List<Room>, today: LocalDate): ExpenseForm {
    val last = expenses.firstOrNull()?.lines?.lastOrNull() ?: return ExpenseForm(houseId, today)
    val line = LineForm(
        roomId = last.roomId?.takeIf { id -> rooms.any { it.id == id } },
        rate = plainRate(last.vatRate),
        kind = last.kind,
    )
    return ExpenseForm(houseId, today, lines = listOf(line))
}

fun editForm(houseId: String, expense: Expense) = ExpenseForm(
    houseId = houseId,
    spentOn = expense.spentOn,
    supplier = expense.supplier,
    note = expense.note.orEmpty(),
    lines = expense.lines.map {
        LineForm(
            amount = it.net.toPlainString(),
            roomId = it.roomId,
            rate = plainRate(it.vatRate),
            vat = if (it.vat.compareTo(computeVat(it.net, it.vatRate)) == 0) ""
            else it.vat.toPlainString(),
            kind = it.kind,
            materialId = it.materialId,
            description = it.description,
        )
    },
    stored = expense.attachments,
    expenseId = expense.id,
)
