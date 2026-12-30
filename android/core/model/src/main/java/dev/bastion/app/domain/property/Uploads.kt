package dev.bastion.app.domain.property

/** The server and the storage bucket enforce the same limit. */
const val MAX_DOCUMENT_BYTES = 10 * 1024 * 1024

/** Whether the first bytes are those of a PDF. */
fun isPdf(data: ByteArray): Boolean =
    data.size >= 5 && String(data, 0, 5, Charsets.US_ASCII) == "%PDF-"
