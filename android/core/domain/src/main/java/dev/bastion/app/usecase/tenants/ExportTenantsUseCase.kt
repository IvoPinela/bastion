package dev.bastion.app.usecase.tenants

import dev.bastion.app.data.Repository
import dev.bastion.app.domain.TenantDocument
import dev.bastion.app.domain.writeTenantZip
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** More than this would not fit comfortably in the memory of a phone. */
private const val MAX_TOTAL_BYTES = 150L * 1024 * 1024

/** The ZIP and how many files could not be put in it. */
class TenantExport(val zip: ByteArray, val missing: Int)

class ExportTenantsUseCase @Inject constructor(private val repository: Repository) {
    suspend operator fun invoke(houseId: String, houseName: String): TenantExport {
        val tenants = repository.tenants(houseId)
        val events = repository.events(houseId)
        var missing = 0
        var total = 0L
        val documents = repository.files(houseId).mapNotNull { file ->
            // The demo keeps no file, and then only the folders are written.
            val url = repository.fileUrl(houseId, file.id) ?: return@mapNotNull null
            val data = download(url)?.takeIf { total + it.size <= MAX_TOTAL_BYTES }
            if (data == null) missing++ else total += data.size
            data?.let { TenantDocument(file, it) }
        }
        return withContext(Dispatchers.Default) {
            val out = ByteArrayOutputStream()
            writeTenantZip(out, houseName, tenants, events, documents, LocalDate.now())
            TenantExport(out.toByteArray(), missing)
        }
    }

    /** A short-lived address that needs no sign-in header, as when a file is opened. */
    private suspend fun download(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            try {
                if (connection.responseCode != 200) null
                else connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            null
        }
    }
}
