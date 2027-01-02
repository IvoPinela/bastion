package dev.bastion.app.domain

import java.math.BigDecimal
import java.time.LocalDate

/** [kind] is rent, contract_end, anniversary, certificate, imi, insurance or reminder. */
data class DueAlert(
    val kind: String,
    val due: LocalDate,
    val subject: String = "",
    val amount: BigDecimal = BigDecimal.ZERO,
    val reminderId: String? = null,
)

/** [group] is income, expense or check (the owner decides whether it counts). */
data class TaxRow(
    val group: String,
    val day: LocalDate?,
    val text: String,
    val amount: BigDecimal,
    val estimated: Boolean = false,
)

data class TaxSummary(val year: Int, val rows: List<TaxRow>) {
    fun total(group: String): BigDecimal = rows.filter { it.group == group }.sumOf { it.amount }

    /** Text for a spreadsheet; a name must never be read as a formula. */
    fun csv(): String = buildString {
        append("Tipo;Data;Descricao;Valor;Estimado\r\n")
        for (row in rows) {
            val safe = row.text.replace(';', ',').replace('\n', ' ')
            val text = if (safe.isNotEmpty() && safe.first() in "=+-@") "'$safe" else safe
            append("${row.group};${row.day ?: ""};$text;${row.amount};")
            append(if (row.estimated) "sim\r\n" else "\r\n")
        }
    }
}
