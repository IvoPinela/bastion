package dev.bastion.app.domain

/* What another app shares with Bastion. Its name and declared type are not trusted. */

/** A picture larger than a file may be is still accepted: a smaller copy is made of it. */
const val MAX_SHARED_PICTURE = 25 * 1024 * 1024

class SharedFile(val name: String, val data: ByteArray) {
    val isPdf: Boolean get() = sharedType(data) == "pdf"
}

private val HEIC_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "mif1", "msf1")

/** The extension told by the content, or null if it is not a picture or a PDF. */
fun sharedType(data: ByteArray): String? {
    fun at(offset: Int, text: String) = data.size >= offset + text.length &&
        text.indices.all { data[offset + it] == text[it].code.toByte() }
    return when {
        at(0, "%PDF-") -> "pdf"
        at(0, "\u00ff\u00d8\u00ff") -> "jpg"
        at(0, "\u0089PNG") -> "png"
        at(0, "RIFF") && at(8, "WEBP") -> "webp"
        at(4, "ftyp") && HEIC_BRANDS.any { at(8, it) } -> "heic"
        else -> null
    }
}

/** The file to keep, named after its real type; null when it is refused. */
fun sharedFile(name: String, data: ByteArray, maxFile: Int): SharedFile? {
    val type = sharedType(data) ?: return null
    if (data.size > if (type == "pdf") maxFile else MAX_SHARED_PICTURE) return null
    val stem = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        .filterNot { it.isISOControl() }.take(80).ifBlank { "invoice" }
    return SharedFile("$stem.$type", data)
}
