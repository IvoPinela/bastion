package dev.bastion.app.data.works

import dev.bastion.app.data.ApiClient
import dev.bastion.app.domain.works.InvoiceSuggestion
import dev.bastion.app.domain.works.SuggestedLine
import java.time.LocalDate
import org.json.JSONObject

/** The AI on the owner's server reads an invoice. Nothing is saved by it. */
interface InvoiceReader {
    /** False in the demo, which has no server to ask. */
    val available: Boolean

    /** [picture] is a JPEG, PNG or PDF. This takes minutes. */
    suspend fun read(houseId: String, picture: ByteArray): InvoiceSuggestion
}

class ApiInvoiceReader(private val client: ApiClient) : InvoiceReader {
    override val available = true

    override suspend fun read(houseId: String, picture: ByteArray): InvoiceSuggestion {
        val text = client.upload(
            listOf("houses", houseId, "vision", "invoice"), picture, emptyMap(), patient = true,
        )
        return client.read {
            val found = JSONObject(text)
            val lines = found.getJSONArray("lines")
            InvoiceSuggestion(
                supplier = found.getString("supplier"),
                date = found.getString("date").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                total = found.getString("total").takeIf { it.isNotEmpty() }?.toBigDecimal(),
                lines = List(lines.length()) {
                    val line = lines.getJSONObject(it)
                    SuggestedLine(
                        line.getString("amount"), line.getString("rate"),
                        line.getString("vat"), line.getString("description"),
                    )
                },
                checked = found.getBoolean("checked"),
            )
        }
    }
}

class DemoInvoiceReader : InvoiceReader {
    override val available = false

    override suspend fun read(houseId: String, picture: ByteArray) = InvoiceSuggestion()
}
