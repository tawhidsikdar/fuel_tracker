package app.fueltracker.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.fueltracker.FuelTrackerApp
import app.fueltracker.ui.onboarding.OnboardingScreen
import app.fueltracker.ui.onboarding.OnboardingViewModel

object Routes {
    const val HOME = "home"
    const val LOG = "log"
    const val STATS = "stats"
    const val REMINDERS = "reminders"
    const val SETTINGS = "settings"
    const val FILLUP = "fillup/{id}"
    const val COST = "cost/{id}"
    const val REMINDER = "reminder/{id}"
    const val ONBOARDING = "onboarding"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", TabIcons.Gauge),
    Tab(Routes.LOG, "Log", TabIcons.List),
    Tab(Routes.STATS, "Stats", TabIcons.Bars),
    Tab(Routes.REMINDERS, "Reminders", TabIcons.Bell),
)

@Composable
fun AppNav() {
    val app = LocalContext.current.applicationContext as FuelTrackerApp
    val prefs by app.container.prefs.data.collectAsState(initial = null)
    val loaded = prefs ?: return // wait for the first read so the start route is right
    val nav = rememberNavController()
    val start = if (loaded.onboardingDone) Routes.HOME else Routes.ONBOARDING
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    // Finishing onboarding flips this flag; move on to Home when it does.
    LaunchedEffect(loaded.onboardingDone, route) {
        if (loaded.onboardingDone && route == Routes.ONBOARDING) {
            nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
        }
    }

    Scaffold(
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { nav.switchTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = start, modifier = Modifier.padding(padding)) {
            composable(Routes.ONBOARDING) {
                val vm: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory)
                // The Fuelio import flow arrives in a later task; until then this opens Settings.
                OnboardingScreen(vm, onImport = { nav.navigate(Routes.SETTINGS) })
            }
            composable(Routes.HOME) { Placeholder("Home") }
            composable(Routes.LOG) { Placeholder("Log") }
            composable(Routes.STATS) { Placeholder("Stats") }
            composable(Routes.REMINDERS) { Placeholder("Reminders") }
            composable(Routes.SETTINGS) { Placeholder("Settings") }
            composable(Routes.FILLUP) { Placeholder("Fill-up") }
            composable(Routes.COST) { Placeholder("Cost") }
            composable(Routes.REMINDER) { Placeholder("Reminder") }
        }
    }
}

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize().testTag("screen-$name"), contentAlignment = Alignment.Center) { Text(name) }
}
