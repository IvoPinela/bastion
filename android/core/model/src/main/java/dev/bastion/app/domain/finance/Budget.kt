package dev.bastion.app.domain.finance

import dev.bastion.app.data.RepositoryException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

// A personal budget, the same figures as client/logic/budget.py. Everything is typed by
// the owner; nothing comes from a bank. Results are estimates.

/** Percent of IRS kept from the interest of savings certificates. */
val WITHHOLDING = BigDecimal("28")
val ACCOUNT_KINDS = listOf("main", "savings", "meal", "flex")
val CERTIFICATE_KINDS = listOf("aforro", "tesouro")
val MEAL_MODES = listOf("card", "cash")

/** Days a certificate cannot be cashed in. The Treasury figure is a cautious guess. */
private val LOCKED = mapOf("aforro" to 90, "tesouro" to 365)
private const val WARN_DAYS = 7
private const val MAX_ITEMS = 100
private val TOP = BigDecimal(1_000_000_000)
private val LONG_NUMBER = Regex("""(\d[ -]?){9,}""")

/** Nine digits in a row look like an account or card number. */
fun looksLikeNumber(text: String): Boolean = LONG_NUMBER.containsMatchIn(text)

data class Account(val kind: String, val balance: BigDecimal)

data class Certificate(
    val kind: String,
    val series: String,
    val amount: BigDecimal,
    val bought: LocalDate,
    /** Gross annual percentage, typed by the owner. */
    val rate: BigDecimal,
)

data class Due(
    val name: String,
    val amount: BigDecimal,
    val day: Int,
    /** 1 to 12 for once a year, 0 for every month. */
    val month: Int = 0,
)

data class Budget(
    /** Net, a month. */
    val salary: BigDecimal = NIL,
    val holiday: BigDecimal = NIL,
    val holidayMonth: Int = 6,
    val christmas: BigDecimal = NIL,
    val christmasMonth: Int = 11,
    val mealDay: BigDecimal = NIL,
    val mealDays: Int = 22,
    val mealMode: String = "card",
    val flex: BigDecimal = NIL,
    val food: BigDecimal = NIL,
    /** A month, on things the flex benefits may pay. */
    val flexSpending: BigDecimal = NIL,
    /** Other fixed expenses a month. */
    val other: BigDecimal = NIL,
    /** Percent of what is left after expenses that goes to savings. */
    val saveRate: Int = 20,
    /** YYYY-MM of the last salary whose split was confirmed. */
    val confirmed: String = "",
    val accounts: List<Account> = emptyList(),
    val certificates: List<Certificate> = emptyList(),
    val payments: List<Due> = emptyList(),
    val investments: List<Investment> = emptyList(),
    val movements: List<Movement> = emptyList(),
    val history: List<Snapshot> = emptyList(),
    val limits: List<Limit> = emptyList(),
    /** The saved version these figures came from; 0 when nothing was saved yet. */
    val version: Long = 0,
    /** Ids of the expenses added from a phone's queue, so none is counted twice. */
    val applied: List<String> = emptyList(),
)

/** The change was made on figures that are no longer the saved ones. */
class BudgetChangedException :
    RepositoryException("The budget was changed on another device.")

/** Monthly cost of the home, from the figures of the house. */
data class Housing(
    val loan: BigDecimal = NIL,
    val condominium: BigDecimal = NIL,
    val insurance: BigDecimal = NIL,
    val imi: BigDecimal = NIL,
    val other: BigDecimal = NIL,
) {
    val total: BigDecimal get() = loan + condominium + insurance + imi + other
}

fun housingOf(costs: List<FixedCost>, loan: Loan?): Housing {
    val byKind = mutableMapOf<String, BigDecimal>()
    costs.forEach { byKind[it.kind] = (byKind[it.kind] ?: NIL) + it.yearly }
    fun month(vararg kinds: String) = cents(kinds.map { byKind.remove(it) ?: NIL }.total().over(TWELVE))

    var paid = NIL
    var premiums = month("home_insurance", "life_insurance")
    val typedMortgage = month("mortgage")
    if (loan != null && loan.owes) {
        paid = instalment(loan.capital, loan.annualRate, loan.months)
        if (premiums.signum() == 0) premiums = loan.insurance
    }
    val condominium = month("condominium")
    val imi = month("property_tax")
    val other = month(*byKind.keys.toTypedArray())
    return Housing(if (paid.signum() != 0) paid else typedMortgage, condominium, premiums, imi, other)
}

data class MonthPlan(
    val salary: BigDecimal,
    val subsidy: BigDecimal,
    val mealCard: BigDecimal,
    val mealCash: BigDecimal,
    val flex: BigDecimal,
    val housing: BigDecimal,
    val foodFromMoney: BigDecimal,
    val flexFromMoney: BigDecimal,
    val other: BigDecimal,
    val cardLeft: BigDecimal,
    val flexLeft: BigDecimal,
) {
    val moneyIn: BigDecimal get() = salary + subsidy + mealCash
    val moneyOut: BigDecimal get() = housing + foodFromMoney + flexFromMoney + other
    val left: BigDecimal get() = moneyIn - moneyOut
}

/** A month with its pockets: card money pays only food, flex only its own things. */
fun monthPlan(budget: Budget, housing: Housing, month: Int): MonthPlan {
    val meal = cents(budget.mealDay * budget.mealDays.toBigDecimal())
    val card = if (budget.mealMode == "card") meal else NIL
    val subsidy = (if (month == budget.holidayMonth) budget.holiday else NIL) +
        (if (month == budget.christmasMonth) budget.christmas else NIL)
    return MonthPlan(
        salary = budget.salary, subsidy = subsidy, mealCard = card, mealCash = meal - card,
        flex = budget.flex, housing = housing.total,
        foodFromMoney = (budget.food - card).max(NIL),
        flexFromMoney = (budget.flexSpending - budget.flex).max(NIL),
        other = budget.other,
        cardLeft = (card - budget.food).max(NIL),
        flexLeft = (budget.flex - budget.flexSpending).max(NIL),
    )
}

/** What a month leaves, with both subsidies spread over the year. */
fun averageLeft(budget: Budget, housing: Housing): BigDecimal =
    cents(monthPlan(budget, housing, 0).left + (budget.holiday + budget.christmas).over(TWELVE))

data class Split(val savings: BigDecimal, val free: BigDecimal, val mealCard: BigDecimal,
                 val flex: BigDecimal)

/** Expenses first, then [saveRate] percent of the rest to savings. */
fun proposeSplit(plan: MonthPlan, saveRate: Int): Split {
    val rest = plan.left.max(NIL)
    val savings = cents((rest * saveRate.toBigDecimal()).over(HUNDRED))
    return Split(savings, rest - savings, plan.mealCard, plan.flex)
}

fun balanceOf(budget: Budget, kind: String): BigDecimal =
    budget.accounts.filter { it.kind == kind }.map { it.balance }.total()

fun withBalance(budget: Budget, kind: String, balance: BigDecimal): Budget =
    budget.copy(accounts = budget.accounts.filter { it.kind != kind } + Account(kind, balance))

/**
 * Salary arrived: add each pocket to its account, once a month. The main account keeps the
 * money for the expenses and the free amount.
 */
fun confirmSalary(budget: Budget, plan: MonthPlan, split: Split, on: LocalDate): Budget {
    val stamp = YearMonth.from(on).toString()
    if (budget.confirmed == stamp) return budget
    var result = budget
    listOf(
        "main" to plan.moneyIn - split.savings, "savings" to split.savings,
        "meal" to split.mealCard, "flex" to split.flex,
    ).forEach { (kind, amount) ->
        if (amount.signum() != 0) {
            result = withBalance(result, kind, balanceOf(result, kind) + amount)
        }
    }
    return result.copy(confirmed = stamp)
}

/** A year of interest after the tax, at the typed rate. */
fun netInterest(certificate: Certificate): BigDecimal = cents(
    (certificate.amount * certificate.rate).over(HUNDRED) *
        (BigDecimal.ONE - WITHHOLDING.over(HUNDRED)),
)

/** Money that can be used now; meal and flex pockets do not count. */
fun emergencyMoney(budget: Budget, today: LocalDate): BigDecimal =
    balanceOf(budget, "main") + balanceOf(budget, "savings") +
        budget.certificates
            .filter { ChronoUnit.DAYS.between(it.bought, today) >= (LOCKED[it.kind] ?: 365) }
            .map { it.amount }.total()

fun monthlyNeeds(budget: Budget, housing: Housing): BigDecimal =
    housing.total + budget.food + budget.other

fun monthsCovered(money: BigDecimal, needs: BigDecimal): BigDecimal? =
    if (needs.signum() > 0) money.over(needs).setScale(1, RoundingMode.HALF_EVEN) else null

fun monthsToGoal(goal: BigDecimal, saved: BigDecimal, monthly: BigDecimal): Int? = when {
    goal <= saved -> 0
    monthly.signum() <= 0 -> null
    else -> (goal - saved).divide(monthly, 0, RoundingMode.CEILING)
        .min(Int.MAX_VALUE.toBigDecimal()).toInt()
}

/** How much more the instalment costs a month. */
fun euriborUp(capital: BigDecimal, rate: BigDecimal, months: Int, points: BigDecimal): BigDecimal =
    instalment(capital, (rate + points).max(BigDecimal.ZERO), months) -
        instalment(capital, rate, months)

/** A month of renting a room: rent less tax and less the extra costs. */
fun roomRent(rent: BigDecimal, taxRate: BigDecimal, extra: BigDecimal): BigDecimal =
    cents(rent * (BigDecimal.ONE - taxRate.over(HUNDRED)) - extra)

data class AmortiseChoice(
    val months: Int,
    /** Loan interest saved, less the bank's fee. */
    val amortise: BigDecimal,
    /** Interest earned after tax by keeping the money saved. */
    val save: BigDecimal,
)

/** Repaying [amount] against saving it for the same time. 0 < amount <= capital. */
fun amortiseOrSave(capital: BigDecimal, rate: BigDecimal, months: Int, rateType: String,
                   amount: BigDecimal, savingsRate: BigDecimal, on: LocalDate): AmortiseChoice {
    val found = repayEarly(capital, rate, months, amount, defaultFeeRate(rateType, on))
    val quarter = (savingsRate * (BigDecimal.ONE - WITHHOLDING.over(HUNDRED))).over(BigDecimal(400))
    val grown = (BigDecimal.ONE + quarter).pow(found.currentMonths / 3, CONTEXT)
    return AmortiseChoice(found.currentMonths, found.netSaving,
        cents(amount * (grown - BigDecimal.ONE)))
}

data class Upcoming(val on: LocalDate, val name: String, val amount: BigDecimal, val soon: Boolean)

/** Payments from today, soonest first. Day 31 of a short month is its last day. */
fun upcoming(payments: List<Due>, today: LocalDate, days: Long = 60): List<Upcoming> {
    val end = today.plusDays(days)
    val found = mutableListOf<Upcoming>()
    var month = YearMonth.from(today)
    while (month.atDay(1) <= end) {
        for (due in payments) {
            if (due.month != 0 && due.month != month.monthValue) continue
            val on = month.atDay(minOf(due.day, month.lengthOfMonth()))
            if (on >= today && on <= end) {
                found += Upcoming(on, due.name, due.amount,
                    ChronoUnit.DAYS.between(today, on) <= WARN_DAYS)
            }
        }
        month = month.plusMonths(1)
    }
    return found.sortedWith(compareBy<Upcoming>({ it.on }, { it.name }))
}

/** Whether the figures are within bounds and hold no account numbers. */
fun isValid(budget: Budget): Boolean {
    fun money(a: BigDecimal) = a.signum() >= 0 && a < TOP
    return listOf(budget.salary, budget.holiday, budget.christmas, budget.mealDay, budget.flex,
        budget.food, budget.flexSpending, budget.other).all(::money) &&
        budget.holidayMonth in 1..12 && budget.christmasMonth in 1..12 &&
        budget.mealDays in 0..31 && budget.mealMode in MEAL_MODES && budget.saveRate in 0..100 &&
        maxOf(budget.accounts.size, budget.certificates.size, budget.payments.size) <= MAX_ITEMS &&
        budget.accounts.all { it.kind in ACCOUNT_KINDS && it.balance.abs() < TOP } &&
        budget.certificates.all {
            it.kind in CERTIFICATE_KINDS && it.series.length <= 20 &&
                !looksLikeNumber(it.series) && it.amount.signum() > 0 && it.amount < TOP &&
                it.rate.signum() >= 0 && it.rate <= HUNDRED
        } &&
        budget.investments.size <= MAX_ITEMS && budget.movements.size <= MAX_MOVEMENTS &&
        budget.limits.size <= 20 &&
        budget.limits.all { (it.category in CATEGORIES || BILLS.any { bill -> bill.first == it.category }) &&
            it.amount.signum() > 0 && it.amount < TOP } &&
        budget.investments.all {
            it.kind in INVESTMENT_KINDS && it.name.length in 1..60 && !looksLikeNumber(it.name) &&
                money(it.invested) && money(it.value)
        } &&
        budget.movements.all {
            it.category in CATEGORIES && it.amount.signum() > 0 && it.amount < TOP &&
                it.description.length <= 60 && !looksLikeNumber(it.description)
        } &&
        budget.payments.all {
            it.name.length in 1..60 && !looksLikeNumber(it.name) && money(it.amount) &&
                it.day in 1..31 && it.month in 0..12
        }
}
