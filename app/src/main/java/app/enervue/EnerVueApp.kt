package app.enervue

import android.app.Application
import app.enervue.data.SiteStore
import app.enervue.data.TelemetryApi
import app.enervue.data.TelemetryRepository
import java.io.File

class EnerVueApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

/** Manual dependency graph; small enough that a DI framework would only add startup cost. */
class AppContainer(app: Application) {
    val siteStore = SiteStore(app)
    val api = TelemetryApi()
    val telemetry = TelemetryRepository(api, File(app.filesDir, "telemetry"))
}
