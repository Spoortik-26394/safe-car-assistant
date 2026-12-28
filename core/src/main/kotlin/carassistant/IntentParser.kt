package carassistant

/**
 * Turns words into an [Intent]. An AI model can replace [KeywordParser] later.
 * Whatever it returns still goes through [SafetyEngine], so a wrong or
 * manipulated answer can't open a door in a moving car.
 */
fun interface IntentParser { fun parse(text: String): Intent }

class KeywordParser : IntentParser {
    override fun parse(text: String): Intent {
        val original = text.lowercase().replace('\u2019', '\'').trim()
        // "It's not an emergency, I need a break" -> judge only what remains.
        val t = original.replace(Regex("""\b(it'?s |this is )?(not|no|isn't) (an? )?emergency\b"""), " ").trim(' ', ',', '.', '!')
        if (t.isEmpty()) return if (original.isEmpty()) Intent.Unknown else Intent.No

        fun has(pattern: String) = Regex("""\b(?:$pattern)\b""").containsMatchIn(t)

        // Health and emergencies first, so "I can't breathe" isn't read as a "no".
        if (has("emergency|911|police|ambulance|chest pain|heart attack|can'?t breathe|cannot breathe|passing out|call for help"))
            return Intent.Emergency
        if (has("dizzy|unwell|uneasy|uneasiness|sick|nauseous|faint|throw up|vomit|(not|don'?t|do not) feel(ing)? (well|good|okay|ok|right)|not (well|okay|ok|fine|alright|all right)"))
            return Intent.Unwell

        Regex("""^(?:option |number )?([1-9])\.?$""").find(t)?.let { return Intent.Choose(it.groupValues[1].toInt()) }
        if (has("^(cancel|no|nope|never mind|nevermind|stop calling|i'?m (okay|ok|fine))")) return Intent.No
        // A negated command must never run: "don't open the door".
        if (has("don'?t|do not|never|not")) return Intent.Unknown
        if (has("^(yes|yeah|yep|sure|ok|okay|confirm|go ahead)$")) return Intent.Yes

        if (has("open|unlock") && has("doors?")) return Intent.OpenDoor(
            when {
                has("rear left|back left|left rear|left back") -> Door.REAR_LEFT
                has("rear right|back right|right rear|right back") -> Door.REAR_RIGHT
                has("passenger|passenger's") -> Door.PASSENGER
                else -> Door.DRIVER
            }
        )
        if (has("wipers?")) return Intent.Wiper(
            when {
                has("off|stop") -> WiperMode.OFF
                has("high|fast|faster") -> WiperMode.HIGH
                else -> WiperMode.LOW
            }
        )
        if (has("cold|freezing|chilly|warmer")) return Intent.ChangeTemperature(+2.0)
        if (has("hot|warm|cooler")) return Intent.ChangeTemperature(-2.0)

        Regex("""^(?:please )?(?:take me to|go to|drive to|navigate to|add (?:a )?stop at|stop at)\s+(?:the |a |an )?(.+)$""")
            .find(t)?.groupValues?.get(1)?.let { place ->
                return typeOf(place)?.let { Intent.TakeBreak(it) } ?: Intent.GoTo(place)
            }
        typeIn(t)?.let { return Intent.TakeBreak(it) }
        if (has("break|rest|restroom|bathroom|stretch|stop the car|pull over|need to stop|want to stop"))
            return Intent.TakeBreak()
        return Intent.Unknown
    }

    /** Only when the whole phrase is a type, so "Bluebird Cafe" stays a name. */
    private fun typeOf(s: String): PlaceType? = TYPES.entries.firstOrNull { Regex("(?:nearest |nearby )?(?:${it.key})").matches(s) }?.value
    private fun typeIn(s: String): PlaceType? = TYPES.entries.firstOrNull { Regex("""\b(?:${it.key})\b""").containsMatchIn(s) }?.value

    private companion object {
        val TYPES = linkedMapOf(
            "cafe|café|coffee|coffee shop|starbucks" to PlaceType.CAFE,
            "gas|gas station|fuel" to PlaceType.GAS_STATION,
            "rest area|rest stop" to PlaceType.REST_AREA,
            "hospital" to PlaceType.HOSPITAL,
        )
    }
}
