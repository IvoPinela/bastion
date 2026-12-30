package dev.bastion.app.domain.works

import java.math.BigDecimal
import java.time.LocalDate

/** The wire names are the ones the API expects. */
enum class LineKind(val wire: String) {
    MATERIAL("material"), LABOUR("labour"), EQUIPMENT("equipment"), LICENCE("licence"),
    OTHER("other")
}

/** Budgets include VAT. Zero means not set yet. */
data class WorksHouse(val id: String, val name: String, val budget: BigDecimal)

data class Room(val id: String, val name: String, val budget: BigDecimal)

data class Material(val id: String, val name: String)

data class ExpenseLine(
    val net: BigDecimal,
    val vatRate: BigDecimal,
    val vat: BigDecimal,
    val kind: LineKind = LineKind.MATERIAL,
    val roomId: String? = null,
    val materialId: String? = null,
    val description: String = "",
    /** Name of a material to create when the expense is stored. */
    val newMaterial: String? = null,
)

/** A file already stored on the server. */
data class Attachment(val id: String, val name: String, val isPdf: Boolean)

/** A file chosen on this device and not yet uploaded. */
class PickedFile(val name: String, val data: ByteArray)

data class NewExpense(
    val spentOn: LocalDate,
    val supplier: String,
    val lines: List<ExpenseLine>,
    val note: String? = null,
    val files: List<PickedFile> = emptyList(),
)

data class Expense(
    val id: String,
    val spentOn: LocalDate,
    val supplier: String,
    val note: String?,
    val lines: List<ExpenseLine>,
    val attachments: List<Attachment> = emptyList(),
) {
    val net: BigDecimal get() = lines.sumOf { it.net }
    val vat: BigDecimal get() = lines.sumOf { it.vat }
    val total: BigDecimal get() = net + vat
}
