package carassistant

import java.io.File
import java.util.Properties

fun interface CallService { fun call(number: String, message: String) }

/** Records calls instead of making them. This prototype contains no real dialer. */
class SimulatedCallService : CallService {
    data class Call(val number: String, val message: String)
    val calls = mutableListOf<Call>()
    override fun call(number: String, message: String) { calls += Call(number, message) }
}

/**
 * The only route to a [CallService]. It accepts a full personal phone number
 * and refuses 911 and every other short or emergency-style number.
 */
class EmergencyCaller(private val service: CallService, private val contact: String?) {

    /** Returns text for the screen. The number is masked. */
    fun callContact(message: String): String {
        if (contact.isNullOrBlank()) {
            service.call(PLACEHOLDER, message)
            return "SIMULATED CALL to a placeholder contact: $message"
        }
        if (!isAllowedTestNumber(contact))
            return "Call blocked: the test contact must be a full personal number, never 911."
        service.call(contact, message)
        return "SIMULATED CALL to contact ending ${contact.filter(Char::isDigit).takeLast(2)}: $message"
    }

    companion object {
        const val PLACEHOLDER = "TEST-CONTACT"

        fun isAllowedTestNumber(raw: String): Boolean {
            // Rejects letters, pauses (',' ';'), '*' and '#', which could hide another number.
            if (!Regex("""\+?[0-9 ().\-]+""").matches(raw.trim())) return false
            val digits = raw.filter(Char::isDigit)
            if (digits.length !in 10..15) return false
            return !digits.startsWith("911") && !digits.startsWith("1911")
        }

        /** Reads emergency.contact from a file that Git ignores. */
        fun contactFrom(file: File): String? {
            if (!file.exists()) return null
            return Properties().apply { file.inputStream().use(::load) }
                .getProperty("emergency.contact")?.takeIf { it.isNotBlank() }
        }
    }
}
