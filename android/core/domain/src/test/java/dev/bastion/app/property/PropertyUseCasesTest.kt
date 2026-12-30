package dev.bastion.app.property

import dev.bastion.app.data.property.DemoPropertyRepository
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.usecase.property.ChangeLoanConditionsUseCase
import dev.bastion.app.usecase.property.GetPropertyUseCase
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PropertyUseCasesTest {
    private val today = LocalDate.of(2026, 12, 30)
    private val repository = DemoPropertyRepository(today)

    @Test fun theDemoHouseHasEveryFigure() = runBlocking {
        val found = GetPropertyUseCase(repository)("demo-house", today)
        assertNotNull(found.plan)
        assertNotNull(found.valuation.value)
        assertNotNull(found.investment?.rented)
    }

    @Test fun anEmptyHouseHasNone() = runBlocking {
        val found = GetPropertyUseCase(repository)("other", today)
        assertNull(found.loan)
        assertNull(found.investment)
    }

    @Test fun newConditionsAreRecordedAndStored() = runBlocking {
        val loan = repository.loan("demo-house")!!
        ChangeLoanConditionsUseCase(repository)(
            "demo-house", loan, today, RateType.FIXED, BigDecimal("3.5"), BigDecimal("0.9"),
        )
        val after = repository.loan("demo-house")!!
        assertEquals(0, BigDecimal("3.5").compareTo(after.annualRate))
        val change = repository.loanChanges("demo-house").single()
        assertEquals(0, loan.annualRate.compareTo(change.previousRate))
    }
}
