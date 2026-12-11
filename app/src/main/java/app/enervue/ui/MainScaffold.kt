package app.enervue.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import app.enervue.monitor.MonitorWorker
import app.enervue.monitor.Notifier
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.viewmodel.compose.viewModel
import app.enervue.data.AppState
import app.enervue.ui.events.EventsScreen
import app.enervue.ui.history.AnalyticsScreen
import app.enervue.ui.history.HistoryViewModel
import app.enervue.ui.live.LiveScreen
import app.enervue.ui.overview.OverviewScreen
import app.enervue.ui.overview.OverviewViewModel
import app.enervue.ui.settings.SettingsScreen
import kotlinx.coroutines.launch
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

@Serializable data object OverviewTab
@Serializable data object AnalyticsTab
@Serializable data object EventsTab
@Serializable data object LiveTab
@Serializable data object SettingsTab

private data class Tab(val route: Any, val type: KClass<*>, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(OverviewTab, OverviewTab::class, "Overview", Icons.Rounded.WbSunny),
    Tab(AnalyticsTab, AnalyticsTab::class, "Analytics", Icons.Rounded.BarChart),
    Tab(EventsTab, EventsTab::class, "Events", Icons.Rounded.NotificationsActive),
    Tab(LiveTab, LiveTab::class, "Live", Icons.Rounded.Sensors),
    Tab(SettingsTab, SettingsTab::class, "Settings", Icons.Rounded.Settings),
)

@Composable
fun MainScaffold(appState: AppState, onAddSite: () -> Unit, onAllSitesRemoved: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val site = appState.activeSite ?: return
    val c = appContainer()
    val scope = rememberCoroutineScope()
    // Scoped to the main destination so Analytics and Events share one range and one download.
    // Overview and Live share one live feed and refresh loop.
    val overviewVm = viewModel(key = "overview-${site.sno}") { OverviewViewModel(c, site, appState.prefs) }
    val historyVm = viewModel(key = "history-${site.sno}") { HistoryViewModel(c, site, appState.prefs) }
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) MonitorWorker.checkNow(context)
    }
    LaunchedEffect(appState.prefs.notificationsPrompted) {
        val p = appState.prefs
        if (Build.VERSION.SDK_INT >= 33 && !p.notificationsPrompted && (p.alertsEnabled || p.dailySummaryEnabled) && !Notifier.canNotify(context)) {
            c.siteStore.updatePrefs { it.copy(notificationsPrompted = true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                tabs.forEach { tab ->
                    val selected = backStack?.destination?.hasRoute(tab.type) == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = OverviewTab,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
            enterTransition = { fadeIn(tween(220, delayMillis = 60)) },
            exitTransition = { fadeOut(tween(120)) },
        ) {
            composable<OverviewTab> { OverviewScreen(overviewVm, appState.sites) { sno -> scope.launch { c.siteStore.setActive(sno) } } }
            composable<AnalyticsTab> { AnalyticsScreen(historyVm) }
            composable<EventsTab> { EventsScreen(historyVm) }
            composable<LiveTab> { LiveScreen(overviewVm) }
            composable<SettingsTab> { SettingsScreen(appState, onAddSite, onAllSitesRemoved) }
        }
    }
}
