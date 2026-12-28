package carassistant

/** The Android version will implement this with CarPropertyManager. */
interface Vehicle {
    fun read(): VehicleState
    fun apply(action: CarAction)
}

class SimulatedVehicle(var state: VehicleState = VehicleState()) : Vehicle {
    /** Set to true to simulate a car that ignores commands. */
    var ignoreCommands = false

    override fun read() = state

    override fun apply(action: CarAction) {
        if (ignoreCommands) return
        state = when (action) {
            is CarAction.SetTemperature -> state.copy(cabinTempC = action.celsius)
            is CarAction.SetWiper -> state.copy(wiper = action.mode)
            is CarAction.OpenDoor -> state.copy(openDoors = state.openDoors + action.door)
        }
    }
}
