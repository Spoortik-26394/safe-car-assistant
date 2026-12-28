package carassistant

import java.io.File

private class Session(contact: String?) {
    val car = SimulatedVehicle()
    val map = SimulatedMap()
    val nav = Navigator(SimulatedMap.DESTINATION)
    val assistant = Assistant(car, map, nav, EmergencyCaller(SimulatedCallService(), contact))

    fun screen() = with(car.state) {
        println("   [speed ${speedKmh ?: "?"} km/h | gear ${gear ?: "?"} | ${cabinTempC} C | wipers $wiper | open doors ${openDoors.ifEmpty { "none" }}]")
    }
    fun say(text: String) { println("\nDriver:    $text"); reply(assistant.hear(text)) }
    fun wait(sec: Int) { println("\n   ... $sec seconds pass ..."); assistant.tick(sec)?.let(::reply) }
    fun change(note: String, f: (VehicleState) -> VehicleState) { car.state = f(car.state); println("\n   * $note"); screen() }
    fun arrive() {
        val stop = nav.stop ?: return println("No stop has been added.")
        change("The driver reaches ${stop.name} and stops") { it.copy(speedKmh = 0.0, position = stop.position) }
        nav.clearStop()
    }
    private fun reply(t: String) = println("Assistant: ${t.replace("\n", "\n           ")}")
}

fun main(args: Array<String>) {
    val contact = EmergencyCaller.contactFrom(File("local.properties"))
    if (args.firstOrNull() == "chat") chat(Session(contact)) else demo(Session(contact))
}

private fun demo(s: Session) = with(s) {
    println("=== Safe Car Assistant demo (simulated car, simulated calls) ===")
    change("Driving at 60 km/h") { it.copy(speedKmh = 60.0, gear = Gear.D, raining = true) }
    println("\n--- 1. Temperature"); say("I am cold"); screen()
    println("\n--- 2. Wipers"); say("Turn on the wiper"); screen()
    println("\n--- 3. Door while moving, even slowly")
    change("Slowing to 5 km/h") { it.copy(speedKmh = 5.0) }
    say("Open the door"); say("I need a break"); say("1")
    println("\n--- 4. Door while stopped")
    arrive(); say("Open the door")
    change("Driver shifts to Park, and a cyclist approaches") { it.copy(gear = Gear.P, leftSideClear = false) }
    say("Open the door"); wait(3)
    change("The cyclist has passed") { it.copy(leftSideClear = true) }
    wait(1); screen()
    println("\n--- 5. Emergency")
    change("Later, driving again at 60 km/h") {
        it.copy(speedKmh = 60.0, gear = Gear.D, openDoors = emptySet(), position = Position(10.0, 0.0))
    }
    say("Open the door"); say("It's an emergency"); wait(10)
}

private fun chat(s: Session) {
    println("""
        Type what the driver says. Control the car with:
          /speed 60   /speed ?   /gear P|R|N|D   /rain on|off   /left clear|busy   /right clear|busy
          /lane on|off   /childlock on|off   /crash on|off   /wait 10   /arrive   /quit
    """.trimIndent())
    s.screen()
    while (true) {
        print("\n> ")
        val line = readlnOrNull()?.trim() ?: return
        if (line.isEmpty()) continue
        if (!line.startsWith("/")) { s.say(line); s.screen(); continue }
        val (cmd, v) = line.split(Regex("\\s+"), 2).let { it[0] to it.getOrElse(1) { "" } }
        val gear = Gear.entries.find { it.name.equals(v, true) }
        when {
            cmd == "/quit" -> return
            cmd == "/arrive" -> s.arrive()
            cmd == "/wait" && v.toIntOrNull() != null -> s.wait(v.toInt())
            cmd == "/speed" && (v == "?" || v.toDoubleOrNull() != null) -> s.change("speed $v") { it.copy(speedKmh = v.toDoubleOrNull()) }
            cmd == "/gear" && gear != null -> s.change("gear $gear") { it.copy(gear = gear) }
            cmd == "/left" && v in listOf("clear", "busy") -> s.change("left side $v") { it.copy(leftSideClear = v == "clear") }
            cmd == "/right" && v in listOf("clear", "busy") -> s.change("right side $v") { it.copy(rightSideClear = v == "clear") }
            v !in listOf("on", "off") -> println("Unknown command or value.")
            cmd == "/rain" -> s.change("rain $v") { it.copy(raining = v == "on") }
            cmd == "/lane" -> s.change("traffic lane $v") { it.copy(inTrafficLane = v == "on") }
            cmd == "/childlock" -> s.change("child lock $v") { it.copy(childLockOn = v == "on") }
            cmd == "/crash" -> s.change("crash $v") { it.copy(crashDetected = v == "on") }
            else -> println("Unknown command or value.")
        }
    }
}
