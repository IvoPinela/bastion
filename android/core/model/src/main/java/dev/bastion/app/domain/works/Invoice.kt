package dev.bastion.app.domain.works

import java.math.BigDecimal
import java.time.LocalDate

/* What the server's AI read on an invoice, as in client/logic/forms.py. Already checked there. */

data class SuggestedLine(
    val amount: String,
    val rate: String,
    val vat: String = "",
    val description: String = "",
)

data class InvoiceSuggestion(
    val supplier: String = "",
    val date: LocalDate? = null,
    val total: BigDecimal? = null,
    val lines: List<SuggestedLine> = emptyList(),
    /** The lines add up to the total on the invoice. */
    val checked: Boolean = false,
) {
    val isEmpty: Boolean
        get() = supplier.isEmpty() && date == null && total == null && lines.isEmpty()
}

/** [complete] is false when something read was left out because the user had typed there. */
data class Filled(val form: ExpenseForm, val complete: Boolean)

/** Fills only what the user has not; lines are replaced only when none was typed into. */
fun ExpenseForm.withInvoice(found: InvoiceSuggestion): Filled {
    var form = this
    var complete = true
    if (found.supplier.isNotEmpty()) {
        if (supplier.isBlank()) form = form.copy(supplier = found.supplier) else complete = false
    }
    if (found.date != null) {
        if (!dateChosen) form = form.copy(spentOn = found.date) else complete = false
    }
    if (found.lines.isEmpty()) return Filled(form, complete)
    val typed = lines.size > 1 || lines.any {
        it.amount.isNotBlank() || it.vat.isNotBlank() || it.description.isNotBlank() ||
            it.newMaterial != null || it.rateChosen
    }
    if (typed) return Filled(form, false)
    val first = lines.first()
    form = form.copy(
        lines = found.lines.map {
            first.copy(amount = it.amount, rate = it.rate, vat = it.vat, description = it.description)
        },
    )
    return Filled(form, complete)
}
