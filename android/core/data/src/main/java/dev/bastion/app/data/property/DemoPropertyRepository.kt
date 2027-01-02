package dev.bastion.app.data.property

import dev.bastion.app.data.demoText
import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.Condition
import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.Document
import dev.bastion.app.domain.property.DocumentKind
import dev.bastion.app.domain.property.Finance
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.LoanChange
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.property.PostalInfo
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.domain.property.Property
import dev.bastion.app.domain.property.PropertyType
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.Rental
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

private fun newId() = UUID.randomUUID().toString()

/** Invented figures kept in memory, the same as the desktop demo. */
class DemoPropertyRepository(today: LocalDate = LocalDate.now()) : PropertyRepository {
    private class Record(
        var property: Property = Property(),
        var works: BigDecimal = BigDecimal.ZERO,
        var loan: Loan? = null,
        var changes: List<LoanChange> = emptyList(),
        var rental: Rental? = null,
    )

    private val seed = Record(
        property = Property(
            finance = Finance(
                purchasePrice = BigDecimal("145000"), purchaseCosts = BigDecimal("6200"),
                areaM2 = BigDecimal("95"), saleFeeRate = BigDecimal("5"),
            ),
            profile = Profile(
                type = PropertyType.APARTMENT, typology = "T3", buildYear = 1988,
                condition = Condition.RENOVATING, energyClass = "D", energyYear = 2025,
                address = demoText("Oak Street 12, 2nd floor"), postalCode = "1000-001", city = "Lisboa",
                municipality = "Lisboa", district = "Lisboa",
            ),
            costs = listOf(
                FixedCost(newId(), CostKind.CONDOMINIUM, BigDecimal("45"), Frequency.MONTHLY),
                FixedCost(newId(), CostKind.HOME_INSURANCE, BigDecimal("180"), Frequency.YEARLY),
                FixedCost(newId(), CostKind.LIFE_INSURANCE, BigDecimal("32"), Frequency.MONTHLY),
                FixedCost(newId(), CostKind.PROPERTY_TAX, BigDecimal("240"), Frequency.YEARLY),
            ),
            payments = listOf(
                Payment(newId(), today.minusDays(200), demoText("Reservation deposit"), BigDecimal("14500")),
                Payment(newId(), today.minusDays(150), demoText("Deed"), BigDecimal("101500")),
            ),
            comparables = listOf(
                Comparable(newId(), demoText("T3 two streets away"), BigDecimal("182000"), BigDecimal("92"),
                    true, today.minusDays(20), location = "1000-100 Lisboa"),
                Comparable(newId(), demoText("T3 near the school"), BigDecimal("214000"), BigDecimal("104"),
                    false, today.minusDays(20), location = "1000-200 Lisboa"),
            ),
        ),
        works = BigDecimal("8345.00"),
        changes = listOf(
            LoanChange(newId(), today.minusDays(95), RateType.VARIABLE, BigDecimal("2.150"),
                BigDecimal("0.900"), BigDecimal("99100.00"), 339, BigDecimal("3.650")),
        ),
        loan = Loan(
            BigDecimal("98500.00"), RateType.VARIABLE, BigDecimal("2.150"), BigDecimal("0.900"),
            336, BigDecimal("32.00"), BigDecimal("116000.00"),
        ),
        rental = Rental(
            purchaseDate = LocalDate.of(2021, 6, 1), rent = BigDecimal("750.00"),
            emptyMonths = BigDecimal("1"), condominium = BigDecimal("35.00"),
            imi = BigDecimal("240.00"), insurance = BigDecimal("180.00"),
            maintenance = BigDecimal("400.00"),
        ),
    )

    private val records = mutableMapOf("demo-house" to seed)

    private fun record(houseId: String) = records.getOrPut(houseId) { Record() }

    private fun change(houseId: String, edit: (Property) -> Property) {
        record(houseId).let { it.property = edit(it.property) }
    }

    override suspend fun property(houseId: String): Property = record(houseId).property
    override suspend fun worksSpent(houseId: String): BigDecimal = record(houseId).works

    override suspend fun saveFinance(houseId: String, finance: Finance) =
        change(houseId) { it.copy(finance = finance) }

    override suspend fun saveProfile(houseId: String, profile: Profile) =
        change(houseId) { it.copy(profile = profile) }

    override suspend fun lookupPostalCode(code: String): PostalInfo =
        // An invented place in Lisbon for each code, so that the demo map has something to show.
        PostalInfo("Lisboa", "Lisboa", "Lisboa",
            listOf(demoText("Oak Street"), demoText("Example Avenue")),
            38.72 + (code.hashCode().mod(100) - 50) / 5000.0,
            -9.14 + (code.reversed().hashCode().mod(100) - 50) / 5000.0)

    override suspend fun addCost(houseId: String, cost: FixedCost) =
        change(houseId) { it.copy(costs = it.costs + cost.copy(id = newId())) }

    override suspend fun deleteCost(houseId: String, costId: String) =
        change(houseId) { p -> p.copy(costs = p.costs.filter { it.id != costId }) }

    override suspend fun addPayment(houseId: String, payment: Payment) =
        change(houseId) { p ->
            p.copy(payments = (p.payments + payment.copy(id = newId())).sortedBy { it.paidOn })
        }

    override suspend fun deletePayment(houseId: String, paymentId: String) =
        change(houseId) { p -> p.copy(payments = p.payments.filter { it.id != paymentId }) }

    override suspend fun addComparable(houseId: String, comparable: Comparable) =
        change(houseId) { it.copy(comparables = it.comparables + comparable.copy(id = newId())) }

    override suspend fun deleteComparable(houseId: String, comparableId: String) =
        change(houseId) { p ->
            p.copy(comparables = p.comparables.filter { it.id != comparableId })
        }

    override suspend fun addDocument(
        houseId: String, kind: DocumentKind, name: String, data: ByteArray,
    ) = change(houseId) { it.copy(documents = it.documents + Document(newId(), kind, name)) }

    override suspend fun documentUrl(houseId: String, documentId: String): String? = null

    override suspend fun deleteDocument(houseId: String, documentId: String) =
        change(houseId) { p -> p.copy(documents = p.documents.filter { it.id != documentId }) }

    override suspend fun loan(houseId: String): Loan? = record(houseId).loan

    override suspend fun saveLoan(houseId: String, loan: Loan) {
        record(houseId).loan = loan
    }

    override suspend fun deleteLoan(houseId: String) {
        record(houseId).loan = null
    }

    override suspend fun loanChanges(houseId: String): List<LoanChange> = record(houseId).changes

    override suspend fun addLoanChange(houseId: String, change: LoanChange) {
        record(houseId).let { it.changes = it.changes + change.copy(id = newId()) }
    }

    override suspend fun deleteLoanChange(houseId: String, changeId: String) {
        record(houseId).let { r -> r.changes = r.changes.filter { it.id != changeId } }
    }

    override suspend fun rental(houseId: String): Rental? = record(houseId).rental

    override suspend fun saveRental(houseId: String, rental: Rental) {
        record(houseId).rental = rental
    }
}
