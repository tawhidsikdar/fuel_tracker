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
    /** Each ride with the vehicle name the question names. */
    val rideConfirms = mutableListOf<Pair<Ride, String>>()
    var permissionLostCount = 0
    var cancelledRefuels = 0
    var cancelledRideConfirms = 0

    override fun refuel(alertKm: Double) { refuels += alertKm }
    override fun fuelLow(rangeKm: Double) { fuelLows += rangeKm }
    override fun reminder(r: Reminder, state: ReminderState) { reminders += r to state.state }
    override fun rideConfirm(ride: Ride, vehicleName: String) { rideConfirms += ride to vehicleName }
    override fun permissionLost() { permissionLostCount++ }
    override fun cancelRefuel() { cancelledRefuels++ }
    override fun cancelRideConfirm() { cancelledRideConfirms++ }
}
