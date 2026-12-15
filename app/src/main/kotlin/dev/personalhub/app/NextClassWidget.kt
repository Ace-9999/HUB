package dev.personalhub.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import dev.personalhub.feature.college.nextClassTicket
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime

/**
 * Home screen ticket for the next class (5x2 by default, resizable). It redraws when college data changes, when the widget is
 * resized, and at the next moment its content changes (a class starts or ends, or the day rolls over). Never syncs by itself.
 */
class NextClassWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        // Updates, resizes, our own alarm and clock changes all lead to the same redraw.
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_DELETED || intent.action == AppWidgetManager.ACTION_APPWIDGET_ENABLED) return
        val app = context.applicationContext as PersonalHubApplication
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_DISABLED) { app.getSystemService(AlarmManager::class.java).cancel(alarm(app)); return }
        val pending = goAsync()
        app.scope.launch { try { refresh(app) } finally { pending.finish() } }
    }

    companion object {
        private const val REFRESH = "dev.personalhub.NEXT_CLASS_REFRESH"
        private fun ids(context: Context) = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, NextClassWidget::class.java))
        fun placed(context: Context) = ids(context).isNotEmpty()
        private fun alarm(context: Context) = PendingIntent.getBroadcast(context, 7401, Intent(context, NextClassWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** Asks the launcher to place the widget; the owner confirms in the system dialog. */
        fun requestPin(context: Context) {
            AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, NextClassWidget::class.java), null, null)
        }

        @Volatile private var changesAt: LocalDateTime? = null
        private val timer = Handler(Looper.getMainLooper())

        /** While HUB runs: catch up when the screen turns on, and switch at the exact moment if it is already on. */
        fun keepFresh(app: PersonalHubApplication) {
            fun check() {
                timer.removeCallbacksAndMessages(null)
                val at = changesAt ?: return
                val wait = Duration.between(LocalDateTime.now(app.time.zone), at).toMillis()
                if (wait <= 0) app.scope.launch { refresh(app) } else timer.postDelayed(::check, wait + 1_000)
            }
            onDrawn = { timer.post(::check) }
            app.registerReceiver(object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = check() }, IntentFilter(Intent.ACTION_SCREEN_ON))
        }
        private var onDrawn: () -> Unit = {}

        suspend fun refresh(app: PersonalHubApplication) {
            val ids = ids(app); if (ids.isEmpty()) return
            val manager = AppWidgetManager.getInstance(app)
            val s = app.college.snapshots.first(); val now = LocalDateTime.now(app.time.zone)
            val open = PendingIntent.getActivity(app, 7400, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.OPEN_TARGET, "timetable"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            var next: LocalDateTime? = null
            ids.forEach { id ->
                val (w, h) = size(manager.getAppWidgetOptions(id))
                val ticket = nextClassTicket(app, s, now, w, h)
                next = ticket.changesAt
                manager.updateAppWidget(id, RemoteViews(app.packageName, R.layout.widget_next_class).apply {
                    setImageViewBitmap(android.R.id.background, ticket.image)
                    setContentDescription(android.R.id.background, ticket.description)
                    setOnClickPendingIntent(android.R.id.background, open)
                })
            }
            changesAt = next; onDrawn()
            // Backup for when HUB isn't running: ColorOS may stretch even exact alarms by up to an hour (see [keepFresh]).
            val alarms = app.getSystemService(AlarmManager::class.java)
            val at = (next ?: return).atZone(app.time.zone).toInstant().toEpochMilli() + 1_000
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(app))
            else alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, alarm(app))
        }

        /** Portrait size in dp. */
        private fun size(o: Bundle): Pair<Float, Float> {
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 324
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 180
            return w.toFloat() to h.toFloat()
        }
    }
}
