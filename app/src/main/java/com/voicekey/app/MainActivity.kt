package com.voicekey.app

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

/**
 * 打开即录音。
 *  音量下键：结束本段录音 → 识别 → 按"当前操作"处理 →（可选）自动朗读；正在朗读时按下则停止朗读
 *  音量上键：开始新一段录音
 *  轻点光球：开始 / 结束
 */
class MainActivity : Activity() {

    private class Card(
        val source: TextView,
        val result: TextView,
        val actions: LinearLayout,
        val pulse: ObjectAnimator,
    )

    private lateinit var prefs: Prefs
    private lateinit var speaker: Speaker
    private lateinit var bg: FlowBackgroundView
    private lateinit var orb: OrbView
    private lateinit var statusView: TextView
    private lateinit var timerView: TextView
    private lateinit var chipsRow: LinearLayout
    private lateinit var listView: LinearLayout
    private lateinit var emptyView: TextView

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var recordStart = 0L
    private var pending = 0
    private var tone: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            val amp = try { r.maxAmplitude } catch (e: Exception) { 0 }
            val lvl = (sqrt(amp / 32767f) * 1.4f).coerceIn(0f, 1f)
            orb.level = lvl
            bg.energy = lvl
            val s = (SystemClock.elapsedRealtime() - recordStart) / 1000
            timerView.text = String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
            handler.postDelayed(this, 60)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 60) } catch (e: Exception) { null }
        speaker = Speaker(this, prefs) { refreshState() }
        buildUi()
        refreshState()
        if (savedInstanceState == null && prefs.autoStart) startWhenAllowed()
    }

    override fun onResume() {
        super.onResume()
        rebuildChips()
        refreshState()
    }

    override fun onStop() {
        super.onStop()
        // 切到后台系统会切断麦克风，所以先把这一段结束并识别，避免丢内容
        if (recorder != null) stopAndProcess()
    }

    override fun onDestroy() {
        super.onDestroy()
        recorder?.let { runCatching { it.stop() }; it.release() }
        recorder = null
        speaker.shutdown()
        tone?.release()
    }

    // ---------------- 音量键 ----------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (code == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    when {
                        recorder != null -> stopAndProcess()
                        speaker.speaking -> speaker.stop()
                    }
                } else {
                    if (recorder == null) startWhenAllowed() else toast("已经在录音了")
                }
            }
            return true // 吃掉按键，不改变音量
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------- 录音 ----------------

    private fun startWhenAllowed() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        } else {
            startRecording()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            setStatus("需要麦克风权限才能录音")
        }
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

    private fun startRecording() {
        if (recorder != null) return
        if (prefs.apiKey.isBlank()) {
            setStatus("先去设置里填写 OpenAI API Key")
            return
        }
        speaker.stop() // 避免把朗读声录进去
        val file = File(cacheDir, "seg_${System.currentTimeMillis()}.m4a")
        val r = newRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(64000)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            setStatus("无法录音：${e.message}")
            return
        }
        recorder = r
        currentFile = file
        recordStart = SystemClock.elapsedRealtime()
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        vibrate(40)
        handler.post(tick)
        refreshState()
    }

    private fun stopAndProcess() {
        val r = recorder ?: return
        val file = currentFile
        recorder = null
        currentFile = null
        handler.removeCallbacks(tick)
        val ok = try { r.stop(); true } catch (e: Exception) { false } finally { r.release() }
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
        vibrate(160)

        if (!ok || file == null || file.length() < 1500) {
            file?.delete()
            toast("录音太短，已忽略")
            refreshState()
            return
        }

        val preset = prefs.activePreset()
        val card = addCard(preset)
        pending++
        refreshState()

        Thread {
            val result = runCatching {
                val text = OpenAiClient.transcribe(prefs, file)
                if (text.isBlank()) {
                    Triple("", "（没有识别到内容）", false)
                } else if (preset.prompt.isBlank()) {
                    Triple("", text, true)
                } else {
                    runOnUiThread {
                        card.source.text = text
                        card.source.visibility = View.VISIBLE
                        card.result.text = "AI 处理中…"
                    }
                    Triple(text, OpenAiClient.chat(prefs, preset.prompt, text), true)
                }
            }
            file.delete()
            runOnUiThread {
                pending--
                result.onSuccess { (source, out, real) ->
                    finishCard(card, source, out, error = false)
                    if (real && prefs.autoCopy) copy(out, quiet = true)
                    refreshState()
                    // 正在录下一段时不朗读，免得把声音录进去
                    if (real && prefs.autoSpeak && recorder == null) speaker.speak(out)
                }.onFailure {
                    finishCard(card, "出错了", it.message ?: it.toString(), error = true)
                    refreshState()
                }
            }
        }.start()
    }

    // ---------------- 界面 ----------------

    private fun buildUi() {
        val root = FrameLayout(this)
        bg = FlowBackgroundView(this)
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(14), px(20), 0)
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // 顶栏
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(label("VoiceKey", 24f, C.TEXT, medium = true).apply { letterSpacing = 0.02f })
        titles.addView(label("说出来，交给 AI", 12.5f, C.SUB))
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(pill("设置").apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        })
        col.addView(top)

        // 光球
        orb = OrbView(this).apply {
            isClickable = true
            setOnClickListener { if (recorder != null) stopAndProcess() else startWhenAllowed() }
        }
        col.addView(orb, LinearLayout.LayoutParams(-1, px(250)))

        timerView = label("00:00", 34f, C.TEXT).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
            letterSpacing = 0.08f
        }
        col.addView(timerView, LinearLayout.LayoutParams(-1, -2))
        statusView = label("", 14.5f, C.SUB).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(2), 0, px(2))
        }
        col.addView(statusView, LinearLayout.LayoutParams(-1, -2))
        col.addView(label("音量下 结束  ·  音量上 继续", 12f, C.DIM).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2))

        // 操作切换
        chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(14), 0, px(10))
        }
        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chipsRow)
        }
        col.addView(chipsScroll, LinearLayout.LayoutParams(-1, -2))

        // 记录标题
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4), px(4), 0, px(8))
        }
        head.addView(label("记录", 13f, C.SUB, medium = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(label("清空", 13f, C.SUB).apply {
            setPadding(px(12), px(4), px(4), px(4))
            setOnClickListener { clearCards() }
        })
        col.addView(head)

        // 结果列表
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        emptyView = label("说完按音量下键，结果会出现在这里", 13.5f, C.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(28), 0, px(28))
        }
        listBox.addView(emptyView, LinearLayout.LayoutParams(-1, -2))
        listBox.addView(listView, LinearLayout.LayoutParams(-1, -2))
        listBox.setPadding(0, 0, 0, px(24))
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(listBox)
        }
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)

        // 入场动画
        listOf<View>(top, orb, timerView, statusView, chipsScroll, head).forEachIndexed { i, v -> v.enter(i * 70L) }
    }

    private fun rebuildChips() {
        chipsRow.removeAllViews()
        val list = prefs.presets
        val active = prefs.activeIndex.coerceIn(0, list.size - 1)
        list.forEachIndexed { i, p ->
            val chip = pill("${p.icon}  ${p.name}", selected = i == active, sizeSp = 13.5f).apply {
                setOnClickListener {
                    prefs.activeIndex = i
                    rebuildChips()
                    vibrate(15)
                }
            }
            chipsRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        chipsRow.addView(pill("＋ 自定义", sizeSp = 13.5f).apply {
            setTextColor(C.SUB)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        })
    }

    private fun refreshState() {
        val recording = recorder != null
        val st = when {
            recording -> OrbView.State.RECORDING
            speaker.speaking -> OrbView.State.SPEAKING
            pending > 0 -> OrbView.State.PROCESSING
            else -> OrbView.State.IDLE
        }
        orb.state = st
        bg.setMood(st)
        if (!recording) {
            orb.level = 0f
            bg.energy = if (st == OrbView.State.SPEAKING) 0.35f else 0f
            timerView.text = "00:00"
        }
        timerView.animate().alpha(if (recording) 1f else 0.3f).setDuration(300).start()
        val main = when (st) {
            OrbView.State.RECORDING -> "正在聆听…"
            OrbView.State.SPEAKING -> "正在朗读 · 按音量下键停止"
            OrbView.State.PROCESSING -> "AI 正在处理…"
            OrbView.State.IDLE ->
                if (prefs.apiKey.isBlank()) "先去设置里填写 OpenAI API Key" else "轻点光球或按音量上键开始"
        }
        val extra = if (pending > 0 && st != OrbView.State.PROCESSING) "  ·  处理中 $pending 段" else ""
        setStatus(main + extra)
    }

    private fun setStatus(text: String) {
        if (statusView.text.toString() == text) return
        statusView.animate().cancel()
        statusView.animate().alpha(0f).setDuration(110).withEndAction {
            statusView.text = text
            statusView.animate().alpha(1f).setDuration(220).start()
        }.start()
    }

    private fun addCard(p: Preset): Card {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(C.GLASS, 22f, C.STROKE)
            setPadding(px(18), px(14), px(18), px(16))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(label("${p.icon}  ${p.name}", 12.5f, C.SUB, medium = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(label(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()), 12f, C.DIM))
        box.addView(head)

        val source = label("", 13.5f, C.SUB).apply {
            setPadding(0, px(8), 0, 0)
            setLineSpacing(0f, 1.2f)
            visibility = View.GONE
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        box.addView(source)

        val result = label("识别中…", 16.5f, C.TEXT).apply {
            setPadding(0, px(8), 0, 0)
            setLineSpacing(0f, 1.3f)
        }
        box.addView(result)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(12), 0, 0)
            visibility = View.GONE
        }
        actions.addView(pill("复制", sizeSp = 12.5f).apply {
            setOnClickListener { copy(result.text.toString()) }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        actions.addView(pill("朗读", sizeSp = 12.5f).apply {
            setOnClickListener {
                if (recorder == null) speaker.speak(result.text.toString()) else toast("录音中，先结束再朗读")
            }
        })
        box.addView(actions)

        val pulse = ObjectAnimator.ofFloat(result, "alpha", 1f, 0.3f).apply {
            duration = 750
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        listView.addView(box, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) })
        box.enter(0, 36f)
        emptyView.visibility = View.GONE
        return Card(source, result, actions, pulse)
    }

    private fun finishCard(card: Card, source: String, out: String, error: Boolean) {
        card.pulse.cancel()
        card.result.alpha = 1f
        card.source.text = source
        card.source.visibility = if (source.isBlank()) View.GONE else View.VISIBLE
        card.result.text = out
        if (error) {
            card.source.setTextColor(C.RED)
            card.result.setTextColor(C.RED)
            card.result.textSize = 14f
        } else {
            card.actions.visibility = View.VISIBLE
            card.actions.alpha = 0f
            card.actions.animate().alpha(1f).setDuration(300).start()
        }
    }

    private fun clearCards() {
        if (listView.childCount == 0) return
        listView.animate().alpha(0f).translationY(px(16).toFloat()).setDuration(220).withEndAction {
            listView.removeAllViews()
            listView.alpha = 1f
            listView.translationY = 0f
            emptyView.visibility = View.VISIBLE
            emptyView.enter()
        }.start()
    }

    // ---------------- 小工具 ----------------

    private fun copy(text: String, quiet: Boolean = false) {
        if (text.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("VoiceKey", text))
        if (!quiet || Build.VERSION.SDK_INT < 33) toast("已复制")
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    @Suppress("DEPRECATION")
    private fun vibrate(ms: Long) {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(ms)
        }
    }
}
