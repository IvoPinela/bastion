package dev.bastion.app.ui.finance

import android.content.res.Resources
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import dev.bastion.app.domain.finance.ReportData
import dev.bastion.app.domain.finance.ReportSection
import dev.bastion.app.domain.finance.csv
import dev.bastion.app.domain.finance.priceEstimate
import dev.bastion.app.ui.dateText
import dev.bastion.app.ui.money
import dev.bastion.feature.finance.R
import java.io.OutputStream
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale

/** The tables of the spreadsheet: figures as plain numbers, so they can be summed. */
private fun tables(res: Resources, data: ReportData): List<ReportSection> {
    val comma = DecimalFormatSymbols.getInstance(Locale.getDefault()).decimalSeparator == ','
    fun n(value: BigDecimal?): String {
        val plain = value?.toPlainString().orEmpty()
        return if (comma) plain.replace('.', ',') else plain
    }
    fun s(id: Int) = res.getString(id)
    fun row(id: Int, value: BigDecimal?) = listOf(s(id), n(value))

    val finance = data.property.finance
    val factors = data.factors
    val price = priceEstimate(finance, factors)
    val sections = mutableListOf(
        ReportSection(s(R.string.finance_value), listOf(
            row(R.string.finance_area, finance.areaM2),
            row(R.string.finance_median_price, price.medianPriceM2),
            row(R.string.finance_adjustment, factors.adjustment),
            row(R.string.finance_building, price.building),
            row(R.string.finance_land_m2, factors.landM2),
            row(R.string.finance_land_price, factors.landPriceM2),
            row(R.string.finance_land, price.land),
            row(R.string.finance_attic, price.attic),
            row(R.string.finance_outdoor, price.outdoor),
            row(R.string.finance_estimate_total, price.total),
            row(R.string.finance_purchase_price, finance.purchasePrice),
            row(R.string.finance_purchase_costs, finance.purchaseCosts),
            row(R.string.finance_works, data.works),
            row(R.string.finance_total_invested, data.valuation.invested),
            row(R.string.finance_estimated_value, data.valuation.value),
        )),
        ReportSection(
            res.getString(R.string.finance_growth_heading, n(data.growthRate)),
            listOf(listOf(s(R.string.finance_year), s(R.string.finance_value),
                s(R.string.finance_owed), s(R.string.finance_yours))) +
                data.years.map { listOf("${it.number}", n(it.value), n(it.debt), n(it.yours)) },
        ),
    )
    data.plan?.let { plan ->
        sections += ReportSection(s(R.string.finance_loan), listOf(
            listOf(s(R.string.finance_month), s(R.string.finance_interest),
                s(R.string.finance_repaid), s(R.string.finance_capital_owed)),
        ) + plan.schedule.map {
            listOf("${it.number}", n(it.interest), n(it.principal), n(it.balance))
        })
    }
    sections += ReportSection(s(R.string.finance_expenses), listOf(
        listOf(s(R.string.finance_date), s(R.string.finance_supplier),
            s(R.string.finance_before_vat), s(R.string.finance_vat), s(R.string.finance_total)),
    ) + data.expenses.map {
        listOf(it.spentOn.toString(), it.supplier, n(it.net), n(it.vat), n(it.total))
    })
    sections += ReportSection(s(R.string.finance_condo_works), listOf(
        listOf(s(R.string.finance_work), s(R.string.finance_year), s(R.string.finance_state),
            s(R.string.finance_total_cost), s(R.string.finance_share),
            s(R.string.finance_your_part), s(R.string.finance_month),
            s(R.string.finance_payers)),
    ) + data.condo.map {
        listOf(it.title, "${it.year}",
            s(if (it.done) R.string.finance_done else R.string.finance_planned), n(it.totalCost),
            n(it.shareRate), n(it.myPart), if (it.month == 0) "" else "${it.month}",
            "${it.payers}")
    })
    return sections
}

internal fun writeCsv(res: Resources, data: ReportData, out: OutputStream) {
    out.write(csv(tables(res, data)).toByteArray(Charsets.UTF_8))
}

/** The lines of the printed report, under their headings. */
private fun lines(res: Resources, data: ReportData): List<Pair<String, List<String>>> {
    fun s(id: Int) = res.getString(id)
    fun pair(id: Int, value: String) = "${s(id)}: $value"
    val finance = data.property.finance
    val valuation = data.valuation
    val sections = mutableListOf(
        s(R.string.finance_value) to listOf(
            pair(R.string.finance_purchase_price, money(finance.purchasePrice)),
            pair(R.string.finance_works, money(data.works)),
            pair(R.string.finance_total_invested, money(valuation.invested)),
            pair(R.string.finance_estimated_value, valuation.value?.let { money(it) } ?: "-"),
        ),
    )
    if (data.years.isNotEmpty()) {
        sections += s(R.string.finance_yours_over_time) to data.years.map {
            "${s(R.string.finance_year)} ${it.number}: ${s(R.string.finance_value)} " +
                "${money(it.value)} - ${s(R.string.finance_owed)} ${money(it.debt)} = " +
                "${s(R.string.finance_yours)} ${money(it.yours)}"
        }
    }
    val loan = data.loan
    val plan = data.plan
    if (loan != null && plan != null) {
        sections += s(R.string.finance_loan) to listOf(
            pair(R.string.finance_capital_owed, money(loan.capital)),
            pair(R.string.finance_annual_rate, percent(loan.annualRate)),
            pair(R.string.finance_instalment, money(plan.instalment)),
            pair(R.string.finance_interest_to_pay, money(plan.interest)),
        )
    }
    if (data.condo.isNotEmpty()) {
        sections += s(R.string.finance_condo_works) to data.condo.map {
            val month = if (it.month == 0) "" else "%02d/".format(it.month)
            "$month${it.year} ${it.title}: ${money(it.totalCost)} - " +
                "${s(R.string.finance_your_part)} ${money(it.myPart)}"
        }
    }
    if (data.expenses.isNotEmpty()) {
        sections += s(R.string.finance_expenses) to data.expenses.map {
            "${dateText(it.spentOn)}  ${it.supplier.take(40)}  ${money(it.total)}"
        }
    }
    sections += "" to listOf(s(R.string.finance_disclaimer), dateText(LocalDate.now()))
    return sections
}

private const val PAGE_WIDTH = 595 // A4 in points
private const val PAGE_HEIGHT = 842
private const val MARGIN = 50f
private const val STEP = 14f

internal fun writePdf(res: Resources, data: ReportData, out: OutputStream) {
    val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 16f; typeface = Typeface.DEFAULT_BOLD }
    val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; typeface = Typeface.DEFAULT_BOLD }
    val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
    val document = PdfDocument()
    var page: PdfDocument.Page? = null
    var number = 0
    var y = 0f

    fun finish() {
        page?.let { document.finishPage(it) }
        page = null
    }

    /** Writes a text, wrapped to the page, starting a new page when this one is full. */
    fun write(text: String, paint: Paint) {
        var rest = text.replace('\n', ' ')
        do {
            if (page == null || y > PAGE_HEIGHT - MARGIN) {
                finish()
                number += 1
                page = document.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, number).create())
                y = MARGIN
            }
            var count = paint.breakText(rest, true, PAGE_WIDTH - 2 * MARGIN, null)
            if (count < rest.length) {
                val space = rest.lastIndexOf(' ', count)
                if (space > 0) count = space
            }
            count = count.coerceAtLeast(minOf(1, rest.length))
            page!!.canvas.drawText(rest.substring(0, count), MARGIN, y, paint)
            rest = rest.substring(count).trimStart()
            y += STEP
        } while (rest.isNotEmpty())
    }

    try {
        write("Bastion - ${data.houseName}", title)
        write("", body)
        for ((name, rows) in lines(res, data)) {
            if (name.isNotEmpty()) write(name, heading)
            rows.forEach { write(it, body) }
            write("", body)
        }
        finish()
        document.writeTo(out)
    } finally {
        document.close()
    }
}
