package dev.bastion.app.ui.security

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import dev.bastion.app.domain.security.NetworkStatus
import dev.bastion.app.domain.security.SecurityData
import dev.bastion.app.domain.security.actionPlan
import dev.bastion.app.domain.security.openPorts
import dev.bastion.app.ui.dateText
import dev.bastion.feature.security.R
import java.io.IOException
import java.time.LocalDate

private const val WIDTH = 595 // A4 in points
private const val HEIGHT = 842
private const val MARGIN = 40f
private const val LINE = 14f

private class Line(val text: String, val bold: Boolean = false)

private fun reportLines(
    context: Context, house: String, data: SecurityData, status: NetworkStatus,
): List<Line> = buildList {
    fun head(text: String) {
        add(Line(""))
        add(Line(text, bold = true))
    }
    add(Line("Bastion - ${context.getString(R.string.security_report_title)} - $house", true))
    head(context.getString(R.string.security_report_status))
    add(Line(dateText(LocalDate.now())))
    add(Line(context.getString(status.headline)))
    add(Line(context.getString(status.detail)))

    head(context.getString(R.string.security_plan_title))
    val actions = actionPlan(data.devices, status)
    if (actions.isEmpty()) add(Line(context.getString(R.string.security_plan_nothing)))
    actions.forEach {
        val (why, todo) = it.words
        add(Line("${context.getString(it.severity.word)} ${it.subject}", true))
        add(Line(context.getString(why)))
        add(Line(context.getString(todo)))
    }

    head(context.getString(R.string.security_devices_count, data.devices.size))
    data.devices.forEach { device ->
        val known = context.getString(
            if (device.known) R.string.security_known_device else R.string.security_node_new)
        add(Line("${device.label}  ${device.ip ?: "-"}  ${device.mac}  $known"))
        val ports = device.openPorts.joinToString { portText(it) }
        if (ports.isNotEmpty()) {
            add(Line("    ${context.getString(R.string.security_open_ports)}: $ports"))
        }
    }
    add(Line(""))
    add(Line(context.getString(R.string.security_report_private)))
}

/** The canvas does not wrap lines. */
private fun wrap(text: String, paint: Paint): List<String> {
    if (text.isEmpty()) return listOf("")
    val out = mutableListOf<String>()
    var rest = text
    while (rest.isNotEmpty()) {
        var take = paint.breakText(rest, true, WIDTH - 2 * MARGIN, null).coerceAtLeast(1)
        if (take < rest.length) {
            val space = rest.lastIndexOf(' ', take)
            if (space > 0) take = space
        }
        out += rest.substring(0, take)
        rest = rest.substring(take).trimStart()
    }
    return out
}

/** Writes the report to the place the person chose. False when it could not be saved. */
internal fun writeReport(
    context: Context, uri: Uri, house: String, data: SecurityData, status: NetworkStatus,
): Boolean {
    val normal = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
    val bold = Paint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
    val document = PdfDocument()
    return try {
        var number = 1
        var page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, number).create())
        var y = MARGIN
        for (line in reportLines(context, house, data, status)) {
            val paint = if (line.bold) bold else normal
            for (part in wrap(line.text, paint)) {
                if (y > HEIGHT - MARGIN) {
                    document.finishPage(page)
                    number++
                    page = document.startPage(
                        PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, number).create())
                    y = MARGIN
                }
                page.canvas.drawText(part, MARGIN, y, paint)
                y += LINE
            }
        }
        document.finishPage(page)
        context.contentResolver.openOutputStream(uri)?.use { document.writeTo(it) } != null
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    } finally {
        document.close()
    }
}
