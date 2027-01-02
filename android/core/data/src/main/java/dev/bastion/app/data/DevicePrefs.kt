package dev.bastion.app.data

import dev.bastion.app.domain.euroText
import android.content.Context
import dev.bastion.app.domain.NotifyKind
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth

/** Which notifications this phone shows, and what its home-screen widget may show. */
class NotifyPrefs(context: Context) {
    private val kept = context.getSharedPreferences("notify_prefs", Context.MODE_PRIVATE)

    fun isOn(kind: NotifyKind): Boolean = kept.getBoolean(kind.wire, true)

    fun set(kind: NotifyKind, on: Boolean) = kept.edit().putBoolean(kind.wire, on).apply()

    fun enabled(): Set<NotifyKind> = NotifyKind.entries.filter(::isOn).toSet()

    /** Off until asked for: a home screen is easily seen by others. */
    var amountOnWidget: Boolean
        get() = kept.getBoolean("widget_amount", false)
        set(value) = kept.edit().putBoolean("widget_amount", value).apply()
}

/** The last known spending of this month, for the widget, which reads nothing by itself. */
class WidgetFigure(context: Context) {
    private val kept = context.getSharedPreferences("widget_figure", Context.MODE_PRIVATE)

    fun save(spent: BigDecimal) = kept.edit()
        .putString("month", YearMonth.now().toString())
        .putString("spent", spent.setScale(2, RoundingMode.HALF_UP).toPlainString())
        .apply()

    /** Null when nothing is known about the current month. */
    fun spent(): String? = kept.getString("spent", null)
        ?.takeIf { kept.getString("month", null) == YearMonth.now().toString() }
        ?.let { euroText(BigDecimal(it)) }

    fun clear() = kept.edit().clear().apply()
}
