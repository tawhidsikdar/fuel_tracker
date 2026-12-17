package app.fueltracker.notify

import app.fueltracker.core.calc.DueState
import app.fueltracker.core.calc.ReminderState
import app.fueltracker.core.model.Reminder
import app.fueltracker.core.model.Ride

/** A [Notifier] that only remembers what it was asked to send. */
class RecordingNotifier : Notifier {
    val refuels = mutableListOf<Double>()
    val fuelLows = mutableListOf<Double>()
    val reminders = mutableListOf<Pair<Reminder, DueState>>()
    val rideConfirms = mutableListOf<Ride>()
    var permissionLostCount = 0

    override fun refuel(drivenKm: Double) { refuels += drivenKm }
    override fun fuelLow(rangeKm: Double) { fuelLows += rangeKm }
    override fun reminder(r: Reminder, state: ReminderState) { reminders += r to state.state }
    override fun rideConfirm(ride: Ride) { rideConfirms += ride }
    override fun permissionLost() { permissionLostCount++ }
}
