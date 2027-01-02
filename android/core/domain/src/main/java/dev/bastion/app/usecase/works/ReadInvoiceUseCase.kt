package dev.bastion.app.usecase.works

import dev.bastion.app.data.works.InvoiceReader
import javax.inject.Inject

class ReadInvoiceUseCase @Inject constructor(private val reader: InvoiceReader) {
    val available: Boolean get() = reader.available

    suspend operator fun invoke(houseId: String, picture: ByteArray) = reader.read(houseId, picture)
}
