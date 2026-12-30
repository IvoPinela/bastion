package dev.bastion.app.finance

import dev.bastion.app.domain.finance.*
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketTest {
    @Test fun euriborKeepsOnlyRealValuesOldestFirst() {
        val text = "KEY,TIME_PERIOD,OBS_VALUE\na,2026-11,2.787\na,2026-10,2.6\n" +
            "a,bad,1\na,2026-12,NaN\n"
        assertEquals(listOf("2026-10" to BigDecimal("2.6"), "2026-11" to BigDecimal("2.787")),
            parseEuribor(text))
        assertThrows(IllegalArgumentException::class.java) { parseEuribor("<html>") }
    }

    private val items = listOf(
        FeedItem("Nova lei das rendas - ECO", "https://example.pt/a", "ECO",
            "Wed, 30 Dec 2026 13:36:26 GMT"),
        FeedItem("Mau", "javascript:alert(1)"),
        FeedItem("Portaria n.º 1/2026  -  Diário da República de 2026-12-29",
            "https://example.pt/b.pdf",
            description = "Aprova o regime do arrendamento apoiado."),
    )

    @Test fun headlinesDropUnsafeLinksAndFilterTheGazette() {
        val news = newsOf(items)
        assertEquals("Nova lei das rendas", news.first().title)
        assertTrue(news.all { it.link.startsWith("https://") })
        val law = officialNews(items).single()
        assertEquals("Portaria n.º 1/2026: Aprova o regime do arrendamento apoiado.", law.title)
        assertEquals(LocalDate.of(2026, 12, 29), law.day)
    }

    @Test fun aPastedAdvertIsRead() {
        val found = readListing("https://example.pt/x.\nApartamento T3 na baixa\n" +
            "1 250,50 €/m²\n215 000 €\n104 m²\n1000-001 Lisboa")
        assertEquals("Apartamento T3 na baixa", found.title)
        same("215000", found.price)
        same("104", found.area)
        assertEquals("T3", found.typology)
        assertEquals("https://example.pt/x", found.url)
        assertEquals("1000-001", found.postalCode)
    }

    @Test fun mediansFiltersAndLinks() {
        val one = Listing("1", "a", BigDecimal("100000"), BigDecimal("50"), 2)
        val two = Listing("2", "b", BigDecimal("200000"), BigDecimal("0"), 3)
        same("150000", middleOf(listOf(one.price, two.price)))
        same("2000", middleOf(listOf(one.perM2, two.perM2)))
        assertEquals(listOf(two), filtered(listOf(one, two), rooms = 3))
        assertEquals(3, roomsOf("T3+1"))
        assertEquals(emptyList<Pair<String, String>>(), portalLinks(SALE, Profile()))
        assertEquals("Google Maps",
            portalLinks(SALE, Profile(city = "Lisboa")).first().first)
    }

    @Test fun csvNeverRunsAsAFormula() {
        val text = csv(listOf(ReportSection("A", listOf(listOf("=1+1", "-2.50", "a;b")))))
        assertEquals("\uFEFFA\r\n'=1+1;-2.50;\"a;b\"\r\n\r\n", text)
    }
}
