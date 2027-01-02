package dev.bastion.app.domain

import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The same folders as client/logic/tenants.py: change both together. */
private val FOLDERS = mapOf(
    Phase.BEFORE to "1 Antes", Phase.AFTER to "2 Depois", Phase.DEPOSIT to "3 Caucao",
    Phase.CONTRACT to "4 Contrato", Phase.OTHER to "5 Outros",
)
private val PORTUGUESE = mapOf(
    "Tenant" to "Inquilino", "Came in" to "Entrou", "Left" to "Saiu", "Months" to "Meses",
    "Rent" to "Renda", "Received" to "Recebido", "Deposit" to "Caução",
    "Deposit returned" to "Caução devolvida", "Costs" to "Custos", "Profit" to "Lucro",
    "Phone" to "Telefone", "Email" to "Email", "Date" to "Data", "What" to "O quê",
    "Amount" to "Valor", "Details" to "Detalhes", "Deposit paid to you" to "Caução paga",
    "Deposit you gave back" to "Caução que devolveste", "Rent received" to "Renda recebida",
    "Repair" to "Reparação", "Contact" to "Contacto", "Note" to "Nota",
)
private val UNSAFE = Regex("[<>:\"/\\\\|?*\\x00-\\x1f]+")

/** One folder or file name: no separators, no dots that climb out. */
fun safePart(text: String): String =
    text.replace(UNSAFE, "-").trim(' ', '.', '-').take(60).ifEmpty { "sem-nome" }

private fun tenantFolder(house: String, tenant: Tenant) =
    "${safePart(house)}/Arrendamento/" + safePart(
        tenant.start.format(DateTimeFormatter.ofPattern("yyyy-MM")) + " " + safePart(tenant.name))

/** A spreadsheet must not read a name as a formula. */
private fun cell(value: String): String {
    val safe = if (value.startsWith("=") || value.startsWith("+") || value.startsWith("-")
        || value.startsWith("@")) "'$value" else value
    return if (safe.any { it in ";\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
}

private fun csv(rows: List<List<String>>): ByteArray =
    ("\uFEFF" + rows.joinToString("") { row -> row.joinToString(";", postfix = "\r\n") })
        .toByteArray(Charsets.UTF_8)

private data class Past(val day: LocalDate, val what: String, val amount: BigDecimal?,
                        val detail: String)

private fun past(tenant: Tenant, events: List<TenantEvent>): List<Past> {
    val rows = mutableListOf(Past(tenant.start, "Came in", tenant.rent, ""))
    if (tenant.deposit.signum() != 0) {
        rows += Past(tenant.start, "Deposit paid to you", tenant.deposit, "")
    }
    tenant.end?.let { end ->
        rows += Past(end, "Left", null, "")
        if (tenant.depositReturned.signum() != 0) {
            rows += Past(end, "Deposit you gave back", tenant.depositReturned, "")
        }
    }
    events.filter { it.tenantId == tenant.id }.forEach { event ->
        val what = when (event.kind) {
            EventKind.PAYMENT -> "Rent received"
            EventKind.REPAIR -> "Repair"
            EventKind.CONTACT -> "Contact"
            EventKind.NOTE -> "Note"
        }
        rows += Past(event.happened, what, event.amount,
            listOf(event.item, event.place, event.detail).filter { it.isNotEmpty() }
                .joinToString(" · "))
    }
    return rows.sortedByDescending { it.day }
}

/** A file of a tenant with what is in it. */
data class TenantDocument(val file: TenantFile, val data: ByteArray)

/** One folder per tenant with its five parts, which exist even when empty, and summaries. */
fun writeTenantZip(
    out: OutputStream, house: String, tenants: List<Tenant>, events: List<TenantEvent>,
    documents: List<TenantDocument>, today: LocalDate, locale: Locale = Locale.getDefault(),
) {
    fun word(text: String) = if (isPortuguese(locale)) PORTUGUESE[text] ?: text else text
    fun amount(value: BigDecimal) = numberText(value, 2, locale)
    ZipOutputStream(out).use { zip ->
        fun add(path: String, data: ByteArray) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(data)
            zip.closeEntry()
        }
        val ordered = tenants.sortedBy { it.start }
        val summary = listOf(listOf("Tenant", "Came in", "Left", "Months", "Rent", "Received",
            "Deposit", "Deposit returned", "Costs", "Profit", "Phone", "Email").map(::word)) +
            ordered.map { t ->
                val r = result(t, today, events)
                listOf(cell(t.name), dayText(t.start), t.end?.let(::dayText).orEmpty(),
                    r.months.toString()) + listOf(t.rent, r.collected, t.deposit,
                    t.depositReturned, r.costs, r.profit).map { cell(amount(it)) } +
                    listOf(cell(t.phone), cell(t.email))
            }
        add("${safePart(house)}/Arrendamento/resumo.csv", csv(summary))
        ordered.forEach { tenant ->
            val base = tenantFolder(house, tenant)
            val lines = listOf(listOf("Date", "What", "Amount", "Details").map(::word)) +
                past(tenant, events).map {
                    listOf(dayText(it.day), word(it.what),
                        it.amount?.takeIf { a -> a.signum() != 0 }?.let { a -> cell(amount(a)) }
                            .orEmpty(), cell(it.detail))
                }
            add("$base/historico.csv", csv(lines))
            FOLDERS.values.forEach { add("$base/$it/", ByteArray(0)) }
        }
        val used = mutableSetOf<String>()
        documents.forEach { (file, data) ->
            val tenant = tenants.firstOrNull { it.id == file.tenantId } ?: return@forEach
            val base = tenantFolder(house, tenant) + "/" + FOLDERS.getValue(file.phase)
            var path = "$base/${safePart(file.name)}"
            var number = 2
            while (!used.add(path)) path = "$base/${number++} ${safePart(file.name)}"
            add(path, data)
        }
    }
}
