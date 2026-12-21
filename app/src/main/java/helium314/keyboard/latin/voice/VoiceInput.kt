// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: built-in offline voice typing. Audio is processed on the device only and never stored or sent anywhere.
package helium314.keyboard.latin.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import java.util.concurrent.Executors
import kotlin.math.sqrt

private const val TAG = "VoiceInput"
private const val SAMPLE_RATE = 16000
private const val CHUNK = 512 // samples per VAD window

/** Holds the loaded model; loading takes a moment, so it is kept while the keyboard process lives. */
object VoiceEngine {
    @Volatile private var recognizer: OfflineRecognizer? = null

    @Synchronized
    fun recognizer(context: Context): OfflineRecognizer {
        recognizer?.let { return it }
        val config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = VoiceModel.modelFile(context).absolutePath),
                tokens = VoiceModel.tokensFile(context).absolutePath,
                numThreads = 4,
            )
        )
        return OfflineRecognizer(null, config).also { recognizer = it }
    }

    fun newVad(context: Context) = Vad(null, VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig(
            model = VoiceModel.vadFile(context).absolutePath,
            threshold = 0.5f,
            minSilenceDuration = 0.6f, // a short pause ends a phrase, which is then typed right away
            minSpeechDuration = 0.25f,
            maxSpeechDuration = 25f,
        ),
        sampleRate = SAMPLE_RATE,
    ))

    @Synchronized
    fun release() {
        recognizer?.release()
        recognizer = null
    }

    fun transcribe(context: Context, samples: FloatArray): String {
        val rec = recognizer(context)
        val stream = rec.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            rec.decode(stream)
            return rec.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }
}

/** Shows the listening panel over the keys and types what was said. */
class VoiceInput(private val ime: LatinIME) {
    private val main = Handler(Looper.getMainLooper())
    private val decoder = Executors.newSingleThreadExecutor()
    private var panel: VoicePanel? = null
    @Volatile private var recording = false
    @Volatile private var cancelled = false
    private var thread: Thread? = null

    val isActive get() = panel != null

    fun start() {
        if (isActive) { stop(); return }
        if (ContextCompat.checkSelfPermission(ime, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            || !VoiceModel.isReady(ime)) {
            ime.startActivity(Intent(ime, VoiceSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val wrapper = ime.window?.window?.decorView?.findViewById<ViewGroup>(R.id.keyboard_view_wrapper) ?: return
        val p = VoicePanel(ime, onStop = { stop() }, onCancel = { cancel() })
        wrapper.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel = p
        p.setStatus(ime.getString(R.string.boltboard_voice_listening))
        ime.voiceFinishComposing() // commit any half-typed word
        startRecording()
    }

    /** Stop listening but still type what was already said. */
    fun stop() {
        if (!recording) return
        recording = false
        panel?.setStatus(ime.getString(R.string.boltboard_voice_processing))
    }

    /** Stop and discard (keyboard hidden or back pressed). */
    fun cancel() {
        cancelled = true
        recording = false
        removePanel()
    }

    private fun removePanel() {
        panel?.let { (it.parent as? ViewGroup)?.removeView(it) }
        panel = null
    }

    @SuppressLint("MissingPermission")
    private fun startRecording() {
        cancelled = false
        recording = true
        thread = Thread {
            var record: AudioRecord? = null
            var vad: Vad? = null
            try {
                // load the model in the background while we already listen
                decoder.execute { runCatching { VoiceEngine.recognizer(ime) }.onFailure { Log.e(TAG, "model load failed", it) } }
                vad = VoiceEngine.newVad(ime)
                val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE * 2 * 2))
                if (record.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Microphone unavailable")
                record.startRecording()
                val shorts = ShortArray(CHUNK)
                val floats = FloatArray(CHUNK)
                val startTime = System.currentTimeMillis()
                var lastSpeech = 0L
                var heardSpeech = false
                while (recording) {
                    val n = record.read(shorts, 0, CHUNK)
                    if (n <= 0) continue
                    var sum = 0.0
                    for (i in 0 until n) {
                        floats[i] = shorts[i] / 32768f
                        sum += floats[i] * floats[i]
                    }
                    val level = sqrt(sum / n).toFloat()
                    main.post { panel?.setLevel(level) }
                    vad.acceptWaveform(if (n == CHUNK) floats else floats.copyOf(n))
                    val now = System.currentTimeMillis()
                    if (vad.isSpeechDetected()) { lastSpeech = now; heardSpeech = true }
                    while (!vad.empty()) {
                        val segment = vad.front().samples
                        vad.pop()
                        decodeAndType(segment)
                    }
                    // stop automatically: 2.5 s quiet after talking, 8 s with no talking at all, or 2 minutes total
                    if ((heardSpeech && now - lastSpeech > 2500) || (!heardSpeech && now - startTime > 8000)
                        || now - startTime > 120_000) {
                        recording = false
                        main.post { panel?.setStatus(ime.getString(R.string.boltboard_voice_processing)) }
                    }
                }
                record.stop()
                if (!cancelled) {
                    vad.flush()
                    while (!vad.empty()) {
                        decodeAndType(vad.front().samples)
                        vad.pop()
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "voice input failed", e)
                main.post { panel?.setStatus(ime.getString(R.string.boltboard_voice_error, e.message ?: "")) }
                Thread.sleep(1500)
            } finally {
                record?.release()
                vad?.release()
                // close the panel after all queued phrases are typed
                decoder.execute { main.post { removePanel() } }
            }
        }.apply { name = "boltboard-voice"; start() }
    }

    private fun decodeAndType(samples: FloatArray) {
        decoder.execute {
            if (cancelled) return@execute
            val text = try { VoiceEngine.transcribe(ime, samples) } catch (e: Throwable) {
                Log.e(TAG, "transcription failed", e); ""
            }
            if (text.isEmpty()) return@execute
            main.post {
                if (cancelled || panel == null) return@post
                val before = ime.voiceCodePointBeforeCursor()
                val needsSpace = before != Constants.NOT_A_CODE && !Character.isWhitespace(before)
                ime.onTextInput(if (needsSpace) " $text" else text)
            }
        }
    }
}

/** The panel shown over the keys while listening. Plain views, because the keyboard window doesn't use Compose. */
@SuppressLint("ViewConstructor")
private class VoicePanel(context: Context, onStop: () -> Unit, onCancel: () -> Unit) : FrameLayout(context) {
    private val status: TextView
    private val mic: ImageView
    private val colors = Settings.getValues().mColors

    init {
        isClickable = true // swallow touches so the keys below aren't pressed
        colors.setBackground(this, ColorType.MAIN_BACKGROUND)
        val dp = resources.displayMetrics.density
        val textColor = colors.get(ColorType.KEY_TEXT)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        status = TextView(context).apply {
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
        }
        mic = ImageView(context).apply {
            setImageResource(R.drawable.sym_keyboard_voice_rounded)
            setColorFilter(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(this@VoicePanel.colors.get(ColorType.ACTION_KEY_BACKGROUND))
            }
            val pad = (22 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            contentDescription = context.getString(R.string.boltboard_voice_tap_to_stop)
            setOnClickListener { onStop() }
        }
        val hint = TextView(context).apply {
            text = context.getString(R.string.boltboard_voice_tap_to_stop)
            setTextColor(textColor)
            alpha = 0.6f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = (20 * dp).toInt() })
        column.addView(mic, LinearLayout.LayoutParams((84 * dp).toInt(), (84 * dp).toInt()))
        column.addView(hint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = (16 * dp).toInt() })
        addView(column, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        val keyboardButton = TextView(context).apply {
            text = context.getString(R.string.boltboard_voice_keyboard)
            setTextColor(textColor)
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            val pad = (12 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onCancel() }
        }
        addView(keyboardButton, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
    }

    fun setStatus(text: String) { status.text = text }

    fun setLevel(rms: Float) {
        // gently pulse the mic with the voice level
        val s = 1f + (rms * 6f).coerceIn(0f, 0.35f)
        mic.animate().scaleX(s).scaleY(s).setDuration(80).start()
    }
}
