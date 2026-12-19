package app.fueltracker.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One process-wide lock for writes that read, decide and write across several tables: the daily checks, saving
 * a finished ride, switching a ride's "Not on bike", a Fuelio import and a backup restore. Holding it, none of
 * them sees another half done, and the checks never write back a stale snapshot over a restore.
 *
 * Not re-entrant: code that already holds it calls the `...Locked` variants (e.g. Checks.runLocked).
 */
object DataWriteLock {
    private val mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}
