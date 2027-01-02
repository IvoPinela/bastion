package dev.bastion.app

import dev.bastion.app.domain.Phase
import dev.bastion.app.domain.Tenant
import dev.bastion.app.domain.TenantDocument
import dev.bastion.app.domain.TenantFile
import dev.bastion.app.domain.safePart
import dev.bastion.app.domain.writeTenantZip
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TenantZipTest {
    @Test
    fun namesCannotClimbOutOfTheFolder() {
        assertEquals("etc-passwd", safePart("../../etc/passwd"))
        assertEquals("sem-nome", safePart(".."))
    }

    @Test
    fun foldersAndFilesOfEachTenant() {
        val tenant = Tenant("t", "=Ana", LocalDate.of(2026, 3, 1))
        val file = TenantDocument(TenantFile("f", "t", Phase.BEFORE, "sala.jpg"), byteArrayOf(1))
        val out = ByteArrayOutputStream()
        writeTenantZip(out, "Casa", listOf(tenant), emptyList(), listOf(file, file),
            LocalDate.of(2027, 1, 2), Locale("pt", "PT"))
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes() }
        }
        val base = "Casa/Arrendamento/2026-03 =Ana"
        assertTrue("$base/1 Antes/sala.jpg" in entries)
        assertTrue("$base/1 Antes/2 sala.jpg" in entries)
        assertTrue("$base/5 Outros/" in entries)
        val summary = entries.getValue("Casa/Arrendamento/resumo.csv").toString(Charsets.UTF_8)
        assertTrue(summary.contains("Inquilino") && summary.contains("'=Ana"))
    }
}
