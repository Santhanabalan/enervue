package app.enervue.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.enervue.AppContainer
import app.enervue.EnerVueApp
import app.enervue.data.AppState
import app.enervue.ui.setup.SetupScreen
import app.enervue.ui.setup.SetupViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable data class SetupRoute(val link: String? = null, val firstRun: Boolean = true)

@Serializable data object MainRoute

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as EnerVueApp).container

@Composable
fun EnerVueRoot(appState: AppState, pendingLink: StateFlow<String?>, onLinkConsumed: () -> Unit) {
    val nav = rememberNavController()
    val link by pendingLink.collectAsStateWithLifecycle()
    val start: Any = if (appState.sites.isEmpty()) SetupRoute() else MainRoute

    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        if (appState.sites.isEmpty()) {
            nav.navigate(SetupRoute(l)) { popUpTo(0) { inclusive = true } }
        } else {
            nav.navigate(SetupRoute(l, firstRun = false)) { launchSingleTop = false }
        }
        onLinkConsumed()
    }

    NavHost(
        navController = nav,
        startDestination = start,
        enterTransition = { fadeIn(tween(260)) + scaleIn(tween(260), initialScale = 0.96f) },
        exitTransition = { fadeOut(tween(180)) },
        popEnterTransition = { fadeIn(tween(260)) },
        popExitTransition = { fadeOut(tween(180)) + scaleOut(tween(200), targetScale = 0.96f) },
    ) {
        composable<SetupRoute> { entry ->
            val route = entry.toRoute<SetupRoute>()
            val c = appContainer()
            val vm = viewModel { SetupViewModel(c.api, c.siteStore, route.link) }
            SetupScreen(
                viewModel = vm,
                onDone = { nav.openMain() },
                onBack = if (route.firstRun || appState.sites.isEmpty()) null else ({ nav.popBackStack() }),
            )
        }
        composable<MainRoute> {
            MainScaffold(
                appState = appState,
                onAddSite = { nav.navigate(SetupRoute(firstRun = false)) },
                onAllSitesRemoved = { nav.navigate(SetupRoute()) { popUpTo(0) } },
            )
        }
    }
}

private fun NavHostController.openMain() = navigate(MainRoute) { popUpTo(0) { inclusive = true }; launchSingleTop = true }
