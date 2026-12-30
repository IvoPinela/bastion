package dev.bastion.app

import dev.bastion.core.network.R

import dev.bastion.app.data.Session
import dev.bastion.app.data.errorText
import dev.bastion.app.data.serverAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInTest {
    @Test fun onlyPlainHttpsAddresses() {
        assertEquals("https://api.example.com", serverAddress(" https://api.example.com/ "))
        assertEquals("https://example.com:8443/bastion",
            serverAddress("https://example.com:8443/bastion/"))
        listOf("", "http://192.168.1.10:8000", "api.example.com", "https://",
            "https://user:secret@example.com", "https://example.com/?a=1")
            .forEach { assertNull(it, serverAddress(it)) }
    }

    @Test fun refreshedAMinuteBeforeExpiry() {
        val session = Session("access", "refresh", expiresAtMillis = 100_000)
        assertFalse(session.expiring(nowMillis = 39_000))
        assertTrue(session.expiring(nowMillis = 41_000))
    }

    @Test fun statusPicksTheMessage() {
        assertEquals(R.string.api_error_forbidden, errorText(403))
        assertEquals(R.string.api_error_unavailable, errorText(503))
        assertEquals(R.string.api_error_unexpected, errorText(418))
    }
}
