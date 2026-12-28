package carassistant

import kotlin.math.abs

enum class Gear { P, R, N, D }
enum class WiperMode { OFF, LOW, HIGH }
enum class Side { LEFT, RIGHT }

enum class Door(val label: String, val side: Side, val rear: Boolean) {
    DRIVER("driver's door", Side.LEFT, false),
    PASSENGER("passenger door", Side.RIGHT, false),
    REAR_LEFT("rear left door", Side.LEFT, true),
    REAR_RIGHT("rear right door", Side.RIGHT, true),
}

/** Position on a flat simulated map, in kilometres. */
data class Position(val x: Double, val y: Double)

/**
 * A snapshot of the car. A null sensor value means "unknown".
 * The safety engine never treats unknown as safe.
 */
data class VehicleState(
    val speedKmh: Double? = 0.0,
    val gear: Gear? = Gear.P,
    val leftSideClear: Boolean? = true,
    val rightSideClear: Boolean? = true,
    val inTrafficLane: Boolean? = false,
    val childLockOn: Boolean? = false,
    val raining: Boolean? = false,
    val crashDetected: Boolean = false,
    val cabinTempC: Double = 20.0,
    val wiper: WiperMode = WiperMode.OFF,
    val openDoors: Set<Door> = emptySet(),
    val position: Position = Position(0.0, 0.0),
) {
    /** True or false when known, null when the speed reading can't be trusted. */
    val moving: Boolean?
        get() = speedKmh?.takeIf { it.isFinite() }?.let { abs(it) > 0.0 }

    fun sideClear(side: Side) = if (side == Side.LEFT) leftSideClear else rightSideClear
}

/** The only things the assistant can physically do to the car. */
sealed interface CarAction {
    data class SetTemperature(val celsius: Double) : CarAction
    data class SetWiper(val mode: WiperMode) : CarAction
    data class OpenDoor(val door: Door) : CarAction
}

enum class PlaceType(val label: String) {
    CAFE("cafe"), GAS_STATION("gas station"), REST_AREA("rest area"), HOSPITAL("hospital"), OTHER("place")
}

/** What the driver appears to want. This comes from a parser and is NOT trusted. */
sealed interface Intent {
    data class ChangeTemperature(val deltaC: Double) : Intent
    data class Wiper(val mode: WiperMode) : Intent
    data class OpenDoor(val door: Door) : Intent
    data class TakeBreak(val type: PlaceType? = null) : Intent
    data class GoTo(val placeName: String) : Intent
    data class Choose(val number: Int) : Intent
    data object Unwell : Intent
    data object Emergency : Intent
    data object Yes : Intent
    data object No : Intent
    data object Unknown : Intent
}
