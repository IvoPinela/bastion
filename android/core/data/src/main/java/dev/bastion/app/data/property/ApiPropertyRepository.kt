package dev.bastion.app.data.property

import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.money
import dev.bastion.app.data.text
import dev.bastion.app.domain.property.Comparable
import dev.bastion.app.domain.property.Condition
import dev.bastion.app.domain.property.Contract
import dev.bastion.app.domain.property.CostKind
import dev.bastion.app.domain.property.Document
import dev.bastion.app.domain.property.DocumentKind
import dev.bastion.app.domain.property.Finance
import dev.bastion.app.domain.property.FixedCost
import dev.bastion.app.domain.property.Frequency
import dev.bastion.app.domain.property.Loan
import dev.bastion.app.domain.property.LoanChange
import dev.bastion.app.domain.property.MAX_DOCUMENT_BYTES
import dev.bastion.app.domain.property.Payment
import dev.bastion.app.domain.property.PostalInfo
import dev.bastion.app.domain.property.Profile
import dev.bastion.app.domain.property.Property
import dev.bastion.app.domain.property.PropertyType
import dev.bastion.app.domain.property.RateType
import dev.bastion.app.domain.property.Rental
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

private fun <T> JSONArray.rows(build: (JSONObject) -> T): List<T> =
    List(length()) { build(getJSONObject(it)) }

private fun JSONObject.date(name: String): LocalDate? =
    if (isNull(name)) null else LocalDate.parse(getString(name))

/** An empty object means that nothing was saved yet. */
private fun finance(row: JSONObject): Finance =
    if (row.length() == 0) Finance() else Finance(
        purchasePrice = row.money("purchase_price"),
        purchaseCosts = row.money("purchase_costs"),
        areaM2 = row.money("area_m2"),
        referencePriceM2 = row.money("reference_price_m2"),
        estimatedValue = row.money("estimated_value"),
        saleFeeRate = row.money("sale_fee_rate"),
    )

private fun profile(row: JSONObject): Profile =
    if (row.length() == 0) Profile() else Profile(
        type = PropertyType.entries.firstOrNull { it.wire == row.text("property_type") }
            ?: PropertyType.NOT_SET,
        typology = row.text("typology"),
        buildYear = row.optInt("build_year"),
        condition = Condition.entries.firstOrNull { it.wire == row.text("condition") }
            ?: Condition.NOT_SET,
        energyClass = row.text("energy_class"),
        energyYear = row.optInt("energy_year"),
        address = row.text("address"),
        postalCode = row.text("postal_code"),
        city = row.text("city"),
        municipality = row.text("municipality"),
        district = row.text("district"),
        appraisalValue = row.money("appraisal_value"),
        appraisalDate = row.date("appraisal_date"),
    )

private fun rateType(row: JSONObject): RateType =
    if (row.getString("rate_type") == RateType.FIXED.wire) RateType.FIXED else RateType.VARIABLE

class ApiPropertyRepository(private val client: ApiClient) : PropertyRepository {
    private fun path(houseId: String, vararg more: String) = listOf("houses", houseId, *more)

    override suspend fun property(houseId: String): Property {
        val text = client.get(path(houseId, "property"))
        return client.read {
            val body = JSONObject(text)
            Property(
                finance = finance(body.getJSONObject("finance")),
                profile = profile(body.getJSONObject("profile")),
                costs = body.getJSONArray("costs").rows { row ->
                    FixedCost(
                        row.getString("id"),
                        CostKind.entries.firstOrNull { it.wire == row.getString("kind") }
                            ?: CostKind.OTHER,
                        row.money("amount"),
                        Frequency.entries.firstOrNull { it.wire == row.getString("frequency") }
                            ?: throw client.unexpected(),
                        row.text("note"),
                        row.text("ends_on").ifEmpty { null }?.let(LocalDate::parse),
                    )
                },
                payments = body.getJSONArray("payments").rows {
                    Payment(it.getString("id"), LocalDate.parse(it.getString("paid_on")),
                        it.text("description"), it.money("amount"))
                },
                comparables = body.getJSONArray("comparables").rows {
                    Comparable(it.getString("id"), it.getString("description"), it.money("price"),
                        it.money("area_m2"), it.getBoolean("sold"),
                        LocalDate.parse(it.getString("seen_on")), it.text("link"),
                        it.optString("location", ""))
                },
                documents = body.getJSONArray("documents").rows { row ->
                    Document(
                        row.getString("id"),
                        DocumentKind.entries.firstOrNull { it.wire == row.getString("kind") }
                            ?: DocumentKind.OTHER,
                        // Stored as "<random>-<name>".
                        row.getString("storage_path").substringAfterLast('/').substringAfter('-'),
                    )
                },
            )
        }
    }

    override suspend fun worksSpent(houseId: String): BigDecimal {
        val text = client.get(path(houseId, "summary"))
        return client.read {
            JSONObject(text).getJSONObject("house").getJSONObject("spent").money("total")
        }
    }

    override suspend fun saveFinance(houseId: String, finance: Finance) {
        val body = JSONObject()
            .put("purchase_price", finance.purchasePrice.toPlainString())
            .put("purchase_costs", finance.purchaseCosts.toPlainString())
            .put("area_m2", finance.areaM2.toPlainString())
            .put("reference_price_m2", finance.referencePriceM2.toPlainString())
            .put("estimated_value", finance.estimatedValue.toPlainString())
            .put("sale_fee_rate", finance.saleFeeRate.toPlainString())
        client.put(path(houseId, "property", "finance"), body)
    }

    override suspend fun saveProfile(houseId: String, profile: Profile) {
        val body = JSONObject()
            .put("property_type", profile.type.wire)
            .put("typology", profile.typology)
            .put("build_year", profile.buildYear)
            .put("condition", profile.condition.wire)
            .put("energy_class", profile.energyClass)
            .put("energy_year", profile.energyYear)
            .put("address", profile.address)
            .put("postal_code", profile.postalCode)
            .put("city", profile.city)
            .put("municipality", profile.municipality)
            .put("district", profile.district)
            .put("appraisal_value", profile.appraisalValue.toPlainString())
            .put("appraisal_date", profile.appraisalDate?.toString() ?: JSONObject.NULL)
        client.put(path(houseId, "property", "profile"), body)
    }

    override suspend fun lookupPostalCode(code: String): PostalInfo {
        val text = client.get(listOf("postal-codes", code))
        return client.read {
            val body = JSONObject(text)
            val streets = body.getJSONArray("streets")
            PostalInfo(body.text("city"), body.text("municipality"), body.text("district"),
                List(streets.length()) { streets.getString(it) },
                body.optDouble("latitude").takeUnless { it.isNaN() },
                body.optDouble("longitude").takeUnless { it.isNaN() })
        }
    }

    override suspend fun addCost(houseId: String, cost: FixedCost) {
        val body = JSONObject()
            .put("kind", cost.kind.wire)
            .put("amount", cost.amount.toPlainString())
            .put("frequency", cost.frequency.wire)
            .put("note", cost.note)
        cost.endsOn?.let { body.put("ends_on", it.toString()) }
        client.post(path(houseId, "property", "costs"), body)
    }

    override suspend fun deleteCost(houseId: String, costId: String) =
        client.delete(path(houseId, "property", "costs", costId))

    override suspend fun addPayment(houseId: String, payment: Payment) {
        val body = JSONObject()
            .put("paid_on", payment.paidOn.toString())
            .put("description", payment.description)
            .put("amount", payment.amount.toPlainString())
        client.post(path(houseId, "property", "payments"), body)
    }

    override suspend fun deletePayment(houseId: String, paymentId: String) =
        client.delete(path(houseId, "property", "payments", paymentId))

    override suspend fun addComparable(houseId: String, comparable: Comparable) {
        val body = JSONObject()
            .put("description", comparable.description)
            .put("price", comparable.price.toPlainString())
            .put("area_m2", comparable.areaM2.toPlainString())
            .put("sold", comparable.sold)
            .put("seen_on", comparable.seenOn.toString())
            .put("link", comparable.link)
            .put("location", comparable.location)
        client.post(path(houseId, "property", "comparables"), body)
    }

    override suspend fun deleteComparable(houseId: String, comparableId: String) =
        client.delete(path(houseId, "property", "comparables", comparableId))

    override suspend fun addDocument(
        houseId: String, kind: DocumentKind, name: String, data: ByteArray,
    ) {
        if (data.size > MAX_DOCUMENT_BYTES) throw client.tooLarge()
        client.upload(
            path(houseId, "property", "documents"),
            data,
            mapOf("filename" to name.ifBlank { "file" }.takeLast(255), "kind" to kind.wire),
        )
    }

    override suspend fun documentUrl(houseId: String, documentId: String): String? {
        val text = client.get(path(houseId, "property", "documents", documentId, "url"))
        val url = client.resolve(client.read { JSONObject(text).getString("url") })
        if (!url.startsWith("https://")) throw client.unexpected()
        return url
    }

    override suspend fun deleteDocument(houseId: String, documentId: String) =
        client.delete(path(houseId, "property", "documents", documentId))

    override suspend fun loan(houseId: String): Loan? {
        val text = client.get(path(houseId, "loan"))
        if (text.trim() == "null") return null
        return client.read {
            val row = JSONObject(text)
            Loan(row.money("capital"), rateType(row), row.money("rate"), row.money("spread"),
                row.getInt("months"), row.money("insurance"), row.money("borrowed"))
        }
    }

    override suspend fun saveLoan(houseId: String, loan: Loan) {
        val body = JSONObject()
            .put("capital", loan.capital.toPlainString())
            .put("rate_type", loan.rateType.wire)
            .put("rate", loan.rate.toPlainString())
            .put("spread", loan.spread.toPlainString())
            .put("months", loan.months)
            .put("insurance", loan.insurance.toPlainString())
            .put("borrowed", loan.borrowed.toPlainString())
        client.put(path(houseId, "loan"), body)
    }

    override suspend fun deleteLoan(houseId: String) = client.delete(path(houseId, "loan"))

    override suspend fun loanChanges(houseId: String): List<LoanChange> =
        client.list(path(houseId, "loan", "changes")) {
            LoanChange(it.getString("id"), LocalDate.parse(it.getString("on_date")), rateType(it),
                it.money("rate"), it.money("spread"), it.money("capital"), it.getInt("months"),
                it.money("previous_rate"))
        }

    override suspend fun addLoanChange(houseId: String, change: LoanChange) {
        val body = JSONObject()
            .put("on_date", change.onDate.toString())
            .put("rate_type", change.rateType.wire)
            .put("rate", change.rate.toPlainString())
            .put("spread", change.spread.toPlainString())
            .put("capital", change.capital.toPlainString())
            .put("months", change.months)
            .put("previous_rate", change.previousRate.toPlainString())
        client.post(path(houseId, "loan", "changes"), body)
    }

    override suspend fun deleteLoanChange(houseId: String, changeId: String) =
        client.delete(path(houseId, "loan", "changes", changeId))

    override suspend fun rental(houseId: String): Rental? {
        val text = client.get(path(houseId, "invest"))
        if (text.trim() == "null") return null
        return client.read {
            val row = JSONObject(text)
            Rental(
                purchaseDate = row.date("purchase_date"),
                rent = row.money("rent"),
                emptyMonths = row.money("empty_months"),
                rentGrowth = row.money("rent_growth"),
                condominium = row.money("condominium"),
                imi = row.money("imi"),
                insurance = row.money("insurance"),
                maintenance = row.money("maintenance"),
                managementRate = row.money("management_rate"),
                contract = Contract.entries.firstOrNull { it.wire == row.getString("contract") }
                    ?: Contract.STANDARD,
                taxRate = row.money("tax_rate"),
                appreciationLow = row.money("appreciation_low"),
                appreciationBase = row.money("appreciation_base"),
                appreciationHigh = row.money("appreciation_high"),
                years = row.getInt("years"),
                saleTaxRate = row.money("sale_tax_rate"),
                otherReturn = row.money("other_return"),
            )
        }
    }

    override suspend fun saveRental(houseId: String, rental: Rental) {
        val body = JSONObject()
            .put("purchase_date", rental.purchaseDate?.toString() ?: JSONObject.NULL)
            .put("rent", rental.rent.toPlainString())
            .put("empty_months", rental.emptyMonths.toPlainString())
            .put("rent_growth", rental.rentGrowth.toPlainString())
            .put("condominium", rental.condominium.toPlainString())
            .put("imi", rental.imi.toPlainString())
            .put("insurance", rental.insurance.toPlainString())
            .put("maintenance", rental.maintenance.toPlainString())
            .put("management_rate", rental.managementRate.toPlainString())
            .put("contract", rental.contract.wire)
            .put("tax_rate", rental.taxRate.toPlainString())
            .put("appreciation_low", rental.appreciationLow.toPlainString())
            .put("appreciation_base", rental.appreciationBase.toPlainString())
            .put("appreciation_high", rental.appreciationHigh.toPlainString())
            .put("years", rental.years)
            .put("sale_tax_rate", rental.saleTaxRate.toPlainString())
            .put("other_return", rental.otherReturn.toPlainString())
        client.put(path(houseId, "invest"), body)
    }
}
