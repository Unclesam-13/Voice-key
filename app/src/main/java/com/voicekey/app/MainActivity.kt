package com.voicekey.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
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
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 打开即录音。
 *  音量下键：结束本段录音 → 上传识别 → 按设置里的"处理操作"处理 → 显示结果
 *  音量上键：开始新一段录音
 */
class MainActivity : Activity() {

    private class Card(val source: TextView, val result: TextView)

    private lateinit var prefs: Prefs
    private lateinit var statusView: TextView
    private lateinit var timerView: TextView
    private lateinit var presetView: TextView
    private lateinit var listView: LinearLayout

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var recordStart = 0L
    private var pending = 0
    private var tone: ToneGenerator? = null

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (recorder == null) return
            val s = (SystemClock.elapsedRealtime() - recordStart) / 1000
            timerView.text = String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (e: Exception) { null }
        buildUi()
        updateStatus()
        if (savedInstanceState == null && prefs.autoStart) startWhenAllowed()
    }

    override fun onResume() {
        super.onResume()
        presetView.text = "当前操作：${prefs.activePreset().name}"
        updateStatus()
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
        tone?.release()
    }

    // ---------------- 音量键 ----------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (code == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    if (recorder != null) stopAndProcess()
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
            statusView.text = "需要麦克风权限才能录音"
        }
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()

    private fun startRecording() {
        if (recorder != null) return
        if (prefs.apiKey.isBlank()) {
            statusView.text = "请先点「设置」填写 OpenAI API Key"
            statusView.setTextColor(Color.parseColor("#C62828"))
            return
        }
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
            statusView.text = "无法录音：${e.message}"
            return
        }
        recorder = r
        currentFile = file
        recordStart = SystemClock.elapsedRealtime()
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        vibrate(60)
        handler.post(tick)
        updateStatus()
    }

    private fun stopAndProcess() {
        val r = recorder ?: return
        val file = currentFile
        recorder = null
        currentFile = null
        handler.removeCallbacks(tick)
        val ok = try { r.stop(); true } catch (e: Exception) { false } finally { r.release() }
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200)
        vibrate(200)
        updateStatus()

        if (!ok || file == null || file.length() < 1500) {
            file?.delete()
            toast("录音太短，已忽略")
            return
        }

        val preset = prefs.activePreset()
        val card = addCard(preset.name)
        pending++
        updateStatus()

        Thread {
            val result = runCatching {
                val text = OpenAiClient.transcribe(prefs, file)
                if (text.isBlank()) {
                    "" to "（没有识别到内容）"
                } else if (preset.prompt.isBlank()) {
                    "" to text
                } else {
                    runOnUiThread { card.source.text = "原文：$text"; card.result.text = "处理中…" }
                    text to OpenAiClient.chat(prefs, preset.prompt, text)
                }
            }
            file.delete()
            runOnUiThread {
                pending--
                result.onSuccess { (source, out) ->
                    card.source.text = if (source.isBlank()) "" else "原文：$source"
                    card.source.visibility = if (source.isBlank()) View.GONE else View.VISIBLE
                    card.result.text = out
                    if (prefs.autoCopy) copy(out, quiet = true)
                }.onFailure {
                    card.source.text = "出错了"
                    card.result.text = it.message ?: it.toString()
                    card.result.setTextColor(Color.parseColor("#C62828"))
                }
                updateStatus()
            }
        }.start()
    }

    // ---------------- 界面 ----------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), 0)
        }
        statusView = TextView(this).apply {
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        timerView = TextView(this).apply {
            textSize = 40f
            gravity = Gravity.CENTER
            text = "00:00"
        }
        presetView = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        val hint = TextView(this).apply {
            text = "音量下键：结束并识别　·　音量上键：继续录音"
            textSize = 13f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        fun btn(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
            buttons.addView(this, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        btn("继续录") { if (recorder == null) startWhenAllowed() }
        btn("停止") { stopAndProcess() }
        btn("清空") { listView.removeAllViews() }
        btn("设置") { startActivity(Intent(this, SettingsActivity::class.java)) }

        listView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(listView) }

        root.addView(statusView)
        root.addView(timerView)
        root.addView(presetView)
        root.addView(hint)
        root.addView(buttons)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun updateStatus() {
        val recording = recorder != null
        val base = if (recording) "● 正在录音" else "■ 已停止（按音量上键继续）"
        statusView.text = if (pending > 0) "$base\n处理中 $pending 段…" else base
        statusView.setTextColor(if (recording) Color.parseColor("#D32F2F") else Color.DKGRAY)
        if (!recording) timerView.text = "00:00"
    }

    private fun addCard(presetName: String): Card {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            setBackgroundColor(Color.parseColor("#F1F3F4"))
        }
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val title = TextView(this).apply {
            text = "$time · $presetName（点击复制）"
            textSize = 12f
            setTextColor(Color.GRAY)
        }
        val source = TextView(this).apply {
            text = "识别中…"
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(0, dp(4), 0, dp(4))
        }
        val result = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.BLACK)
        }
        box.addView(title)
        box.addView(source)
        box.addView(result)
        box.setOnClickListener { copy(result.text.toString()) }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
        listView.addView(box, 0, lp) // 最新的在最上面
        return Card(source, result)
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
