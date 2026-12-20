package app.booky

import android.media.*
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.widget.TextView
import android.util.Log
import kotlinx.coroutines.*

/** Preview owns its audio independently of the paused book and its saved position. */
internal class VoicePreview(private val sheet: Settings) {
    private val r = sheet.r
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { if (it < 0) stop() }.build()
    private var active: TextView? = null
    private var player: MediaPlayer? = null
    private var job: Job? = null
    private var google = false
    private var reset: () -> Unit = {}
    companion object { const val SAMPLE = "Suddenly, a White Rabbit with pink eyes ran close by her. “Oh dear! Oh dear! I shall be late!”" }

    init {
        sheet.setOnDismissListener { stop(); scope.cancel() }
    }

    fun stop() {
        if (active == null) return
        active = null
        job?.cancel()
        job = null
        player?.release()
        player = null
        if (google) r.google.stop()
        r.sound.abandonAudioFocusRequest(focus)
        r.preview = null
        reset()
    }

    fun kokoro(index: Int, selected: Boolean, select: Runnable) {
        row(Neural.NAMES[index].substringBefore(" ·"), VoiceCatalog.style(index), selected, false, select) { progress ->
            val file = withContext(Dispatchers.IO) {
                Neural.shared.render(r.applicationContext, "preview", SAMPLE, index)
            }
            val p = MediaPlayer()
            player = p
            p.setDataSource(file.path)
            p.setOnCompletionListener { Log.i("BookyPreview", "Kokoro $index complete"); stop() }
            p.setOnErrorListener { _, _, _ -> stop(); r.message("Couldn’t play sample."); true }
            p.prepare()
            p.playbackParams = p.playbackParams.setSpeed(r.prefs.getFloat("listenSpeed", 1f))
            p.start()
            progress("Playing")
        }
    }

    fun row(name: String, description: String, selected: Boolean, verify: Boolean, select: Runnable,
            play: suspend ((String) -> Unit) -> Unit) {
        val ui = sheet.ui
        val line = sheet.row()
        line.setPadding(0, r.dp(3), 0, r.dp(3))
        val title = name + if (selected) "  ✓" else ""
        val label = ui.text(title, 16, if (selected) ui.primary() else r.ink, Style.medium)
        val caption = SpannableString("$title\n$description").apply {
            setSpan(RelativeSizeSpan(0.85f), title.length + 1, length, 0)
            setSpan(ForegroundColorSpan(ui.muted), title.length + 1, length, 0)
        }
        label.text = caption
        label.gravity = Gravity.CENTER_VERTICAL
        label.minHeight = r.dp(48)
        label.setPadding(r.dp(10), r.dp(6), r.dp(6), r.dp(6))
        line.addView(label, sheet.weight())
        var tested = !verify
        lateinit var button: TextView
        fun toggle() {
            val same = active === button
            stop()
            if (same) return
            if (r.running) r.pause()
            if (r.sound.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                r.message("Audio is busy.")
                return
            }
            r.preview = this
            google = verify
            active = button
            button.text = "Stop"
            button.contentDescription = "Stop preview of $name"
            button.setCompoundDrawables(null, null, null, null)
            label.text = "$title\nPreparing…"
            reset = {
                label.text = caption
                button.text = "Preview"
                button.contentDescription = "Preview $name"
                button.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    ui.symbol("play", ui.primary(), 20), null, null, null)
            }
            job = scope.launch {
                try {
                    play { label.text = "$title\n$it" }
                    if (verify) {
                        tested = true
                        stop()
                        label.text = "$title\n" + if (selected) "Ready" else "Tap to use"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (e !is Exception && e !is LinkageError) throw e
                    ensureActive()
                    tested = !verify
                    stop()
                    label.text = "$title\n" + (if (e is VoiceUnavailable) e.message else "Preview failed. Retry.")
                    Log.w("BookyPreview", e.javaClass.simpleName)
                }
            }
        }
        button = ui.pill("Preview", "play", false, ::toggle)
        button.contentDescription = "Preview $name"
        line.addView(button)
        ui.action(label, if (selected) ui.tint() else 0, 20) {
            if (tested) {
                stop()
                select.run()
            } else if (active !== button) toggle()
        }
    }
}
