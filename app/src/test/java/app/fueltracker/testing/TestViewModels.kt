package app.fueltracker.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.rules.ExternalResource

/**
 * Owns view models a test builds by hand, so they can be cleared (their viewModelScope cancelled) before the
 * test closes its database. Otherwise a `stateIn(WhileSubscribed)` upstream keeps querying a closed database
 * after the test, and the failure surfaces in a later test.
 */
class TestViewModels {
    private val store = ViewModelStore()
    private var next = 0

    fun <T : ViewModel> own(vm: T): T {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = vm as V
        }
        return ViewModelProvider(store, factory)["vm-${next++}", vm.javaClass]
    }

    fun clear() = store.clear()
}

/**
 * Runs [cleanup] after everything the rules inside it have torn down: put it outside a Compose rule with
 * RuleChain, so the composition is gone before view models are cleared and the database is closed.
 */
class AfterAll(private val cleanup: () -> Unit) : ExternalResource() {
    override fun after() = cleanup()
}
