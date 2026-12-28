package carassistant

enum class Reason(val text: String) {
    MOVING("The car is moving."),
    SPEED_UNKNOWN("I can't confirm that the car has stopped."),
    NOT_IN_PARK("The car has stopped but isn't in Park. Please shift to Park first."),
    SENSOR_UNKNOWN("I can't check the area around the door, so I won't open it."),
    SIDE_NOT_CLEAR("Someone or something is approaching on that side."),
    IN_TRAFFIC_LANE("The car is in a traffic lane."),
    CHILD_LOCK("The child lock is on for that door."),
    RAINING("It may be raining and the car may be moving."),
    TEMP_OUT_OF_RANGE("That is outside the 16-28 C range."),
}

sealed interface Decision {
    data object Allow : Decision
    /** Allowed only after the driver accepts every listed reason. */
    data class AskFirst(val reasons: Set<Reason>) : Decision
    /** Not safe this moment, but likely to clear within seconds. */
    data class Wait(val reason: Reason) : Decision
    data class Block(val reason: Reason) : Decision
}

/**
 * Fixed rules with no AI. Every physical action passes through here, using a
 * fresh vehicle state, immediately before it is carried out.
 */
object SafetyEngine {
    const val MIN_TEMP_C = 16.0
    const val MAX_TEMP_C = 28.0

    fun check(action: CarAction, state: VehicleState): Decision = when (action) {
        is CarAction.SetTemperature ->
            // A NaN is never inside the range, so it is blocked too.
            if (action.celsius in MIN_TEMP_C..MAX_TEMP_C) Decision.Allow
            else Decision.Block(Reason.TEMP_OUT_OF_RANGE)
        is CarAction.SetWiper -> checkWiper(action.mode, state)
        is CarAction.OpenDoor -> checkDoor(action.door, state)
    }

    private fun checkWiper(mode: WiperMode, s: VehicleState): Decision =
        if (mode == WiperMode.OFF && s.moving != false && s.raining != false)
            Decision.AskFirst(setOf(Reason.RAINING))
        else Decision.Allow

    private fun checkDoor(door: Door, s: VehicleState): Decision {
        // 1. Movement comes first. No other condition can override it.
        when (s.moving) {
            null -> return Decision.Block(Reason.SPEED_UNKNOWN)
            true -> return Decision.Block(Reason.MOVING)
            false -> Unit
        }
        // 2. After a crash, getting out matters more than gear, lane or child lock.
        if (s.crashDetected) {
            return if (s.sideClear(door.side) == true) Decision.Allow
            else Decision.AskFirst(setOf(Reason.SIDE_NOT_CLEAR))
        }
        // 3. Normal stop.
        if (s.gear != Gear.P) return Decision.Block(Reason.NOT_IN_PARK)
        val sideClear = s.sideClear(door.side)
        if (sideClear == null || s.inTrafficLane == null || (door.rear && s.childLockOn == null))
            return Decision.Block(Reason.SENSOR_UNKNOWN)
        if (!sideClear) return Decision.Wait(Reason.SIDE_NOT_CLEAR)

        val ask = buildSet {
            if (s.inTrafficLane) add(Reason.IN_TRAFFIC_LANE)
            if (door.rear && s.childLockOn == true) add(Reason.CHILD_LOCK)
        }
        return if (ask.isEmpty()) Decision.Allow else Decision.AskFirst(ask)
    }
}
