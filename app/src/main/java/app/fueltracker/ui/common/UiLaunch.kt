package app.fueltracker.ui.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Launches work from a composable (a button tap) whose completion touches the UI: navigation, snackbars or
 * remembered state. It always resumes on the main thread, even when a suspend call it waits on (Room, DataStore)
 * resumes elsewhere; the composition scope alone does not guarantee that (e.g. in Compose tests), and
 * NavController must only be used on the main thread.
 */
fun CoroutineScope.launchUi(block: suspend CoroutineScope.() -> Unit): Job =
    launch(Dispatchers.Main.immediate, block = block)
