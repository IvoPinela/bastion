package dev.bastion.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import dev.bastion.app.data.NotifyPrefs
import dev.bastion.app.data.WidgetFigure

/** The action of the widget's button: open the app on the quick expense dialog. */
const val ACTION_ADD_EXPENSE = "dev.bastion.app.ADD_EXPENSE"

class QuickExpenseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context))
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context, QuickExpenseWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context) =
            RemoteViews(context.packageName, R.layout.widget_quick_expense).apply {
                val spent = WidgetFigure(context).spent()
                    ?.takeIf { NotifyPrefs(context).amountOnWidget }
                setViewVisibility(R.id.widget_spent, if (spent == null) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_spent,
                    spent?.let { context.getString(R.string.widget_spent, it) }.orEmpty())
                setOnClickPendingIntent(R.id.widget_root, open(context, Intent.ACTION_MAIN))
                setOnClickPendingIntent(R.id.widget_add, open(context, ACTION_ADD_EXPENSE))
            }

        private fun open(context: Context, action: String) = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).setAction(action).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
