package dev.bastion.app.domain.finance

import java.math.BigDecimal

/** Everything the exported report is built from. */
data class ReportData(
    val houseName: String,
    val property: PropertyData,
    val factors: Factors,
    val loan: Loan?,
    val plan: LoanPlan?,
    val works: BigDecimal,
    val valuation: Valuation,
    val growthRate: BigDecimal,
    val years: List<OutlookYear>,
    val expenses: List<ExpenseRow>,
    val condo: List<CondoWork>,
)

data class ReportSection(val heading: String, val rows: List<List<String>>)

private val PLAIN_NUMBER = Regex("""-?\d+([.,]\d+)?""")

/** A text that starts like a formula is quoted, so that it never runs in a spreadsheet. */
private fun csvCell(value: String): String {
    val safe = if (value.isNotEmpty() && value[0] in "=+-@\t\r" && !PLAIN_NUMBER.matches(value)) {
        "'$value"
    } else value
    return if (safe.any { it in ";\"\n\r" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
}

/** Semicolons and a byte order mark, as Excel in Portugal expects. */
fun csv(sections: List<ReportSection>): String = buildString {
    append('\uFEFF')
    for (section in sections) {
        if (section.heading.isNotEmpty()) append(csvCell(section.heading)).append("\r\n")
        section.rows.forEach { row -> append(row.joinToString(";", transform = ::csvCell)).append("\r\n") }
        append("\r\n")
    }
}
