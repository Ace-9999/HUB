package dev.personalhub.app.signals

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Process
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Phone signals shown on Today: steps, unlocks and the place used for sunrise/sunset. Everything stays on the device. */
private val Context.signals by preferencesDataStore("signals")

object Steps {
    private val dayKey = stringPreferencesKey("stepDay")
    private val baseKey = longPreferencesKey("stepBase")
    private val lastKey = longPreferencesKey("stepLast")
    private val carriedKey = longPreferencesKey("stepCarried")
    private val historyKey = stringPreferencesKey("stepHistory")

    /** Saved daily totals for the last two weeks. */
    fun history(context: Context): Flow<Map<LocalDate, Long>> = context.signals.data.map { StepHistory.decode(it[historyKey]) }

    fun granted(context: Context) = context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    fun available(context: Context) = (context.getSystemService(SensorManager::class.java))?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun log(context: Context): Flow<StepLog?> = context.signals.data.map { p ->
        val day = p[dayKey] ?: return@map null
        StepLog(LocalDate.parse(day), p[baseKey] ?: 0, p[lastKey] ?: 0, p[carriedKey] ?: 0)
    }

    suspend fun record(context: Context, reading: Long, today: LocalDate): StepLog {
        var out: StepLog? = null
        context.signals.edit { p ->
            val old = p[dayKey]?.let { StepLog(LocalDate.parse(it), p[baseKey] ?: 0, p[lastKey] ?: 0, p[carriedKey] ?: 0) }
            val log = StepLog.of(old, reading, today)
            p[dayKey] = log.day.toString(); p[baseKey] = log.base; p[lastKey] = log.last; p[carriedKey] = log.carried
            // Close out the previous day at its last total, then keep today's running total.
            var days = StepHistory.decode(p[historyKey])
            if (old != null && old.day != log.day) days = StepHistory.with(days, old)
            p[historyKey] = StepHistory.encode(StepHistory.with(days, log))
            out = log
        }
        return out!!
    }

    /** One reading of the hardware step counter (it sends its current total as soon as it is registered). */
    suspend fun read(context: Context): Long? {
        if (!granted(context)) return null
        val sm = context.getSystemService(SensorManager::class.java) ?: return null
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null
        return withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(e: SensorEvent) { sm.unregisterListener(this); if (cont.isActive) cont.resume(e.values[0].toLong()) }
                    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
                }
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                cont.invokeOnCancellation { sm.unregisterListener(listener) }
            }
        }
    }

    /** Samples the counter every 15 minutes so the day boundary and reboots are tracked while the app is closed. */
    fun schedule(context: Context) {
        if (!granted(context) || !available(context)) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("steps-sample", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StepSampleWorker>(15, TimeUnit.MINUTES).build())
    }
}

class StepSampleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Steps.read(applicationContext)?.let { Steps.record(applicationContext, it, LocalDate.now()) }
        return Result.success()
    }
}

object Unlocks {
    /** "Usage access" special permission, granted in system settings. */
    fun granted(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** Times the lock screen was dismissed since midnight. */
    fun today(context: Context, zone: ZoneId = ZoneId.systemDefault()): Int? {
        if (!granted(context)) return null
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val start = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val events = usm.queryEvents(start, System.currentTimeMillis())
        val e = UsageEvents.Event()
        var n = 0
        while (events.hasNextEvent()) { events.getNextEvent(e); if (e.eventType == UsageEvents.Event.KEYGUARD_HIDDEN) n++ }
        return n
    }
}

object Place {
    private val latKey = doublePreferencesKey("placeLat")
    private val lonKey = doublePreferencesKey("placeLon")

    fun granted(context: Context) = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Saved approximate place (rounded to ~1 km), so sunrise/sunset works without asking for location every time. */
    fun saved(context: Context): Flow<Pair<Double, Double>?> = context.signals.data.map { p ->
        val lat = p[latKey] ?: return@map null; val lon = p[lonKey] ?: return@map null; lat to lon
    }

    /** Updates the saved place from the phone's last known location; asks for a fresh network fix if there is none. */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun refresh(context: Context) {
        if (!granted(context)) return
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER); add(LocationManager.PASSIVE_PROVIDER); add(LocationManager.GPS_PROVIDER)
        }
        var best: Location? = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (best == null && Build.VERSION.SDK_INT >= 30 && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            best = withTimeoutOrNull(15_000) {
                suspendCancellableCoroutine { cont ->
                    lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
                }
            }
        }
        val loc = best ?: return
        context.signals.edit { it[latKey] = Math.round(loc.latitude * 100) / 100.0; it[lonKey] = Math.round(loc.longitude * 100) / 100.0 }
    }
}
