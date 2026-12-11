package app.enervue.monitor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.enervue.EnerVueApp
import app.enervue.MainActivity
import app.enervue.R
import app.enervue.domain.Alert
import app.enervue.domain.AlertPolicy
import app.enervue.domain.SiteConfig
import app.enervue.domain.SiteHealth
import app.enervue.domain.SiteStatus
import app.enervue.domain.SolarModel
import app.enervue.domain.SolarSite
import app.enervue.domain.UserPrefs
import app.enervue.ui.components.Fmt
import java.time.Instant
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** Polls every configured site in the background and raises notifications on outages, faults and silence. */
class MonitorWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as EnerVueApp).container
        val state = c.siteStore.current()
        val memory = applicationContext.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        var failures = 0
        for (site in state.sites) {
            runCatching { check(site, state.prefs, memory) }.onFailure { failures++ }
        }
        return if (failures > 0 && failures == state.sites.size && runAttemptCount < 2) Result.retry() else Result.success()
    }

    private suspend fun check(site: SiteConfig, prefs: UserPrefs, memory: android.content.SharedPreferences) {
        val c = (applicationContext as EnerVueApp).container
        val solar = SolarSite.of(site, prefs)
        val live = c.telemetry.live(site)
        val status = SiteHealth.statusOf(live, solar, staleMs = prefs.silentAlertMinutes * 60_000L)
        val key = "status_${site.sno}"
        val previous = memory.getString(key, null)?.let { runCatching { SiteStatus.valueOf(it) }.getOrNull() }
        memory.edit().putString(key, status.name).apply()

        if (prefs.alertsEnabled) {
            when (val alert = AlertPolicy.decide(previous, status)) {
                is Alert.Problem -> Notifier.alert(applicationContext, site, alert.status, live.lastSeenAt)
                is Alert.Recovered -> Notifier.recovered(applicationContext, site, alert.from)
                null -> Unit
            }
        }

        if (prefs.dailySummaryEnabled) {
            val now = Instant.now().atZone(site.zone)
            val today = now.toLocalDate()
            val sentKey = "summary_${site.sno}"
            val afterSunset = solar.lat?.let { !SolarModel.isDaylight(System.currentTimeMillis(), solar, -2.0) && now.toLocalTime().isAfter(LocalTime.NOON) }
                ?: now.toLocalTime().isAfter(LocalTime.of(19, 0))
            if (afterSunset && memory.getString(sentKey, null) != today.toString()) {
                val gen = c.telemetry.gen(site)
                val expected = SolarModel.expectedKwh(today, solar)
                // Only mark as sent once delivered, so a summary blocked by a missing permission is retried later.
                if (Notifier.summary(applicationContext, site, prefs, gen.todayKwh, expected)) {
                    memory.edit().putString(sentKey, today.toString()).apply()
                }
            }
        }
    }

    companion object {
        private const val WORK_NAME = "enervue-monitor"
        private const val STATE_PREFS = "monitor_state"

        /** Keeps the periodic check scheduled only while at least one notification type is wanted. */
        fun sync(context: Context, prefs: UserPrefs, hasSites: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!hasSites || prefs.checkIntervalMinutes <= 0 || (!prefs.alertsEnabled && !prefs.dailySummaryEnabled)) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<MonitorWorker>(prefs.checkIntervalMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            // UPDATE keeps the schedule but applies a changed interval.
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** Runs one check right away, e.g. after notifications are switched on or permission is granted. */
        fun checkNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<MonitorWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("$WORK_NAME-now", ExistingWorkPolicy.REPLACE, request)
        }
    }
}

object Notifier {
    private const val ALERTS = "alerts"
    private const val SUMMARY = "summary"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(ALERTS, "Outages & faults", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Grid outages, inverter faults and loggers that stop reporting in daylight"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(SUMMARY, "Daily summary", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Generation summary after sunset"
            },
        )
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun alert(context: Context, site: SiteConfig, status: SiteStatus, lastSeen: Long) {
        val (title, text) = when (status) {
            SiteStatus.GridOutage -> "Grid outage at ${site.name}" to "Grid voltage dropped to 0 V, so the inverter disconnected. Generation is paused until supply returns."
            SiteStatus.Fault -> "Inverter fault at ${site.name}" to "The inverter reported a protection fault and stopped exporting."
            SiteStatus.Offline -> "${site.name} stopped reporting" to "No data since ${Fmt.ago(lastSeen)}. Check the logger's power and network."
            else -> return
        }
        post(context, site, ALERTS, title, text, NotificationCompat.PRIORITY_HIGH)
    }

    fun recovered(context: Context, site: SiteConfig, from: SiteStatus) {
        val what = when (from) {
            SiteStatus.GridOutage -> "Grid supply is back"
            SiteStatus.Offline -> "Logger is reporting again"
            else -> "Fault cleared"
        }
        post(context, site, ALERTS, "${site.name} is back to normal", "$what and the inverter is running.", NotificationCompat.PRIORITY_DEFAULT)
    }

    fun summary(context: Context, site: SiteConfig, prefs: UserPrefs, todayKwh: Double?, expectedKwh: Double?): Boolean {
        val pct = if (todayKwh != null && expectedKwh != null && expectedKwh > 0) " (${Fmt.num(todayKwh / expectedKwh * 100, 0)}% of clear-sky)" else ""
        val saved = todayKwh?.let { " · ${Fmt.money(it * prefs.tariffPerKwh, prefs.currency)} saved" } ?: ""
        return post(context, site, SUMMARY, "${site.name}: ${Fmt.kwh(todayKwh)} today", "Generated ${Fmt.kwh(todayKwh)}$pct$saved.", NotificationCompat.PRIORITY_DEFAULT)
    }

    fun test(context: Context, site: SiteConfig): Boolean =
        post(context, site, ALERTS, "EnerVue alerts are on", "You'll hear about outages, faults and silent loggers at ${site.name}.", NotificationCompat.PRIORITY_DEFAULT)

    private fun post(context: Context, site: SiteConfig, channel: String, title: String, text: String, priority: Int): Boolean {
        if (!canNotify(context)) return false
        val open = PendingIntent.getActivity(
            context,
            site.sno.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(priority)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify("${channel}_${site.sno}".hashCode(), n)
            true
        } catch (_: SecurityException) {
            false // Permission revoked between the check and the post.
        }
    }
}
