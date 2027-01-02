package dev.bastion.app

import dev.bastion.app.domain.dayText
import dev.bastion.app.domain.dayTimeText
import dev.bastion.app.domain.euroText
import dev.bastion.app.domain.localDecimals
import dev.bastion.app.domain.monthText
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private val portugal = Locale.forLanguageTag("pt-PT")

    @Test
    fun eurosInPortugueseAlwaysSeparateThousands() {
        assertEquals("1\u00A0234,50\u00A0€", euroText(BigDecimal("1234.5"), portugal))
        assertEquals("-12,00\u00A0€", euroText(BigDecimal("-12"), portugal))
        assertEquals("2,5", localDecimals("2.5", portugal))
    }

    @Test
    fun otherLanguagesWriteEurosAsInEnglish() {
        for (locale in listOf(Locale.UK, Locale.US, Locale.FRANCE, Locale.GERMANY)) {
            assertEquals("€1,234.50", euroText(BigDecimal("1234.5"), locale))
            assertEquals("2.5", localDecimals("2.5", locale))
        }
    }

    @Test
    fun datesAreDayMonthYear() {
        assertEquals("22/01/2027", dayText(LocalDate.of(2027, 1, 22)))
        assertEquals("22/01/2027 09:05", dayTimeText(LocalDateTime.of(2027, 1, 22, 9, 5)))
        assertEquals("01/2027", monthText(LocalDate.of(2027, 1, 22)))
    }
}
