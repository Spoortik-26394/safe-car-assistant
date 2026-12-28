package carassistant

/** One simulated drive: the car, the route, the assistant and what a screen needs to show. */
class DriveSession(parser: IntentParser = KeywordParser(), private val map: MapService = SimulatedMap()) {
    enum class Speaker { DRIVER, ASSISTANT, SIMULATOR }
    data class Line(val speaker: Speaker, val text: String)
    data class SafetyCheck(val action: CarAction, val decision: Decision)

    private val car = SimulatedVehicle()
    private val lines = mutableListOf<Line>()
    val navigator = Navigator(SimulatedMap.DESTINATION)

    /** What the parser understood from the last request. */
    var lastIntent: Intent? = null
        private set

    /** The last safety decision, or null if the last request didn't involve a car action. */
    var lastCheck: SafetyCheck? = null
        private set

    val state: VehicleState get() = car.state
    val transcript: List<Line> get() = lines

    // No contact number is passed in, so calls always go to the simulated placeholder.
    val assistant = Assistant(
        car, map, navigator, EmergencyCaller(SimulatedCallService(), contact = null),
        parser = { text -> parser.parse(text).also { lastIntent = it } },
        onDecision = { action, decision -> lastCheck = SafetyCheck(action, decision) },
    )

    fun driverSays(text: String): String {
        lastCheck = null
        lines += Line(Speaker.DRIVER, text)
        return assistant.hear(text).also { lines += Line(Speaker.ASSISTANT, it) }
    }

    /** Call once a second. */
    fun tick(): String? = assistant.tick(1)?.also { lines += Line(Speaker.ASSISTANT, it) }

    fun change(f: (VehicleState) -> VehicleState) { car.state = f(car.state) }

    /** Null means the speed sensor has failed. Driving off selects D and closes the doors. */
    fun setSpeed(kmh: Double?) = change {
        if (kmh != null && kmh > 0) it.copy(
            speedKmh = kmh, gear = if (it.gear == Gear.R) Gear.R else Gear.D, openDoors = emptySet(),
        ) else it.copy(speedKmh = kmh)
    }

    /** A moving car can't be in Park, so selecting P also stops the simulated car. */
    fun setGear(gear: Gear) = change { it.copy(gear = gear, speedKmh = if (gear == Gear.P && it.speedKmh != null) 0.0 else it.speedKmh) }

    fun arriveAtStop() {
        val stop = navigator.stop ?: return
        change { it.copy(speedKmh = 0.0, position = stop.position) }
        navigator.clearStop()
        lines += Line(Speaker.SIMULATOR, "The driver reached ${stop.name} and stopped.")
    }
}
