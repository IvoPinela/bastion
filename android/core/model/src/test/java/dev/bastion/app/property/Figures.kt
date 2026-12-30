package dev.bastion.app.property

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull

internal fun d(text: String) = BigDecimal(text)

/** Compares amounts, not the number of decimals they are written with. */
internal fun assertAmount(expected: String, actual: BigDecimal?) {
    assertNotNull("expected $expected", actual)
    assertEquals("expected $expected, was $actual", 0, BigDecimal(expected).compareTo(actual))
}
