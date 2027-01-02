package dev.bastion.app.domain.property

import dev.bastion.app.domain.ZERO
import java.math.BigDecimal
import java.time.LocalDate

/** Purchase and value figures. Zero means "not set". */
data class Finance(
    val purchasePrice: BigDecimal = ZERO,
    val purchaseCosts: BigDecimal = ZERO,
    val areaM2: BigDecimal = ZERO,
    val referencePriceM2: BigDecimal = ZERO,
    val estimatedValue: BigDecimal = ZERO,
    val saleFeeRate: BigDecimal = ZERO,
)

enum class PropertyType(val wire: String) {
    NOT_SET(""), APARTMENT("apartment"), HOUSE("house"), LAND("land"), OTHER("other")
}

enum class Condition(val wire: String) {
    NOT_SET(""), NEW("new"), GOOD("good"), NEEDS_WORK("needs_work"),
    RENOVATING("renovating"), RUIN("ruin")
}

val ENERGY_CLASSES = listOf("A+", "A", "B", "B-", "C", "D", "E", "F")

/** How long a home's energy certificate is normally valid, in years. */
const val CERTIFICATE_YEARS = 10

/** What the house is and where it is. Empty text or zero means "not set". */
data class Profile(
    val type: PropertyType = PropertyType.NOT_SET,
    val typology: String = "",
    val buildYear: Int = 0,
    val condition: Condition = Condition.NOT_SET,
    val energyClass: String = "",
    val energyYear: Int = 0,
    val address: String = "",
    val postalCode: String = "",
    val city: String = "",
    val municipality: String = "",
    val district: String = "",
    val appraisalValue: BigDecimal = ZERO,
    val appraisalDate: LocalDate? = null,
) {
    fun age(today: LocalDate): Int? =
        if (buildYear == 0) null else maxOf(today.year - buildYear, 0)

    fun certificateUntil(): Int? = if (energyYear == 0) null else energyYear + CERTIFICATE_YEARS

    /** Street, postal code and town, as one line. */
    val place: String
        get() = listOf(
            address,
            listOf(postalCode, city).filter { it.isNotEmpty() }.joinToString(" "),
        ).filter { it.isNotEmpty() }.joinToString(", ")

    /** What to search for in a maps application. */
    val mapQuery: String
        get() = listOf(place, municipality).filter { it.isNotEmpty() }.joinToString(", ")
}

enum class CostKind(val wire: String) {
    CONDOMINIUM("condominium"), HOME_INSURANCE("home_insurance"),
    LIFE_INSURANCE("life_insurance"), MORTGAGE("mortgage"), PROPERTY_TAX("property_tax"),
    WATER("water"), ELECTRICITY("electricity"), GAS("gas"), INTERNET("internet"), OTHER("other")
}

enum class Frequency(val wire: String, val perYear: Int) {
    MONTHLY("monthly", 12), QUARTERLY("quarterly", 4), YEARLY("yearly", 1)
}

data class FixedCost(
    val id: String?,
    val kind: CostKind,
    val amount: BigDecimal,
    val frequency: Frequency,
    val note: String = "",
    val endsOn: LocalDate? = null,
) {
    val yearly: BigDecimal get() = amount * frequency.perYear.toBigDecimal()
}

data class Payment(
    val id: String?,
    val paidOn: LocalDate,
    val description: String,
    val amount: BigDecimal,
)

data class Comparable(
    val id: String?,
    val description: String,
    val price: BigDecimal,
    val areaM2: BigDecimal,
    val sold: Boolean,
    val seenOn: LocalDate,
    val link: String = "",
    val location: String = "",
)

enum class DocumentKind(val wire: String) {
    CONTRACT("contract"), DEED("deed"), FLOOR_PLAN("floor_plan"),
    ENERGY_CERTIFICATE("energy_certificate"), INSURANCE("insurance"), OTHER("other")
}

data class Document(val id: String, val kind: DocumentKind, val name: String)

data class Property(
    val finance: Finance = Finance(),
    val profile: Profile = Profile(),
    val costs: List<FixedCost> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val comparables: List<Comparable> = emptyList(),
    val documents: List<Document> = emptyList(),
)

/** What the public postal code service knows. */
data class PostalInfo(
    val city: String,
    val municipality: String,
    val district: String,
    val streets: List<String>,
    /** The middle of the addresses of the code, when the service knows it. */
    val latitude: Double? = null,
    val longitude: Double? = null,
)
