package com.voicekey.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.io.File
import java.util.Locale

/** 朗读：系统语音（免费、离线）或 OpenAI 语音（更自然）。onChange 在朗读开始/结束时回调（主线程）。 */
class Speaker(private val ctx: Context, private val prefs: Prefs, private val onChange: () -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var player: MediaPlayer? = null
    private var generation = 0
    private var currentId: String? = null

    var speaking = false
        private set

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    main.post { if (utteranceId == currentId) setSpeaking(false) }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    main.post { if (utteranceId == currentId) setSpeaking(false) }
                }
            })
        }
    }

    private fun setSpeaking(v: Boolean) {
        if (speaking != v) {
            speaking = v
            onChange()
        }
    }

    fun speak(text: String) {
        stop()
        val clean = text.trim()
        if (clean.isEmpty()) return
        setSpeaking(true)
        if (prefs.ttsEngine == "openai" && prefs.apiKey.isNotBlank()) speakOpenAi(clean) else speakSystem(clean)
    }

    private fun speakSystem(text: String) {
        val t = tts
        if (t == null || !ttsReady) {
            setSpeaking(false)
            Toast.makeText(ctx, "系统朗读引擎不可用，可在设置里改用 OpenAI 语音", Toast.LENGTH_LONG).show()
            return
        }
        val chinese = text.any { it.code in 0x4E00..0x9FFF }
        t.setLanguage(if (chinese) Locale.SIMPLIFIED_CHINESE else Locale.US)
        t.setSpeechRate(prefs.ttsRate)
        val id = "vk${System.nanoTime()}"
        currentId = id
        t.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun speakOpenAi(text: String) {
        val gen = generation
        Thread {
            val f = File(ctx.cacheDir, "tts_${System.nanoTime()}.mp3")
            val r = runCatching { OpenAiClient.speech(prefs, text, f) }
            main.post {
                if (gen != generation) {
                    f.delete()
                    return@post
                }
                r.onSuccess { play(f) }.onFailure {
                    f.delete()
                    Toast.makeText(ctx, "OpenAI 朗读失败，改用系统语音：${it.message}", Toast.LENGTH_LONG).show()
                    speakSystem(text)
                }
            }
        }.start()
    }

    private fun play(f: File) {
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener {
                releasePlayer(it)
                f.delete()
                setSpeaking(false)
            }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            releasePlayer(mp)
            f.delete()
            setSpeaking(false)
        }
    }

    private fun releasePlayer(mp: MediaPlayer) {
        if (player === mp) player = null
        runCatching { mp.release() }
    }

    fun stop() {
        generation++
        currentId = null
        tts?.stop()
        player?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        player = null
        setSpeaking(false)
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
