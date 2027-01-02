package dev.bastion.app.data.finance

import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.money
import dev.bastion.app.data.text
import dev.bastion.app.domain.finance.Comparable
import dev.bastion.app.domain.finance.CondoWork
import dev.bastion.app.domain.finance.ExpenseRow
import dev.bastion.app.domain.finance.Factors
import dev.bastion.app.domain.finance.Finance
import dev.bastion.app.domain.finance.FixedCost
import dev.bastion.app.domain.finance.Listing
import dev.bastion.app.domain.finance.Loan
import dev.bastion.app.domain.finance.NIL
import dev.bastion.app.domain.finance.Payment
import dev.bastion.app.domain.finance.Profile
import dev.bastion.app.domain.finance.PriceReference
import dev.bastion.app.domain.finance.PropertyData
import dev.bastion.app.domain.finance.Rental
import dev.bastion.app.domain.finance.SimilarAnswer
import dev.bastion.app.domain.finance.isWebAddress
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** The answer of a route that sends "null" when there is nothing yet. */
internal fun <T> ApiClient.optional(text: String, map: (JSONObject) -> T): T? =
    if (text.trim() == "null") null else read { map(JSONObject(text)) }

internal fun <T> JSONArray.rows(map: (JSONObject) -> T): List<T> =
    List(length()) { map(getJSONObject(it)) }

private fun JSONObject.cents(name: String): BigDecimal =
    if (isNull(name)) NIL else money(name).setScale(2, RoundingMode.HALF_UP)

class ApiHouseFinanceRepository(private val client: ApiClient) : HouseFinanceRepository {
    override val isDemo = false

    private fun house(houseId: String, vararg more: String) = listOf("houses", houseId, *more)

    override suspend fun property(houseId: String): PropertyData {
        val text = client.get(house(houseId, "property"))
        return client.read {
            val body = JSONObject(text)
            val finance = body.getJSONObject("finance")
            val profile = body.getJSONObject("profile")
            PropertyData(
                finance = Finance(
                    finance.cents("purchase_price"), finance.cents("purchase_costs"),
                    finance.cents("area_m2"), finance.cents("reference_price_m2"),
                    finance.cents("estimated_value"), finance.cents("sale_fee_rate"),
                ),
                profile = Profile(
                    profile.text("property_type"), profile.text("typology"),
                    profile.text("postal_code"), profile.text("city"),
                    profile.text("municipality"),
                ),
                costs = body.getJSONArray("costs").rows {
                    FixedCost(it.getString("kind"), it.money("amount"), it.getString("frequency"))
                },
                payments = body.getJSONArray("payments").rows {
                    Payment(LocalDate.parse(it.getString("paid_on")), it.money("amount"))
                },
                comparables = body.getJSONArray("comparables").rows {
                    Comparable(
                        it.getString("id"), it.getString("description"), it.money("price"),
                        it.money("area_m2"), it.getBoolean("sold"),
                        LocalDate.parse(it.getString("seen_on")), it.text("link"),
                        it.text("location"),
                    )
                },
            )
        }
    }

    override suspend fun saveFinance(houseId: String, finance: Finance) {
        client.put(
            house(houseId, "property", "finance"),
            JSONObject()
                .put("purchase_price", finance.purchasePrice.toPlainString())
                .put("purchase_costs", finance.purchaseCosts.toPlainString())
                .put("area_m2", finance.areaM2.toPlainString())
                .put("reference_price_m2", finance.referencePriceM2.toPlainString())
                .put("estimated_value", finance.estimatedValue.toPlainString())
                .put("sale_fee_rate", finance.saleFeeRate.toPlainString()),
        )
    }

    override suspend fun loan(houseId: String): Loan? =
        client.optional(client.get(house(houseId, "loan"))) {
            Loan(
                it.cents("capital"), it.getString("rate_type"), it.money("rate"),
                it.money("spread"), it.getInt("months"), it.cents("insurance"),
                it.cents("borrowed"),
            )
        }

    override suspend fun rental(houseId: String): Rental? =
        client.optional(client.get(house(houseId, "invest"))) {
            Rental(
                purchaseDate = if (it.isNull("purchase_date")) null
                else LocalDate.parse(it.getString("purchase_date")),
                rent = it.money("rent"),
                emptyMonths = it.money("empty_months"),
                rentGrowth = it.money("rent_growth"),
                condominium = it.money("condominium"),
                imi = it.money("imi"),
                insurance = it.money("insurance"),
                maintenance = it.money("maintenance"),
                managementRate = it.money("management_rate"),
                contract = it.getString("contract"),
                taxRate = it.money("tax_rate"),
                appreciationLow = it.money("appreciation_low"),
                appreciationBase = it.money("appreciation_base"),
                appreciationHigh = it.money("appreciation_high"),
                years = it.getInt("years"),
                saleTaxRate = it.money("sale_tax_rate"),
                otherReturn = it.money("other_return"),
            )
        }

    override suspend fun saveRental(houseId: String, rental: Rental) {
        client.put(
            house(houseId, "invest"),
            JSONObject()
                .put("purchase_date", rental.purchaseDate?.toString() ?: JSONObject.NULL)
                .put("rent", rental.rent.toPlainString())
                .put("empty_months", rental.emptyMonths.toPlainString())
                .put("rent_growth", rental.rentGrowth.toPlainString())
                .put("condominium", rental.condominium.toPlainString())
                .put("imi", rental.imi.toPlainString())
                .put("insurance", rental.insurance.toPlainString())
                .put("maintenance", rental.maintenance.toPlainString())
                .put("management_rate", rental.managementRate.toPlainString())
                .put("contract", rental.contract)
                .put("tax_rate", rental.taxRate.toPlainString())
                .put("appreciation_low", rental.appreciationLow.toPlainString())
                .put("appreciation_base", rental.appreciationBase.toPlainString())
                .put("appreciation_high", rental.appreciationHigh.toPlainString())
                .put("years", rental.years)
                .put("sale_tax_rate", rental.saleTaxRate.toPlainString())
                .put("other_return", rental.otherReturn.toPlainString()),
        )
    }

    override suspend fun expenses(houseId: String): List<ExpenseRow> =
        client.list(house(houseId, "expenses")) { row ->
            val lines = row.getJSONArray("lines").rows {
                it.money("net_amount") to it.money("vat_amount")
            }
            ExpenseRow(
                LocalDate.parse(row.getString("spent_on")), row.getString("supplier"),
                lines.fold(NIL) { sum, line -> sum + line.first },
                lines.fold(NIL) { sum, line -> sum + line.second },
            )
        }.sortedBy { it.spentOn }

    override suspend fun factors(houseId: String): Factors =
        client.optional(client.get(house(houseId, "outlook", "factors"))) {
            Factors(
                it.cents("land_m2"), it.cents("land_price_m2"), it.cents("median_price_m2"),
                it.text("median_source"), it.money("adjustment"), it.cents("attic_m2"),
                it.cents("attic_price_m2"), it.cents("outdoor_m2"), it.cents("outdoor_price_m2"),
            )
        } ?: Factors()

    override suspend fun saveFactors(houseId: String, factors: Factors) {
        client.put(
            house(houseId, "outlook", "factors"),
            JSONObject()
                .put("land_m2", factors.landM2.toPlainString())
                .put("land_price_m2", factors.landPriceM2.toPlainString())
                .put("median_price_m2", factors.medianPriceM2.toPlainString())
                .put("median_source", factors.medianSource)
                .put("adjustment", factors.adjustment.toPlainString())
                .put("attic_m2", factors.atticM2.toPlainString())
                .put("attic_price_m2", factors.atticPriceM2.toPlainString())
                .put("outdoor_m2", factors.outdoorM2.toPlainString())
                .put("outdoor_price_m2", factors.outdoorPriceM2.toPlainString()),
        )
    }

    override suspend fun condoWorks(houseId: String): List<CondoWork> =
        client.list(house(houseId, "outlook", "works")) {
            CondoWork(
                it.getString("id"), it.getString("title"), it.getInt("year"),
                it.getBoolean("done"), it.money("total_cost"), it.money("share_rate"),
                it.optInt("month"), it.optInt("payers"),
            )
        }.sortedWith(compareBy<CondoWork>({ it.year }, { it.month }, { it.title }))

    override suspend fun addCondoWork(houseId: String, work: CondoWork) {
        client.post(
            house(houseId, "outlook", "works"),
            JSONObject()
                .put("title", work.title)
                .put("year", work.year)
                .put("done", work.done)
                .put("total_cost", work.totalCost.toPlainString())
                .put("share_rate", work.shareRate.toPlainString())
                .put("month", work.month)
                .put("payers", work.payers),
        )
    }

    override suspend fun deleteCondoWork(houseId: String, workId: String) {
        client.delete(house(houseId, "outlook", "works", workId))
    }

    override suspend fun addComparable(houseId: String, comparable: Comparable) {
        client.post(
            house(houseId, "property", "comparables"),
            JSONObject()
                .put("description", comparable.description)
                .put("price", comparable.price.toPlainString())
                .put("area_m2", comparable.areaM2.toPlainString())
                .put("sold", comparable.sold)
                .put("seen_on", comparable.seenOn.toString())
                .put("link", comparable.link)
                .put("location", comparable.location),
        )
    }

    override suspend fun deleteComparable(houseId: String, comparableId: String) {
        client.delete(house(houseId, "property", "comparables", comparableId))
    }

    override suspend fun priceReference(houseId: String): PriceReference {
        val text = client.get(house(houseId, "similar", "reference"))
        return client.read {
            val body = JSONObject(text)
            PriceReference(
                status = body.getString("status"),
                value = if (body.has("value")) BigDecimal(body.getString("value")) else null,
                period = body.optString("period"),
                municipality = body.optString("municipality"),
            )
        }
    }

    override suspend fun similar(houseId: String, operation: String, force: Boolean): SimilarAnswer {
        val text = client.get(house(houseId, "similar", operation), mapOf("force" to "$force"))
        return client.read {
            val body = JSONObject(text)
            SimilarAnswer(
                status = body.getString("status"),
                listings = body.getJSONArray("listings").rows {
                    val url = it.text("url")
                    Listing(
                        it.getString("id"), it.getString("title"), BigDecimal(it.getString("price")),
                        BigDecimal(it.optString("area_m2", "0")), it.optInt("rooms"),
                        if (isWebAddress(url)) url else "",
                        if (it.isNull("match")) null else it.optInt("match"),
                        it.optString("source"),
                    )
                },
                fetched = body.optString("fetched"),
                used = body.optInt("used"),
                limit = body.optInt("limit"),
                sources = body.optJSONArray("sources")
                    ?.let { list -> List(list.length()) { i -> list.getString(i) } }.orEmpty(),
                mailbox = body.optString("mailbox"),
            )
        }
    }
}
