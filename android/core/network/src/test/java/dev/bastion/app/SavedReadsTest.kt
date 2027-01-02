package dev.bastion.app

import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.AuthClient
import dev.bastion.app.data.CachedRead
import dev.bastion.app.data.FreshOnly
import dev.bastion.app.data.Messages
import dev.bastion.app.data.ReadCache
import dev.bastion.app.data.TokenVault
import dev.bastion.app.data.UnreachableException
import dev.bastion.app.data.cacheable
import dev.bastion.app.data.saved
import dev.bastion.app.data.savedThenFresh
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedReadsTest {
    private val offline = OkHttpClient.Builder()
        .addInterceptor { throw IOException("no network") }.build()
    private val messages = Messages { "message" }
    private val vault = object : TokenVault {
        var token: String? = "remembered"
        override fun load() = token
        override fun save(refreshToken: String) { token = refreshToken }
        override fun clear() { token = null }
    }
    private val cache = object : ReadCache {
        val kept = mutableMapOf("https://api.example.com|me" to mutableMapOf(
            "houses" to CachedRead("[1]", 7L)))
        override fun get(owner: String, key: String) = kept[owner]?.get(key)
        override fun put(owner: String, key: String, text: String) = Unit
        override fun remove(owner: String, key: String) = Unit
        override fun signedIn(address: String, user: String) = Unit
    }

    private fun client() = ApiClient(
        "https://api.example.com",
        // Renewing the stored token fails the same way as with no network at all.
        object : AuthClient("https://auth.example.com", "key", messages, offline) {
            override suspend fun refresh(refreshToken: String) =
                throw UnreachableException("no network")
        },
        vault, messages, offline, cache,
    )

    @Test fun resumedWithoutAServerShowsWhatWasSavedAndSaysSo() = runBlocking {
        val client = client().apply { resume("me") }
        assertEquals("[1]", client.get(listOf("houses")))
        assertEquals(mapOf("houses" to 7L), client.savedReads.value)
        assertEquals("remembered", vault.token) // kept for when the server answers
    }

    @Test fun savedAnswersAreNotUsedForAnotherPersonOrWhenFreshIsAsked() {
        val other = client().apply { resume("someone") }
        assertThrows(UnreachableException::class.java) {
            runBlocking { other.get(listOf("houses")) }
        }
        val mine = client().apply { resume("me") }
        assertThrows(UnreachableException::class.java) {
            runBlocking { withContext(FreshOnly) { mine.get(listOf("houses")) } }
        }
    }

    @Test fun savedOnlyNeitherAsksTheServerNorMarksAnything() = runBlocking {
        val client = client().apply { resume("me") }
        assertEquals("[1]", saved { client.get(listOf("houses")) })
        assertNull(saved { client.get(listOf("budget")) })
        assertTrue(client.savedReads.value.isEmpty())
    }

    @Test fun savedIsShownAtOnceAndNeverAsCurrentWithoutAServer() = runBlocking {
        val client = client().apply { resume("me") }
        val shown = mutableListOf<Pair<String, Boolean>>()
        savedThenFresh(true, { client.get(listOf("houses")) }) { text, current ->
            shown += text to current
        }
        assertEquals(listOf("[1]" to false, "[1]" to false), shown)
        assertEquals(mapOf("houses" to 7L), client.savedReads.value)
    }

    @Test fun linksAndTokensAreNeverKept() {
        assertTrue(cacheable(listOf("budget")))
        assertTrue(cacheable(listOf("houses", "h", "expenses")))
        assertFalse(cacheable(listOf("houses", "h", "expenses", "e", "attachments", "a", "url")))
        assertFalse(cacheable(listOf("houses", "h", "scanners")))
        assertFalse(cacheable(listOf("houses", "h", "tenant-files", "f", "url")))
    }
}
