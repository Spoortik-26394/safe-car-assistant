package carassistant

import kotlin.math.abs

/** [otherSide] means a U-turn is needed both to reach the place and to leave it. */
data class Place(val name: String, val type: PlaceType, val position: Position, val otherSide: Boolean = false)

data class StopOption(val place: Place, val minutesAway: Double, val extraMinutes: Double)

/** Replace with a real maps service later. */
interface MapService {
    fun places(): List<Place>
    fun minutesTo(from: Position, to: Place): Double
    fun minutesBetween(from: Place, to: Place): Double
}

class SimulatedMap(private val places: List<Place> = DEMO_PLACES) : MapService {
    override fun places() = places
    override fun minutesTo(from: Position, to: Place) = drive(from, to.position) + uTurn(to)
    override fun minutesBetween(from: Place, to: Place) =
        uTurn(from) + drive(from.position, to.position) + uTurn(to)

    private fun uTurn(p: Place) = if (p.otherSide) U_TURN_MIN else 0.0
    private fun drive(a: Position, b: Position) = (abs(a.x - b.x) + abs(a.y - b.y)) / SPEED_KMH * 60

    companion object {
        const val SPEED_KMH = 60.0
        const val U_TURN_MIN = 1.0

        val DESTINATION = Place("Office", PlaceType.OTHER, Position(20.0, 0.0))

        /** Invented places. The car starts at (0, 0) and drives east to the office. */
        val DEMO_PLACES = listOf(
            Place("Bluebird Cafe", PlaceType.CAFE, Position(4.0, 0.5)),
            Place("QuickFill Gas", PlaceType.GAS_STATION, Position(3.0, 0.0), otherSide = true),
            Place("Cedar Rest Area", PlaceType.REST_AREA, Position(6.0, 0.2)),
            Place("Hilltop Cafe", PlaceType.CAFE, Position(2.0, 5.0)),
            Place("Lakeside Hospital", PlaceType.HOSPITAL, Position(5.0, 1.0)),
            Place("City Library", PlaceType.OTHER, Position(8.0, 1.0)),
        )
    }
}

data class StopSearch(val options: List<StopOption>, val limitMinutes: Double?)

class StopPlanner(private val map: MapService) {

    private fun option(p: Place, from: Position, destination: Place): StopOption {
        val away = map.minutesTo(from, p)
        // extra = (time to stop + stop to destination) - direct time
        val extra = away + map.minutesBetween(p, destination) - map.minutesTo(from, destination)
        return StopOption(p, away, extra)
    }

    /** Break: smallest detour first. Starts at 3 extra minutes and widens only if nothing fits. */
    fun forBreak(from: Position, destination: Place, type: PlaceType?): StopSearch {
        val all = map.places()
            .filter { if (type != null) it.type == type else it.type in BREAK_TYPES }
            .map { option(it, from, destination) }
            .sortedBy { it.extraMinutes }
        for (limit in LIMITS_MIN) {
            val fit = all.filter { it.extraMinutes <= limit }
            if (fit.isNotEmpty()) return StopSearch(fit.take(3), limit)
        }
        return StopSearch(all.take(3), null)
    }

    /** Unwell or emergency: closest first. The detour doesn't matter. */
    fun closest(from: Position, destination: Place): List<StopOption> =
        map.places().filter { it.type != PlaceType.OTHER }
            .map { option(it, from, destination) }
            .sortedBy { it.minutesAway }.take(3)

    fun byName(name: String, from: Position, destination: Place): List<StopOption> =
        map.places().filter { it.name.contains(name.trim(), ignoreCase = true) }
            .map { option(it, from, destination) }
            .sortedBy { it.minutesAway }.take(3)

    companion object {
        val LIMITS_MIN = listOf(3.0, 6.0, 10.0)
        val BREAK_TYPES = setOf(PlaceType.CAFE, PlaceType.GAS_STATION, PlaceType.REST_AREA)
    }
}

/** Holds the route. It guides the driver; it never drives the car. */
class Navigator(val destination: Place) {
    var stop: Place? = null
        private set

    fun addStop(place: Place) { stop = place }
    fun clearStop() { stop = null }
    fun route(): String = listOfNotNull("Current location", stop?.name, destination.name).joinToString(" -> ")
}
