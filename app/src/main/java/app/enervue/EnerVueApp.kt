package app.enervue

import android.app.Application
import app.enervue.data.SiteStore
import app.enervue.data.TelemetryApi
import app.enervue.data.TelemetryRepository
import app.enervue.monitor.MonitorWorker
import app.enervue.monitor.Notifier
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

class EnerVueApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        // Keep background monitoring in step with the configured sites and notification preferences.
        container.siteStore.state
            .map { Triple(it.sites.isNotEmpty(), it.prefs.alertsEnabled, it.prefs.dailySummaryEnabled) to it.prefs }
            .distinctUntilChangedBy { it.first }
            .onEach { (key, prefs) -> MonitorWorker.sync(this, prefs, key.first) }
            .launchIn(appScope)
    }
}

/** Manual dependency graph; small enough that a DI framework would only add startup cost. */
class AppContainer(app: Application) {
    val siteStore = SiteStore(app)
    val api = TelemetryApi()
    val telemetry = TelemetryRepository(api, File(app.filesDir, "telemetry"))
}
