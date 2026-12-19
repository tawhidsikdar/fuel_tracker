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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.fueltracker.FuelTrackerApp
import app.fueltracker.data.activeVehicle
import app.fueltracker.ui.forms.CostForm
import app.fueltracker.ui.forms.CostViewModel
import app.fueltracker.ui.forms.FillUpForm
import app.fueltracker.ui.forms.FillUpViewModel
import app.fueltracker.ui.home.HomeScreen
import app.fueltracker.ui.home.HomeViewModel
import app.fueltracker.ui.log.LogScreen
import app.fueltracker.ui.log.LogViewModel
import app.fueltracker.ui.reminders.ReminderEditScreen
import app.fueltracker.ui.reminders.ReminderEditViewModel
import app.fueltracker.ui.reminders.RemindersScreen
import app.fueltracker.ui.reminders.RemindersViewModel
import app.fueltracker.ui.stats.StatsScreen
import app.fueltracker.ui.stats.StatsViewModel
import app.fueltracker.ui.onboarding.OnboardingScreen
import app.fueltracker.ui.onboarding.OnboardingViewModel
import app.fueltracker.ui.common.Format
import app.fueltracker.ui.settings.DataViewModel
import app.fueltracker.ui.settings.ImportScreen
import app.fueltracker.ui.settings.ImportViewModel
import app.fueltracker.ui.settings.RidesScreen
import app.fueltracker.ui.settings.SettingsScreen
import app.fueltracker.ui.settings.SettingsViewModel
import app.fueltracker.ui.settings.VehiclesScreen
import app.fueltracker.ui.settings.VehiclesViewModel
import app.fueltracker.ui.settings.RidesViewModel
import app.fueltracker.ui.settings.TrackingSettingsScreen
import app.fueltracker.ui.settings.TrackingSettingsViewModel

object Routes {
    const val HOME = "home"
    const val LOG = "log"
    const val STATS = "stats"
    const val REMINDERS = "reminders"
    const val SETTINGS = "settings"
    const val TRACKING_SETTINGS = "settings/tracking"
    const val RIDES = "settings/rides"
    const val IMPORT = "settings/import"
    const val VEHICLES = "settings/vehicles"
    const val FILLUP = "fillup/{id}"
    const val COST = "cost/{id}"
    const val REMINDER = "reminder/{id}"
    const val ONBOARDING = "onboarding"

    /** The id that opens a form for a new entry; any other id edits that entry. */
    const val NEW_ID = 0L
    fun fillUp(id: Long = NEW_ID) = "fillup/$id"
    fun cost(id: Long = NEW_ID) = "cost/$id"
    fun reminder(id: Long = NEW_ID) = "reminder/$id"
}

private const val NEW_ENTRY = Routes.NEW_ID

/** Set on the onboarding entry by the import screen: the vehicle a Fuelio import created or filled. */
private const val IMPORTED_VEHICLE = "importedVehicleId"

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", TabIcons.Gauge),
    Tab(Routes.LOG, "Log", TabIcons.List),
    Tab(Routes.STATS, "Stats", TabIcons.Bars),
    Tab(Routes.REMINDERS, "Reminders", TabIcons.Bell),
)

@Composable
fun AppNav(nav: NavHostController = rememberNavController()) {
    val app = LocalContext.current.applicationContext as FuelTrackerApp
    val prefs by app.container.prefs.data.collectAsState(initial = null)
    val vehicles by app.container.repository.vehicles().collectAsState(initial = emptyList())
    // Fixed by the first read: changing the start destination later would re-create the graph.
    var startRoute by remember { mutableStateOf<String?>(null) }
    val loaded = prefs ?: return // wait for the first read so the start route is right
    if (startRoute == null) startRoute = if (loaded.onboardingDone) Routes.HOME else Routes.ONBOARDING
    val start = startRoute ?: return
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
            composable(Routes.ONBOARDING) { entry ->
                val vm: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory)
                // Back from a Fuelio import: carry on with the imported vehicle at the intervals step.
                val imported by entry.savedStateHandle.getStateFlow<Long?>(IMPORTED_VEHICLE, null).collectAsState()
                LaunchedEffect(imported) {
                    val id = imported ?: return@LaunchedEffect
                    withContext(Dispatchers.Main.immediate) {
                        vm.continueAfterImport(id)
                        entry.savedStateHandle[IMPORTED_VEHICLE] = null
                    }
                }
                OnboardingScreen(vm, onImport = { nav.navigate(Routes.IMPORT) })
            }
            composable(Routes.HOME) {
                val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory)
                HomeScreen(
                    vm, app.container.repository, app.container.prefs,
                    onOpenStats = { nav.switchTab(Routes.STATS) },
                    onOpenReminder = { nav.navigate(Routes.reminder(it)) },
                    onAddFillUp = { nav.navigate(Routes.fillUp(NEW_ENTRY)) },
                    onAddCost = { nav.navigate(Routes.cost(NEW_ENTRY)) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                )
            }
            composable(Routes.LOG) {
                val vm: LogViewModel = viewModel(factory = LogViewModel.Factory)
                LogScreen(
                    vm, app.container.repository, app.container.prefs,
                    onOpenFillUp = { nav.navigate(Routes.fillUp(it)) },
                    onOpenCost = { nav.navigate(Routes.cost(it)) },
                )
            }
            composable(Routes.STATS) {
                val vm: StatsViewModel = viewModel(factory = StatsViewModel.Factory)
                StatsScreen(vm, app.container.repository, app.container.prefs)
            }
            composable(Routes.REMINDERS) {
                val vm: RemindersViewModel = viewModel(factory = RemindersViewModel.Factory)
                RemindersScreen(
                    vm, app.container.repository, app.container.prefs,
                    onOpen = { nav.navigate(Routes.reminder(it)) },
                    onAdd = { nav.navigate(Routes.reminder(NEW_ENTRY)) },
                )
            }
            composable(Routes.SETTINGS) {
                val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
                val data: DataViewModel = viewModel(factory = DataViewModel.Factory)
                SettingsScreen(
                    vm, data,
                    onOpenVehicles = { nav.navigate(Routes.VEHICLES) },
                    onOpenTracking = { nav.navigate(Routes.TRACKING_SETTINGS) },
                    onOpenImport = { nav.navigate(Routes.IMPORT) },
                )
            }
            composable(Routes.VEHICLES) {
                val vm: VehiclesViewModel = viewModel(factory = VehiclesViewModel.Factory)
                VehiclesScreen(vm)
            }
            composable(Routes.IMPORT) {
                val vm: ImportViewModel = viewModel(factory = ImportViewModel.Factory)
                ImportScreen(vm, Format.distanceLabel(loaded.distanceUnit)) { vehicleId ->
                    val previous = nav.previousBackStackEntry
                    if (previous?.destination?.route == Routes.ONBOARDING) previous.savedStateHandle[IMPORTED_VEHICLE] = vehicleId
                    nav.popBackStack()
                }
            }
            composable(Routes.TRACKING_SETTINGS) {
                val vm: TrackingSettingsViewModel = viewModel(factory = TrackingSettingsViewModel.Factory)
                TrackingSettingsScreen(vm, onOpenRides = { nav.navigate(Routes.RIDES) })
            }
            composable(Routes.RIDES) {
                val vm: RidesViewModel = viewModel(factory = RidesViewModel.Factory)
                RidesScreen(vm, loaded.distanceUnit)
            }
            composable(Routes.FILLUP, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: NEW_ENTRY
                // The vehicle every screen shows: the selected one if active, else the first active.
                val vehicleId = activeVehicle(vehicles, loaded.selectedVehicleId)?.id
                if (vehicleId == null) Placeholder("Fill-up") else {
                    val vm: FillUpViewModel = viewModel(
                        key = "fillup-$vehicleId-$id",
                        factory = FillUpViewModel.factory(vehicleId, id.takeIf { it != NEW_ENTRY }),
                    )
                    FillUpForm(vm, onDone = { nav.popBackStack() })
                }
            }
            composable(Routes.COST, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: NEW_ENTRY
                val vehicleId = activeVehicle(vehicles, loaded.selectedVehicleId)?.id
                if (vehicleId == null) Placeholder("Cost") else {
                    val vm: CostViewModel = viewModel(
                        key = "cost-$vehicleId-$id",
                        factory = CostViewModel.factory(vehicleId, id.takeIf { it != NEW_ENTRY }),
                    )
                    CostForm(vm, onDone = { nav.popBackStack() })
                }
            }
            composable(Routes.REMINDER, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                val id = entry.arguments?.getLong("id") ?: NEW_ENTRY
                // Same vehicle the Reminders list shows: the selected one, else the first active.
                val vehicleId = activeVehicle(vehicles, loaded.selectedVehicleId)?.id
                if (vehicleId == null) Placeholder("Reminder") else {
                    val vm: ReminderEditViewModel = viewModel(
                        key = "reminder-$vehicleId-$id",
                        factory = ReminderEditViewModel.factory(vehicleId, id.takeIf { it != NEW_ENTRY }),
                    )
                    ReminderEditScreen(vm, onDone = { nav.popBackStack() })
                }
            }
        }
    }
}

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(Routes.HOME) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize().testTag("screen-$name"), contentAlignment = Alignment.Center) { Text(name) }
}
