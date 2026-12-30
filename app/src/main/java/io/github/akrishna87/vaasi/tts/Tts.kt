package io.github.akrishna87.vaasi.tts

import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Speech made by the voice: mono samples in [-1, 1]. */
class Speech(val samples: FloatArray, val sampleRate: Int)

/**
 * The Kokoro voice, running on the phone through sherpa-onnx. One model is kept loaded;
 * calls take turns, since reading, previews and saving to a file all share it.
 */
object Tts {
    private const val TAG = "VaasiTts"

    private val lock = Mutex()
    private var engine: OfflineTts? = null
    private var loadedPack: String? = null
    private var loadedThreads = 0

    /** The usual guess at how many threads to run the voice on. */
    fun defaultThreads() = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)

    /**
     * How many threads the voice runs on: what [ThreadTuner] found fastest on this phone, once
     * it has. A change reloads the model before the next sentence.
     */
    @Volatile var threads: Int = defaultThreads()

    private val _loading = MutableStateFlow(false)
    /** True while a voice model is being loaded into memory (a few seconds). */
    val loading: StateFlow<Boolean> = _loading

    suspend fun speak(dir: File, pack: VoicePack, voice: Voice, text: String, speed: Float): Speech =
        lock.withLock {
            withContext(Dispatchers.Default) {
                val tts = load(dir, pack)
                val config = GenerationConfig(
                    sid = voice.sid,
                    speed = speed,
                    silenceScale = 0.2f,
                    extra = voice.espeakLanguage?.let { mapOf("lang" to it) },
                )
                val audio = tts.generateWithConfig(text, config)
                Speech(audio.samples, audio.sampleRate)
            }
        }

    /** Loads the model ahead of time, so pressing play doesn't wait for it. */
    suspend fun warmUp(dir: File, pack: VoicePack) {
        lock.withLock { withContext(Dispatchers.Default) { load(dir, pack) } }
    }

    /** Frees [pack]'s memory if it's loaded, once any speech being made with it is done. */
    suspend fun unload(pack: VoicePack) {
        lock.withLock {
            if (loadedPack == pack.id) {
                engine?.release()
                engine = null
                loadedPack = null
            }
        }
    }

    private fun load(dir: File, pack: VoicePack): OfflineTts {
        val threads = threads
        engine?.let { if (loadedPack == pack.id && loadedThreads == threads) return it }
        engine?.release()
        engine = null
        _loading.value = true
        try {
            val model = VoicePacks.modelFile(dir) ?: error("The ${pack.title} voices aren't installed")
            val kokoro = OfflineTtsKokoroModelConfig(
                model = model.path,
                voices = File(dir, "voices.bin").path,
                tokens = File(dir, "tokens.txt").path,
                dataDir = File(dir, "espeak-ng-data").path,
                lexicon = pack.lexicon?.let { File(dir, it).path } ?: "",
            )
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(kokoro = kokoro, numThreads = threads, debug = false, provider = "cpu"),
            )
            val started = System.currentTimeMillis()
            val tts = OfflineTts(assetManager = null, config = config)
            Log.i(TAG, "Loaded ${pack.id} in ${System.currentTimeMillis() - started} ms with $threads threads")
            engine = tts
            loadedPack = pack.id
            loadedThreads = threads
            return tts
        } finally {
            _loading.value = false
        }
    }
}
