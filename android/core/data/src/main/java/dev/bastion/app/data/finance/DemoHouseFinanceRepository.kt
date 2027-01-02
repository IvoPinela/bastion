package dev.bastion.app.data.finance

import dev.bastion.app.data.demoText
import dev.bastion.app.domain.finance.PriceReference
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.finance.ExpenseRow
import dev.bastion.app.domain.finance.Factors
import dev.bastion.app.domain.finance.Finance
import dev.bastion.app.domain.finance.FixedCost
import dev.bastion.app.domain.finance.Listing
import dev.bastion.app.domain.finance.Loan
import dev.bastion.app.domain.finance.Payment
import dev.bastion.app.domain.finance.Profile
import dev.bastion.app.domain.finance.PropertyData
import dev.bastion.app.domain.finance.Rental
import dev.bastion.app.domain.finance.SALE
import dev.bastion.app.domain.finance.SimilarAnswer
import dev.bastion.app.domain.finance.VARIABLE
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

private fun d(text: String) = BigDecimal(text)

/** Invented figures kept in memory, the same house whatever the id. */
class DemoHouseFinanceRepository(today: LocalDate = LocalDate.now()) : HouseFinanceRepository {
    override val isDemo = true

    private fun newId() = UUID.randomUUID().toString()

    private var property = PropertyData(
        finance = Finance(purchasePrice = d("145000"), purchaseCosts = d("6200"),
            areaM2 = d("95"), saleFeeRate = d("5")),
        profile = Profile("apartment", "T3", "1000-001", "Lisboa", "Lisboa"),
        costs = listOf(
            FixedCost("condominium", d("45"), "monthly"),
            FixedCost("property_tax", d("240"), "yearly"),
            FixedCost("home_insurance", d("180"), "yearly"),
        ),
        payments = listOf(
            Payment(today.minusDays(200), d("14500")),
            Payment(today.minusDays(150), d("101500")),
        ),
        comparables = listOf(
            Comparable(newId(), demoText("T3 two streets away"), d("182000"), d("92"), true,
                today.minusDays(20), location = "1000-100 Lisboa"),
            Comparable(newId(), demoText("T3 near the school"), d("214000"), d("104"), false,
                today.minusDays(20), location = "1000-200 Lisboa"),
        ),
    )
    private var rental: Rental? = Rental(purchaseDate = LocalDate.of(2021, 6, 1),
        rent = d("750.00"), emptyMonths = d("1"), condominium = d("35.00"), imi = d("240.00"),
        insurance = d("180.00"), maintenance = d("400.00"))
    private var factors = Factors(medianPriceM2 = d("2000.00"), medianSource = demoText("Demo figure"))
    private var works = listOf(
        CondoWork(newId(), demoText("Roof repair"), today.year - 1, true, d("18000"), d("8.5"), 5, 12),
        CondoWork(newId(), demoText("External insulation (ETICS)"), today.year + 1, false, d("64000"),
            d("8.5"), 9, 12),
    )
    private val expenses = listOf(
        ExpenseRow(today.minusDays(40), "Tile Depot", d("820.00"), d("188.60")),
        ExpenseRow(today.minusDays(12), "Rui Plumbing", d("240.00"), d("55.20")),
    )

    override suspend fun property(houseId: String) = property
    override suspend fun saveFinance(houseId: String, finance: Finance) {
        property = property.copy(finance = finance)
    }
    override suspend fun loan(houseId: String): Loan = Loan(d("98500.00"), VARIABLE, d("2.150"),
        d("0.900"), 336, d("32.00"), d("116000.00"))
    override suspend fun rental(houseId: String) = rental
    override suspend fun saveRental(houseId: String, rental: Rental) {
        this.rental = rental
    }
    override suspend fun expenses(houseId: String) = expenses
    override suspend fun factors(houseId: String) = factors
    override suspend fun saveFactors(houseId: String, factors: Factors) {
        this.factors = factors
    }
    override suspend fun condoWorks(houseId: String) =
        works.sortedWith(compareBy<CondoWork>({ it.year }, { it.month }, { it.title }))
    override suspend fun addCondoWork(houseId: String, work: CondoWork) {
        works = works + work.copy(id = newId())
    }
    override suspend fun deleteCondoWork(houseId: String, workId: String) {
        works = works.filter { it.id != workId }
    }
    override suspend fun addComparable(houseId: String, comparable: Comparable) {
        property = property.copy(comparables = property.comparables + comparable.copy(id = newId()))
    }
    override suspend fun deleteComparable(houseId: String, comparableId: String) {
        property = property.copy(comparables = property.comparables.filter { it.id != comparableId })
    }

    override suspend fun priceReference(houseId: String) = PriceReference(
        "demo", d("2150"), municipality = property.profile.municipality)

    override suspend fun similar(houseId: String, operation: String, force: Boolean): SimilarAnswer {
        fun row(n: Int, name: String, sale: String, rent: String, area: String, rooms: Int) =
            Listing("demo-$operation-$n", name, d(if (operation == SALE) sale else rent), d(area),
                rooms, match = listOf(100, 90, 60, 45)[n], source = demoText("Example portal"))
        return SimilarAnswer(
            "demo",
            listOf(
                row(0, demoText("Example flat A"), "198000", "950", "92", 3),
                row(1, demoText("Example flat B"), "215000", "1050", "104", 3),
                row(2, demoText("Example flat C"), "176000", "850", "81", 2),
                row(3, demoText("Example flat D"), "232000", "1150", "110", 3),
            ),
        )
    }
}
