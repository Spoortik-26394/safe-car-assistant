package carassistant

import kotlin.test.*

class DriveSessionTest {
    private val s = DriveSession()

    @Test fun `screen can show why a moving door was blocked`() {
        s.setSpeed(5.0); s.driverSays("open the door")
        assertEquals(Intent.OpenDoor(Door.DRIVER), s.lastIntent)
        assertEquals(Decision.Block(Reason.MOVING), s.lastCheck?.decision)
    }
    @Test fun `a request with no car action clears the last decision`() {
        s.driverSays("I am cold"); assertNotNull(s.lastCheck)
        s.driverSays("I need a break"); assertNull(s.lastCheck)
    }
    @Test fun `suggested buttons complete the whole stop flow`() {
        fun tap(label: String) = s.driverSays(s.assistant.suggestions.first { label in it.label }.phrase)
        s.setSpeed(60.0); tap("Open the door"); tap("break"); tap("Bluebird Cafe")
        assertEquals("Bluebird Cafe", s.navigator.stop?.name)
        s.arriveAtStop(); tap("Open the door"); assertTrue(s.state.openDoors.isEmpty())
        s.setGear(Gear.P); tap("Open the door"); assertEquals(setOf(Door.DRIVER), s.state.openDoors)
    }
    @Test fun `every suggestion is understood`() {
        fun check() = s.assistant.suggestions.forEach { assertNotEquals(Intent.Unknown, KeywordParser().parse(it.phrase), it.phrase) }
        check(); s.setSpeed(60.0)
        for (t in listOf("open the door", "I feel dizzy", "emergency")) { s.driverSays(t); check() }
    }
    @Test fun `countdown is visible and can be cancelled`() {
        s.driverSays("emergency"); assertEquals(10, s.assistant.countdownSeconds)
        s.tick(); assertEquals(9, s.assistant.countdownSeconds)
        s.driverSays("cancel"); assertNull(s.assistant.countdownSeconds)
    }
    @Test fun `simulated car stays consistent`() {
        s.driverSays("open the door"); s.setSpeed(30.0)
        assertEquals(Gear.D, s.state.gear); assertTrue(s.state.openDoors.isEmpty())
        s.setGear(Gear.P); assertEquals(0.0, s.state.speedKmh)
    }
    @Test fun `selecting Park does not hide a failed speed sensor`() {
        s.setSpeed(null); s.setGear(Gear.P); s.driverSays("open the door")
        assertEquals(Decision.Block(Reason.SPEED_UNKNOWN), s.lastCheck?.decision)
    }
}
