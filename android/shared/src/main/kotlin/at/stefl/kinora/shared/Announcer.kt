package at.stefl.kinora.shared

import android.content.Context
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import at.stefl.kinora.core.Cue
import at.stefl.kinora.core.Step
import at.stefl.kinora.core.StepKind
import at.stefl.kinora.core.Target
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Says what happens in a workout, by vibration, by voice or both. */
class Announcer(private val context: Context, private val buzz: Boolean, voice: Boolean) {
    private val resources: Resources = context.resources
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    // Music gets quieter while the voice speaks, and comes back.
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()
    @Volatile private var ready = false
    /** What was to be said before the voice was there: the first step, as a rule. */
    private var waiting: String? = null
    private val speaking = AtomicInteger()
    private val speech: TextToSpeech? = if (voice) TextToSpeech(context, ::prepared) else null

    init {
        speech?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit

                override fun onDone(id: String) = quiet()

                @Deprecated("Replaced by the one with a code, but abstract")
                override fun onError(id: String) = quiet()

                override fun onError(id: String, code: Int) = quiet()
            }
        )
    }

    // On the main thread, like everything here but the listener.
    private fun prepared(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        // The texts are English. A German voice would read them as if they were German.
        if (ready && Locale.getDefault().language != Locale.ENGLISH.language)
            speech?.language = Locale.ENGLISH
        waiting?.let(::say)
        waiting = null
    }

    private fun quiet() {
        if (speaking.decrementAndGet() <= 0) audio.abandonAudioFocusRequest(focus)
    }

    /** Runs as long as the recording. */
    suspend fun follow(recorder: Recorder): Unit = coroutineScope {
        launch {
            recorder.live
                .map { it.split }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { split ->
                    vibrate(0, 250, 150, 250)
                    say(
                        resources.getString(
                            R.string.say_split,
                            split.number,
                            spoken((split.timeMs / 1000).toInt()),
                        )
                    )
                }
        }
        if (recorder.live.value.plan != null)
            launch {
                while (true) {
                    recorder.tick().forEach(::announce)
                    delay(1000)
                }
            }
    }

    private fun announce(cue: Cue) {
        when (cue) {
            is Cue.Begins -> {
                if (cue.placed.step.kind == StepKind.REST) vibrate(0, 200, 150, 200)
                else vibrate(0, 700)
                say(
                    resources.getString(
                        R.string.say_step,
                        resources.nameOf(cue.placed),
                        spoken(cue.placed.step),
                    )
                )
            }
            Cue.Soon -> {
                vibrate(0, 70, 120, 70, 120, 70)
                say(resources.getString(R.string.say_soon))
            }
            is Cue.Beside -> {
                // Quick beats push, one long one holds back.
                if (cue.low) vibrate(0, 120, 90, 120, 90, 120, 90, 120) else vibrate(0, 1000)
                val value =
                    if (cue.target is Target.Speed) {
                        if ((cue.target as Target.Speed).asPace)
                            spoken((1000 / cue.value).roundToInt())
                        else resources.getString(R.string.say_kmh, spoken(cue.value * 3.6, 1))
                    } else resources.getString(R.string.say_heart, cue.value.roundToInt())
                say(
                    resources.getString(
                        if (cue.low) R.string.say_faster else R.string.say_slower,
                        value,
                    )
                )
            }
            Cue.Back -> {
                vibrate(0, 120)
                say(resources.getString(R.string.say_back))
            }
            Cue.Done -> {
                vibrate(0, 500, 200, 150, 150, 500)
                say(resources.getString(R.string.say_done))
            }
        }
    }

    /** With a point, whatever the language of the system writes. */
    private fun spoken(value: Double, digits: Int) =
        String.format(Locale.ENGLISH, "%.${digits}f", value)

    /** 4 minutes 40. */
    private fun spoken(seconds: Int): String {
        val minutes = seconds / 60
        val whole = resources.getQuantityString(R.plurals.say_minutes, minutes, minutes)
        return if (seconds % 60 == 0) whole else "$whole ${seconds % 60}"
    }

    private fun spoken(step: Step): String {
        val metres = step.metres
        val time = step.timeMs
        val amount =
            when {
                metres != null && metres < 1000 ->
                    resources.getString(R.string.say_metres, "${metres.roundToInt()}")
                metres != null ->
                    resources.getString(
                        R.string.say_kilometres,
                        spoken(metres / 1000, 2).trimEnd('0').trimEnd('.'),
                    )
                time != null && time < 60_000 ->
                    resources.getString(R.string.say_seconds, "${time / 1000}")
                time != null -> spoken((time / 1000).toInt())
                else -> resources.getString(R.string.say_open)
            }
        val target =
            when (val target = step.target) {
                null -> null
                is Target.Speed ->
                    if (target.asPace)
                        resources.getString(
                            R.string.say_pace,
                            spoken((1000 / target.high).roundToInt()),
                            spoken((1000 / target.low).roundToInt()),
                        )
                    else resources.target(target)
                else -> resources.target(target)
            }
        return listOfNotNull(amount, target).joinToString(", ")
    }

    private fun vibrate(vararg pattern: Long) {
        if (buzz)
            context
                .getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    private fun say(text: String) {
        if (speech == null) return
        if (!ready) {
            waiting = text
            return
        }
        speech.setAudioAttributes(attributes)
        audio.requestAudioFocus(focus)
        speaking.incrementAndGet()
        if (speech.speak(text, TextToSpeech.QUEUE_ADD, null, text) != TextToSpeech.SUCCESS) quiet()
    }

    fun close() {
        speech?.shutdown()
        audio.abandonAudioFocusRequest(focus)
    }
}
