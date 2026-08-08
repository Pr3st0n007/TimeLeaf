package com.timeleaf.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.timeleaf.R
import com.timeleaf.ui.MainActivity

/**
 * TimeLeaf "Quick-Add" home-screen widget.
 *
 * A 1×1 cell with a centred round green "+" FAB on the TimeTree dark card
 * background. Tapping the FAB launches [MainActivity] with action
 * [ACTION_QUICK_ADD]; the activity in turn republishes the event onto
 * [com.timeleaf.ui.QuickAddBus] so the calendar screen can show the event
 * editor pre-filled with the next full hour as start time.
 */
class QuickAddWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context))
        }
    }

    companion object {
        /** Intent action published by the widget tap. Handled in [MainActivity]. */
        const val ACTION_QUICK_ADD = "com.timeleaf.action.QUICK_ADD"

        /** Request code reserved for the widget tap PendingIntent. */
        private const val REQUEST_CODE_QUICK_ADD = 0x71_AD_01

        internal fun buildRemoteViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_add)
            val pendingIntent = quickAddPendingIntent(context)
            views.setOnClickPendingIntent(R.id.widget_quick_add_root, pendingIntent)
            views.setOnClickPendingIntent(R.id.widget_quick_add_fab, pendingIntent)
            return views
        }

        /**
         * Builds the PendingIntent that launches [MainActivity] with
         * [ACTION_QUICK_ADD]. Exposed for tests.
         *
         * The intent is mutable-safe (no client-fillable extras) so we use
         * `FLAG_IMMUTABLE` as required since API 31.
         */
        internal fun quickAddPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_QUICK_ADD
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                REQUEST_CODE_QUICK_ADD,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Forces every currently placed widget to refresh its layout —
         * useful when the app theme or strings change.
         */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, QuickAddWidget::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            ids.forEach { manager.updateAppWidget(it, buildRemoteViews(context)) }
        }
    }
}
