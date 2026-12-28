package carassistant

import kotlin.math.roundToInt

/** [label] is shown on a button. [phrase] is what the driver would say. */
data class Suggestion(val label: String, val phrase: String)

/**
 * Runs the conversation. It holds no safety rules of its own: every physical
 * action goes through [attempt], which asks [SafetyEngine] each time.
 *
 * Time is passed in through [tick], so tests and demos are repeatable.
 */
class Assistant(
    private val vehicle: Vehicle,
    private val map: MapService,
    private val navigator: Navigator,
    private val caller: EmergencyCaller,
    private val parser: IntentParser = KeywordParser(),
    /** Told about every safety decision, so a screen can show it. It can't change the decision. */
    private val onDecision: (CarAction, Decision) -> Unit = { _, _ -> },
) {
    private sealed interface Pending {
        data object None : Pending
        data class Confirm(val action: CarAction, val reasons: Set<Reason>) : Pending
        data class WaitForClear(val action: CarAction, val accepted: Set<Reason>) : Pending
        data class WhyStop(val askedTwice: Boolean = false) : Pending
        data class PickStop(val options: List<StopOption>, val unwell: Boolean, val askedTwice: Boolean = false) : Pending
        data object Countdown : Pending
    }

    private val planner = StopPlanner(map)
    private var pending: Pending = Pending.None
    private var waitedSec = 0

    /** Seconds until the emergency call, or null when no countdown is running. */
    val countdownSeconds: Int?
        get() = if (pending == Pending.Countdown) COUNTDOWN_SEC - waitedSec else null

    /** Replies that make sense right now. A screen can show them as buttons. */
    val suggestions: List<Suggestion>
        get() = when (val p = pending) {
            Pending.None -> listOf("I am cold", "Turn on the wiper", "Open the door", "I need a break").map { Suggestion(it, it) }
            is Pending.Confirm -> listOf(Suggestion("Yes", "yes"), Suggestion("No", "no"))
            is Pending.WhyStop -> listOf(
                Suggestion("I need a break", "I need a break"), Suggestion("Gas station", "gas station"),
                Suggestion("I feel dizzy", "I feel dizzy"), EMERGENCY, Suggestion("I'm fine", "I'm fine"),
            )
            is Pending.PickStop -> p.options.mapIndexed { i, o -> Suggestion("${i + 1}. ${o.place.name}", "${i + 1}") } +
                (if (p.unwell) listOf(EMERGENCY) else emptyList()) + CANCEL
            is Pending.WaitForClear, Pending.Countdown -> listOf(CANCEL)
        }

    fun hear(text: String): String {
        waitedSec = 0
        val intent = parser.parse(text)
        val p = pending
        return when (intent) {
            Intent.Emergency -> startCountdown("This sounds like an emergency.")
            Intent.Unwell -> if (p == Pending.Countdown) countdownReminder() else offerClosest()
            Intent.No -> cancel(p)
            Intent.Yes -> if (p is Pending.Confirm) attempt(p.action, p.reasons) else repeatQuestion(p)
            is Intent.Choose -> if (p is Pending.PickStop) choose(p, intent.number) else repeatQuestion(p)
            // These two keep any open question alive, such as a stop choice.
            is Intent.ChangeTemperature -> changeTemperature(intent.deltaC)
            is Intent.Wiper -> attempt(CarAction.SetWiper(intent.mode))
            // During a countdown only "cancel" stops the call.
            else -> if (p == Pending.Countdown) countdownReminder() else when (intent) {
                is Intent.OpenDoor -> attempt(CarAction.OpenDoor(intent.door))
                is Intent.TakeBreak -> offerBreak(intent.type)
                is Intent.GoTo -> goTo(intent.placeName)
                else -> repeatQuestion(p)
            }
        }
    }

    /** Call as time passes. Returns something to say, or null. */
    fun tick(seconds: Int): String? {
        var last: String? = null
        repeat(seconds) { tickOne()?.let { last = it } }
        return last
    }

    private fun tickOne(): String? {
        val p = pending
        if (p == Pending.None) return null
        waitedSec++
        return when (p) {
            is Pending.WaitForClear -> when {
                SafetyEngine.check(p.action, vehicle.read()) !is Decision.Wait -> attempt(p.action, p.accepted)
                waitedSec >= CLEAR_TIMEOUT_SEC -> reset("It's still not clear, so I've kept the door closed. Ask me again when you're ready.")
                else -> null
            }
            Pending.Countdown -> if (waitedSec >= COUNTDOWN_SEC) placeCall() else null
            is Pending.WhyStop -> onSilence {
                if (p.askedTwice) startCountdown("You haven't answered.")
                else ask(Pending.WhyStop(askedTwice = true), "Are you okay? $WHY_STOP")
            }
            is Pending.PickStop -> onSilence {
                when {
                    !p.unwell -> reset("No problem, I'll stay on the current route.")
                    p.askedTwice -> startCountdown("You haven't answered.")
                    else -> ask(p.copy(askedTwice = true), "Are you okay? Which stop would you like?\n${list(p.options)}")
                }
            }
            is Pending.Confirm -> onSilence { reset("No answer, so I haven't done anything.") }
            Pending.None -> null
        }
    }

    private fun onSilence(action: () -> String): String? = if (waitedSec >= SILENCE_SEC) action() else null

    // --- Physical actions ---------------------------------------------------

    private fun changeTemperature(delta: Double): String {
        val now = vehicle.read().cabinTempC
        val target = (now + delta).coerceIn(SafetyEngine.MIN_TEMP_C, SafetyEngine.MAX_TEMP_C)
        if (target == now) return "It's already at the ${if (delta > 0) "warmest" else "coolest"} setting, ${fmt(now)} C."
        return attempt(CarAction.SetTemperature(target))
    }

    private fun attempt(action: CarAction, accepted: Set<Reason> = emptySet()): String {
        val isDoor = action is CarAction.OpenDoor
        return when (val d = SafetyEngine.check(action, vehicle.read()).also { onDecision(action, it) }) {
            Decision.Allow -> execute(action)
            is Decision.AskFirst ->
                if (accepted.containsAll(d.reasons)) execute(action)
                // A wiper question must not cancel an emergency countdown.
                else if (pending == Pending.Countdown) "${texts(d.reasons)} I haven't changed anything. ${countdownReminder()}"
                else ask(Pending.Confirm(action, d.reasons), "${texts(d.reasons)} Do you still want me to ${verb(action)}?")
            is Decision.Wait ->
                ask(Pending.WaitForClear(action, accepted), "Hold on. ${d.reason.text} I'll open it when it's clear.")
            is Decision.Block ->
                if (isDoor && d.reason in setOf(Reason.MOVING, Reason.SPEED_UNKNOWN))
                    ask(Pending.WhyStop(), "I can't open the door. ${d.reason.text} $WHY_STOP")
                else { if (isDoor) pending = Pending.None; "I can't do that. ${d.reason.text}" }
        }
    }

    private fun execute(action: CarAction): String {
        val p = pending
        if (action is CarAction.OpenDoor || (p is Pending.Confirm && p.action == action)) pending = Pending.None
        vehicle.apply(action)
        // Read back: only claim success if the car really changed.
        val s = vehicle.read()
        val done = when (action) {
            is CarAction.SetTemperature -> s.cabinTempC == action.celsius
            is CarAction.SetWiper -> s.wiper == action.mode
            is CarAction.OpenDoor -> action.door in s.openDoors
        }
        if (!done) return "I tried to ${verb(action)}, but the car didn't respond."
        return when (action) {
            is CarAction.SetTemperature -> "I've set the temperature to ${fmt(action.celsius)} C."
            is CarAction.SetWiper -> if (action.mode == WiperMode.OFF) "Wipers are off." else "Wipers are on ${action.mode.name.lowercase()}."
            is CarAction.OpenDoor -> "I've opened the ${action.door.label}."
        }
    }

    // --- Stops --------------------------------------------------------------

    private fun offerBreak(type: PlaceType?): String {
        val found = planner.forBreak(vehicle.read().position, navigator.destination, type)
        if (found.options.isEmpty()) return "I couldn't find a ${type?.label ?: "place to stop"} nearby."
        val intro = when (found.limitMinutes) {
            StopPlanner.LIMITS_MIN.first() -> "These add 3 minutes or less:"
            null -> "Nothing is close to your route. The best options are:"
            else -> "Nothing fits within 3 minutes, so I looked up to ${found.limitMinutes.roundToInt()}:"
        }
        return ask(Pending.PickStop(found.options, unwell = false), "$intro\n${list(found.options)}\nWhich one?")
    }

    private fun offerClosest(): String {
        val options = planner.closest(vehicle.read().position, navigator.destination)
        if (options.isEmpty()) return startCountdown("I can't find a stop nearby. Pull over when it's safe.")
        return ask(
            Pending.PickStop(options, unwell = true),
            "I'm sorry you're not feeling well. If you can't drive safely, pull over as soon as it's safe. " +
                "The closest stops are:\n${list(options)}\nWhich one? Or say \"emergency\" and I'll call for help.",
        )
    }

    private fun goTo(name: String): String {
        val matches = planner.byName(name, vehicle.read().position, navigator.destination)
        return when (matches.size) {
            0 -> "I couldn't find \"$name\" on the map. Try another place."
            1 -> addStop(matches.single())
            else -> ask(Pending.PickStop(matches, unwell = false), "I found more than one:\n${list(matches)}\nWhich one?")
        }
    }

    private fun choose(p: Pending.PickStop, number: Int): String =
        p.options.getOrNull(number - 1)?.let(::addStop) ?: "Please choose 1 to ${p.options.size}."

    private fun addStop(o: StopOption): String {
        navigator.addStop(o.place)
        return reset("Stop added: ${o.place.name}, ${mins(o.minutesAway)} away. Route: ${navigator.route()}.")
    }

    // --- Emergency ----------------------------------------------------------

    private fun startCountdown(why: String): String {
        if (pending == Pending.Countdown) return countdownReminder()
        val nearest = planner.closest(vehicle.read().position, navigator.destination).firstOrNull()
        val pullOver = if (vehicle.read().moving == false) "" else " Pull over as soon as it's safe." +
            (nearest?.let { " The closest stop is ${it.place.name}, ${mins(it.minutesAway)} away." } ?: "")
        return ask(Pending.Countdown, "$why$pullOver Calling your emergency contact in $COUNTDOWN_SEC seconds. Say \"cancel\" to stop.")
    }

    private fun placeCall(): String {
        val s = vehicle.read()
        val motion = when (s.moving) { true -> "moving"; false -> "stopped"; null -> "motion unknown" }
        return reset(caller.callContact("Driver may need help. Car is $motion at (${fmt(s.position.x)}, ${fmt(s.position.y)})."))
    }

    private fun countdownReminder() = "I'm about to call your emergency contact. Say \"cancel\" to stop."

    // --- Conversation helpers -----------------------------------------------

    private fun cancel(p: Pending) = when (p) {
        Pending.None -> "Okay."
        Pending.Countdown -> reset("Call cancelled. Tell me if you need anything.")
        else -> reset("Okay, cancelled.")
    }

    private fun repeatQuestion(p: Pending) = when (p) {
        Pending.None -> "Sorry, I didn't understand that."
        is Pending.Confirm -> "Please say yes or no. Do you want me to ${verb(p.action)}?"
        is Pending.WaitForClear -> "I'm still waiting for it to be clear."
        is Pending.WhyStop -> WHY_STOP
        is Pending.PickStop -> "Which stop would you like?\n${list(p.options)}"
        Pending.Countdown -> countdownReminder()
    }

    private fun ask(next: Pending, text: String): String { pending = next; waitedSec = 0; return text }
    private fun reset(text: String) = ask(Pending.None, text)
    private fun texts(reasons: Set<Reason>) = reasons.joinToString(" ") { it.text }

    private fun verb(a: CarAction) = when (a) {
        is CarAction.SetTemperature -> "set the temperature to ${fmt(a.celsius)} C"
        is CarAction.SetWiper -> if (a.mode == WiperMode.OFF) "turn the wipers off" else "turn the wipers on"
        is CarAction.OpenDoor -> "open the ${a.door.label}"
    }

    private fun list(options: List<StopOption>) = options.mapIndexed { i, o ->
        "  ${i + 1}. ${o.place.name} (${o.place.type.label}): ${mins(o.minutesAway)} away, adds ${mins(o.extraMinutes)}"
    }.joinToString("\n")

    private fun mins(m: Double) = "${fmt(m)} min"
    private fun fmt(d: Double): String { val r = (d * 10).roundToInt() / 10.0; return if (r % 1.0 == 0.0) r.toInt().toString() else r.toString() }

    companion object {
        private val CANCEL = Suggestion("Cancel", "cancel")
        private val EMERGENCY = Suggestion("It's an emergency", "it's an emergency")
        const val SILENCE_SEC = 10
        const val COUNTDOWN_SEC = 10
        const val CLEAR_TIMEOUT_SEC = 20
        const val WHY_STOP = "Would you like a break at a cafe or gas station, another place you name, or is this an emergency?"
    }
}
