package app.booky

import android.media.AudioAttributes
import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.texttospeech.*
import java.util.Locale
import kotlinx.coroutines.*

internal class VoiceUnavailable(message: String) : Exception(message)

internal class GoogleVoices(private val reader: Reader) {
    companion object { const val ID = VoiceCatalog.GOOGLE }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val service = lazy {
        SpeechSynthesis.getClient(
            SpeechSynthesizerOptions.builder(Locale.US).setVoiceFallbackEnabled(false).build()
        )
    }
    private val client by service
    private var job: Job? = null
    private var selected: VoiceInfo? = null

    private fun label(v: VoiceInfo) = v.name.substringAfterLast("-").lowercase(Locale.US)
    private fun key(v: VoiceInfo) = v.locale.toLanguageTag() + "/" + v.name
    fun britishSelected() = reader.ai.isEmpty() && reader.narrator == ID &&
        reader.prefs.getString("googleVoice", "")!!.lowercase(Locale.US).endsWith("en-gb-x-star16")

    private fun runTask(task: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkageError) {
                Log.w("BookyGoogle", e.javaClass.simpleName)
                if (reader.running) reader.pause() else reader.refresh()
                reader.message("Google AI is incompatible with this build. Choose Kokoro instead.")
            } catch (e: Exception) {
                Log.w("BookyGoogle", e.javaClass.simpleName)
                val message = if (e is VoiceUnavailable) e.message!! else "Google AI voice unavailable. Try another voice."
                if (reader.running) reader.pause() else reader.refresh()
                reader.message(message)
            }
        }
    }

    private suspend fun voices(): List<VoiceInfo> {
        val us = client.getSupportedVoices(Locale.US)
        val uk = client.getSupportedVoices(Locale.UK)
        return (us + uk).distinctBy { key(it) }.sortedBy { if (label(it) == "star16") 0 else 1 }
    }

    fun addBritish(sheet: Settings, preview: VoicePreview, compare: Boolean) {
        var verified: VoiceInfo? = null
        preview.row(if (compare) "Google · British" else "Google", VoiceCatalog.style(ID), britishSelected(), true, Runnable {
            val v = verified ?: return@Runnable
            sheet.dismiss()
            reader.stopForVoiceChange()
            selected = v
            reader.prefs.edit().putString("googleVoice", key(v))
                .putString("googleLabel", "British").apply()
            Narration.selectLocal(reader, ID)
            if (compare) {
                reader.offset = 0
                reader.listening.clear()
                reader.pos = 0
                reader.start(null)
            }
        }) { progress ->
            val v = client.getSupportedVoices(Locale.UK).firstOrNull {
                label(it) == "star16" && it.locale.country == "GB"
            } ?: throw VoiceUnavailable("Unavailable here. Try Emma.")
            synthesize(v, VoicePreview.SAMPLE, progress)
            verified = v
        }
    }

    fun compare() {
        val sheet = Settings(reader, "Google voice")
        sheet.label("Preview, then tap Google to play Alice from the start.")
        addBritish(sheet, VoicePreview(sheet), true)
        sheet.show()
    }

    fun speak(id: Int, text: String, base: Int) {
        reader.status.text = "Preparing Google AI…"
        runTask {
            val voice = selected ?: voices().firstOrNull { key(it) == reader.prefs.getString("googleVoice", "") }
            if (voice == null) {
                reader.fail("Choose an available Google AI voice.")
                return@runTask
            }
            selected = voice
            synthesize(voice, text, { reader.status.text = it }, id, base)
            if (id == reader.token) reader.next()
        }
    }

    private suspend fun synthesize(voice: VoiceInfo, text: String, progress: (String) -> Unit,
                                   id: Int? = null, base: Int = 0) {
        val state = client.checkStatus(voice)
        Log.i("BookyGoogle", "${label(voice)} status=${state.status} reason=${state.unavailableReason}")
        when (state.status) {
            FeatureStatus.AVAILABLE -> Unit
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                progress("Downloading voice…")
                client.download(voice).collect {
                    when (it) {
                        is DownloadStatus.DownloadProgress ->
                            progress("Downloading · ${it.totalBytesDownloaded / 1048576} MB")
                        is DownloadStatus.DownloadFailed -> throw it.e
                        else -> Unit
                    }
                }
                check(client.checkStatus(voice).status == FeatureStatus.AVAILABLE)
            }
            else -> throw VoiceUnavailable("Unavailable on this device.")
        }
        repeat(2) { attempt ->
            val request = SpeechSynthesizerRequest(
                // Alpha2 omits the synthetic Kotlin constructor for the default queue mode.
                queueMode = SpeechSynthesizerRequest.QueueMode.QUEUE_FLUSH,
                input = SpeechSynthesizerRequest.Input.Text(text, voice),
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            var done = false
            var ranges = 0
            var bytes = 0
            var missing = false
            client.synthesize(request).collect { event ->
                if (id != null && id != reader.token) throw CancellationException()
                when (event) {
                    is SpeechSynthesizerResponse.RangeStart -> {
                        if (id != null && event.start >= 0 && event.end in (event.start + 1)..text.length) {
                            reader.offset = base + event.start
                            reader.rangeEnd = base + event.end
                            reader.track(reader.offset)
                            ranges++
                        }
                    }
                    is SpeechSynthesizerResponse.AudioAvailable -> bytes += event.audio.size
                    is SpeechSynthesizerResponse.StatusUpdate -> when (event.status) {
                        SpeechSynthesizerResponse.Status.START -> if (id == null) progress("Playing") else reader.refresh()
                        SpeechSynthesizerResponse.Status.DONE -> done = true
                        else -> Unit
                    }
                    is SpeechSynthesizerResponse.Error -> {
                        Log.w("BookyGoogle", "Speech error ${event.errorCode}")
                        if (event.errorCode == android.speech.tts.TextToSpeech.ERROR_NOT_INSTALLED_YET)
                            missing = true
                        else error("Playback failed")
                    }
                }
            }
            Log.i("BookyGoogle", "done=$done ranges=$ranges audioBytes=$bytes")
            if (done && !missing) return
            if (!missing || bytes > 0 || ranges > 0) throw VoiceUnavailable("Playback stopped. Try again.")
            if (attempt == 0) {
                progress("Checking installation…")
                delay(1200)
            }
        }
        throw VoiceUnavailable("Voice missing. Open Voice and try Emma or Google British.")
    }

    fun stop() {
        job?.cancel()
        job = null
        if (service.isInitialized()) client.stop()
    }

    fun close() {
        scope.cancel()
        if (service.isInitialized()) client.close()
    }
}
