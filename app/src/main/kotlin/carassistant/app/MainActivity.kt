package carassistant.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import carassistant.CarAction
import carassistant.Decision
import carassistant.DriveSession
import carassistant.DriveSession.Speaker
import carassistant.Gear
import carassistant.Suggestion
import carassistant.VehicleState
import carassistant.WiperMode
import java.util.Locale
import android.content.Intent as AndroidIntent

/** Draws a [DriveSession] and passes input to it. All safety rules live in the core module. */
class MainActivity : Activity() {

    private var session = DriveSession()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var heldSeconds = 0
    private var rendering = false
    private var shownSuggestions: List<Suggestion>? = null
    private var shownLines = -1

    private val handler = Handler(Looper.getMainLooper())
    private val everySecond = object : Runnable {
        override fun run() {
            onSecond()
            handler.postDelayed(this, 1000)
        }
    }

    private val gearIds = mapOf(
        Gear.P to R.id.gear_p, Gear.R to R.id.gear_r, Gear.N to R.id.gear_n, Gear.D to R.id.gear_d,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        find<Button>(R.id.send).setOnClickListener { sendTyped() }
        find<EditText>(R.id.input).setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) { sendTyped(); true } else false
        }
        find<Button>(R.id.talk).setOnClickListener { listen() }
        find<Button>(R.id.arrive).setOnClickListener { session.arriveAtStop(); render() }
        find<Button>(R.id.reset).setOnClickListener {
            tts?.stop()
            session = DriveSession()
            shownLines = -1
            render()
        }

        find<SeekBar>(R.id.speed_slider).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) { session.setSpeed(value.toDouble()); render() }
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        find<RadioGroup>(R.id.gears).setOnCheckedChangeListener { _, id ->
            val gear = gearIds.entries.firstOrNull { it.value == id }?.key
            if (!rendering && gear != null) { session.setGear(gear); render() }
        }
        onSwitch(R.id.left_busy) { on -> session.change { it.copy(leftSideClear = !on) } }
        onSwitch(R.id.raining) { on -> session.change { it.copy(raining = on) } }
        onSwitch(R.id.traffic_lane) { on -> session.change { it.copy(inTrafficLane = on) } }
        onSwitch(R.id.child_lock) { on -> session.change { it.copy(childLockOn = on) } }
        onSwitch(R.id.crash) { on -> session.change { it.copy(crashDetected = on) } }
        onSwitch(R.id.speed_failed) { on ->
            session.setSpeed(if (on) null else find<SeekBar>(R.id.speed_slider).progress.toDouble())
        }
        find<Switch>(R.id.speak_replies).apply {
            isChecked = true
            setOnCheckedChangeListener { _, on -> if (!on) tts?.stop() }
        }

        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale.US
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        handler.postDelayed(everySecond, 1000)
    }

    override fun onPause() {
        handler.removeCallbacks(everySecond)
        tts?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    // --- Input ---------------------------------------------------------------

    private fun sendTyped() {
        val input = find<EditText>(R.id.input)
        val text = input.text.toString().trim()
        input.text.clear()
        if (text.isNotEmpty()) driverSays(text)
    }

    private fun listen() {
        tts?.stop()
        val intent = AndroidIntent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        try {
            startActivityForResult(intent, REQUEST_SPEECH)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_speech, Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: AndroidIntent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SPEECH || resultCode != RESULT_OK) return
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(::driverSays)
    }

    private fun driverSays(text: String) {
        speak(session.driverSays(text))
        render()
    }

    // --- Time and speech -----------------------------------------------------

    /**
     * Silence is counted only after the assistant stops talking, so the driver has time to answer.
     * The hold is capped: a stuck speech engine must never stop an emergency countdown.
     */
    private fun onSecond() {
        if (heldSeconds < MAX_HOLD_SEC && tts?.isSpeaking == true) {
            heldSeconds++
            return
        }
        session.tick()?.let(::speak)
        render()
    }

    private fun speak(text: String) {
        heldSeconds = 0
        if (ttsReady && find<Switch>(R.id.speak_replies).isChecked)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    // --- Drawing -------------------------------------------------------------

    private fun render() {
        rendering = true
        val s = session.state
        find<TextView>(R.id.speed_text).text = s.speedKmh?.let { "${it.toInt()} km/h" } ?: "Speed unknown"
        find<TextView>(R.id.car_text).text = listOf(
            "Gear: ${s.gear ?: "unknown"}",
            "Cabin: ${s.cabinTempC} \u00B0C",
            "Wipers: ${s.wiper.name.lowercase()}",
            "Open doors: ${s.openDoors.joinToString { it.label }.ifEmpty { "none" }}",
            "Route: ${session.navigator.route()}",
        ).joinToString("\n")
        s.speedKmh?.let { find<SeekBar>(R.id.speed_slider).progress = it.toInt() }
        s.gear?.let { find<RadioGroup>(R.id.gears).check(gearIds.getValue(it)) }
        find<View>(R.id.arrive).visibility = if (session.navigator.stop != null) View.VISIBLE else View.GONE
        showSwitches(s)
        showBanner()
        showTranscript()
        showSuggestions()
        rendering = false
    }

    private fun showSwitches(s: VehicleState) {
        find<Switch>(R.id.left_busy).isChecked = s.leftSideClear == false
        find<Switch>(R.id.raining).isChecked = s.raining == true
        find<Switch>(R.id.traffic_lane).isChecked = s.inTrafficLane == true
        find<Switch>(R.id.child_lock).isChecked = s.childLockOn == true
        find<Switch>(R.id.crash).isChecked = s.crashDetected
        find<Switch>(R.id.speed_failed).isChecked = s.speedKmh == null
    }

    private fun showBanner() {
        val check = session.lastCheck
        val seconds = session.assistant.countdownSeconds
        val (message, color) = when {
            seconds != null -> "SIMULATED EMERGENCY CALL IN $seconds s\nTap Cancel to stop it." to R.color.blocked
            check != null -> {
                val action = describe(check.action)
                when (val d = check.decision) {
                    Decision.Allow -> "ALLOWED: $action\nAll safety rules passed." to R.color.allowed
                    is Decision.AskFirst -> "ASK FIRST: $action\n${d.reasons.joinToString(" ") { it.text }}" to R.color.caution
                    is Decision.Wait -> "WAIT: $action\n${d.reason.text}" to R.color.caution
                    is Decision.Block -> "BLOCKED: $action\n${d.reason.text}" to R.color.blocked
                }
            }
            session.lastIntent != null -> "NO CAR ACTION\nThe last request didn't control the car." to R.color.neutral
            else -> "READY\nTry a button below, then change the speed and try again." to R.color.neutral
        }
        find<TextView>(R.id.banner).apply {
            // Setting the same text again would make a screen reader repeat it every second.
            if (text.toString() != message) text = message
            setBackgroundColor(getColor(color))
        }
    }

    private fun describe(a: CarAction) = when (a) {
        is CarAction.SetTemperature -> "set ${a.celsius} \u00B0C"
        is CarAction.SetWiper -> if (a.mode == WiperMode.OFF) "wipers off" else "wipers ${a.mode.name.lowercase()}"
        is CarAction.OpenDoor -> "open ${a.door.label}"
    }

    private fun showTranscript() {
        val lines = session.transcript
        if (lines.size == shownLines) return
        shownLines = lines.size
        val out = SpannableStringBuilder()
        for (line in lines) {
            val start = out.length
            out.append(
                when (line.speaker) {
                    Speaker.DRIVER -> "Driver: "
                    Speaker.ASSISTANT -> "Assistant: "
                    Speaker.SIMULATOR -> "Simulator: "
                }
            ).append(line.text)
            val color = when (line.speaker) {
                Speaker.DRIVER -> R.color.driver
                Speaker.ASSISTANT -> R.color.text
                Speaker.SIMULATOR -> R.color.text_quiet
            }
            out.setSpan(ForegroundColorSpan(getColor(color)), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.append("\n\n")
        }
        find<TextView>(R.id.transcript).text = out
        val scroll = find<ScrollView>(R.id.transcript_scroll)
        scroll.post { scroll.scrollTo(0, scroll.getChildAt(0).height) }
    }

    private fun showSuggestions() {
        val now = session.assistant.suggestions
        // Rebuilding every second would cancel a tap that is in progress.
        if (now == shownSuggestions) return
        shownSuggestions = now
        val row = find<LinearLayout>(R.id.suggestions)
        row.removeAllViews()
        for (s in now) row.addView(Button(this).apply {
            text = s.label
            setAllCaps(false)
            setOnClickListener { driverSays(s.phrase) }
        })
    }

    // --- Helpers -------------------------------------------------------------

    private fun onSwitch(id: Int, change: (Boolean) -> Unit) =
        find<Switch>(id).setOnCheckedChangeListener { _, on -> if (!rendering) { change(on); render() } }

    private inline fun <reified V : View> find(id: Int): V {
        val view: View = findViewById(id)
        return view as V
    }

    private companion object {
        const val REQUEST_SPEECH = 1
        const val MAX_HOLD_SEC = 15
    }
}
