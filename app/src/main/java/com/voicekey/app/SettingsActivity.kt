package com.voicekey.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/** 设置页。离开页面时自动保存；语音操作的修改立即保存。 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var speaker: Speaker
    private lateinit var content: LinearLayout
    private lateinit var opsBox: LinearLayout

    private lateinit var autoSpeakSw: Switch
    private lateinit var sysPill: TextView
    private lateinit var aiPill: TextView
    private lateinit var voiceRow: LinearLayout
    private lateinit var voiceSpinner: Spinner
    private lateinit var rateRow: LinearLayout
    private lateinit var rateLabel: TextView
    private lateinit var rateBar: SeekBar
    private var engine = "system"

    private lateinit var keyEt: EditText
    private lateinit var urlEt: EditText
    private lateinit var sttEt: EditText
    private lateinit var langEt: EditText
    private lateinit var sttPromptEt: EditText
    private lateinit var chatEt: EditText
    private lateinit var ttsModelEt: EditText
    private lateinit var autoStartSw: Switch
    private lateinit var autoCopySw: Switch

    private var sectionCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        speaker = Speaker(this, prefs) {}

        val root = FrameLayout(this)
        root.addView(FlowBackgroundView(this), FrameLayout.LayoutParams(-1, -1))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(14), px(18), px(40))
        }
        root.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        // 顶栏
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(pill("‹  返回").apply { setOnClickListener { finish() } })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        content.addView(top)
        content.addView(label("设置", 30f, C.TEXT, medium = true).apply { setPadding(px(4), px(18), 0, px(2)) })
        content.addView(label("调整 VoiceKey 怎样听、怎样想、怎样说", 13f, C.SUB).apply { setPadding(px(4), 0, 0, 0) })
        top.enter(0)

        buildOpsSection()
        buildSpeakSection()
        buildApiSection()
        buildOtherSection()
    }

    override fun onPause() {
        super.onPause()
        saveAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        speaker.shutdown()
    }

    private fun saveAll() {
        prefs.autoSpeak = autoSpeakSw.isChecked
        prefs.ttsEngine = engine
        prefs.ttsVoice = voiceSpinner.selectedItem?.toString() ?: "coral"
        prefs.ttsRate = 0.5f + rateBar.progress * 0.1f
        prefs.apiKey = keyEt.text.toString()
        prefs.baseUrl = urlEt.text.toString()
        prefs.sttModel = sttEt.text.toString()
        prefs.language = langEt.text.toString()
        prefs.sttPrompt = sttPromptEt.text.toString()
        prefs.chatModel = chatEt.text.toString()
        prefs.ttsModel = ttsModelEt.text.toString()
        prefs.autoStart = autoStartSw.isChecked
        prefs.autoCopy = autoCopySw.isChecked
    }

    // ================= 语音操作 =================

    private fun buildOpsSection() {
        val card = section("🎛  语音操作", "识别出文字后，AI 会按选中的操作处理。轻点选中，点「编辑」修改提示词。")
        opsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(opsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        renderOps()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(10), 0, 0)
        }
        row.addView(pill("＋ 新建操作", selected = true).apply { setOnClickListener { editOp(null) } })
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(pill("恢复默认", sizeSp = 13f).apply {
            setTextColor(C.SUB)
            setOnClickListener {
                AlertDialog.Builder(this@SettingsActivity, R.style.DialogTheme)
                    .setTitle("恢复默认操作？")
                    .setMessage("你自己添加和修改的操作会被清除。")
                    .setPositiveButton("恢复") { _, _ ->
                        prefs.presets = DEFAULT_PRESETS
                        prefs.activeIndex = 0
                        renderOps()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        })
        card.addView(row)
    }

    private fun renderOps() {
        opsBox.removeAllViews()
        val list = prefs.presets
        val active = prefs.activeIndex.coerceIn(0, list.size - 1)
        list.forEachIndexed { i, p ->
            val selected = i == active
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(12), px(12), px(8), px(12))
                background = ripple(
                    if (selected) roundRect(withAlpha(C.VIOLET, 0x30), 18f, withAlpha(C.VIOLET, 0xAA))
                    else roundRect(0x0AFFFFFF, 18f, C.STROKE),
                    18f
                )
                isClickable = true
                springy()
                setOnClickListener {
                    prefs.activeIndex = i
                    renderOps()
                }
                setOnLongClickListener { editOp(i); true }
            }
            val icon = label(p.icon, 20f).apply {
                gravity = Gravity.CENTER
                background = roundRect(C.GLASS_STRONG, 14f)
            }
            row.addView(icon, LinearLayout.LayoutParams(px(42), px(42)))

            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12), 0, px(8), 0)
            }
            texts.addView(label(p.name, 15.5f, C.TEXT, medium = true))
            texts.addView(label(p.prompt.ifBlank { "只转写，不做处理" }, 12.5f, C.SUB).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

            if (selected) {
                row.addView(label("当前", 11.5f, C.TEXT, medium = true).apply {
                    background = gradient(intArrayOf(C.VIOLET, C.INDIGO), 100f)
                    setPadding(px(9), px(3), px(9), px(3))
                })
            }
            row.addView(label("编辑", 13f, C.SUB).apply {
                setPadding(px(12), px(8), px(8), px(8))
                setOnClickListener { editOp(i) }
            })
            opsBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(8) })
        }
    }

    /** index 为 null 表示新建 */
    private fun editOp(index: Int?) {
        val list = prefs.presets.toMutableList()
        val orig = index?.let { list[it] } ?: Preset("", "", "⚡")

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22), px(8), px(22), px(8))
        }
        val iconEt = styledEdit(orig.icon, "图标，可以填一个 emoji")
        val nameEt = styledEdit(orig.name, "名称，例如：写成周报")
        val promptEt = styledEdit(orig.prompt, "告诉 AI 怎么处理你说的话。\n例如：把我说的内容写成一段工作周报，分条列出。\n留空 = 只转写", multi = true)
        promptEt.minLines = 5

        if (index == null) {
            box.addView(label("从模板开始", 12.5f, C.SUB).apply { setPadding(0, px(4), 0, px(6)) })
            val tplRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            TEMPLATES.forEach { t ->
                tplRow.addView(pill("${t.icon} ${t.name}", sizeSp = 12.5f).apply {
                    setOnClickListener {
                        iconEt.setText(t.icon)
                        nameEt.setText(t.name)
                        promptEt.setText(t.prompt)
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(6) })
            }
            box.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(tplRow)
            })
        }

        fun addField(title: String, et: EditText) {
            box.addView(label(title, 12.5f, C.SUB).apply { setPadding(0, px(12), 0, px(6)) })
            box.addView(et, LinearLayout.LayoutParams(-1, -2))
        }
        addField("图标", iconEt)
        addField("名称", nameEt)
        addField("提示词", promptEt)

        val b = AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(if (index == null) "新建语音操作" else "编辑语音操作")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("保存") { _, _ ->
                val p = Preset(
                    nameEt.text.toString().trim().ifBlank { "未命名" },
                    promptEt.text.toString().trim(),
                    iconEt.text.toString().trim().ifBlank { "⚡" }
                )
                if (index == null) {
                    list.add(p)
                    prefs.presets = list
                    prefs.activeIndex = list.size - 1 // 新建后直接设为当前
                } else {
                    list[index] = p
                    prefs.presets = list
                }
                renderOps()
            }
            .setNegativeButton("取消", null)
        if (index != null && list.size > 1) {
            b.setNeutralButton("删除") { _, _ ->
                val active = prefs.activeIndex
                list.removeAt(index)
                prefs.presets = list
                prefs.activeIndex = when {
                    active == index -> 0
                    active > index -> active - 1
                    else -> active
                }
                renderOps()
            }
        }
        b.show()
    }

    // ================= 自动朗读 =================

    private fun buildSpeakSection() {
        val card = section("🔊  自动朗读", "得到结果后自动读出来。朗读时按音量下键可以停止。")
        autoSpeakSw = switchRow(card, "得到结果后自动朗读", prefs.autoSpeak)

        card.addView(label("朗读声音", 12.5f, C.SUB).apply { setPadding(0, px(12), 0, px(8)) })
        val seg = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sysPill = pill("系统语音").apply { setOnClickListener { engine = "system"; renderEngine() } }
        aiPill = pill("OpenAI 语音").apply { setOnClickListener { engine = "openai"; renderEngine() } }
        seg.addView(sysPill, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) })
        seg.addView(aiPill, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(seg)
        card.addView(label("系统语音：免费、离线、响应快。OpenAI 语音：更自然，按用量计费。", 12f, C.DIM).apply {
            setPadding(0, px(8), 0, 0)
        })

        // OpenAI 音色
        voiceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(10), 0, 0)
        }
        voiceRow.addView(label("音色", 14.5f, C.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
        voiceSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, OPENAI_VOICES)
            setSelection(OPENAI_VOICES.indexOf(prefs.ttsVoice).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    (v as? TextView)?.setTextColor(C.TEXT)
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        voiceRow.addView(voiceSpinner)
        card.addView(voiceRow)

        // 系统语速
        rateRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(10), 0, 0)
        }
        rateLabel = label("", 14.5f, C.TEXT)
        rateBar = SeekBar(this).apply {
            max = 15
            progress = ((prefs.ttsRate - 0.5f) / 0.1f).roundToInt().coerceIn(0, 15)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = updateRateLabel()
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        rateRow.addView(rateLabel)
        rateRow.addView(rateBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        card.addView(rateRow)
        updateRateLabel()

        card.addView(pill("▶  试听").apply {
            setOnClickListener {
                saveAll()
                speaker.speak("你好，我是语音键。说完按音量下键，我就会把结果读给你听。")
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(12) })

        engine = prefs.ttsEngine
        renderEngine()
    }

    private fun updateRateLabel() {
        rateLabel.text = String.format(Locale.US, "语速  %.1fx", 0.5f + rateBar.progress * 0.1f)
    }

    private fun renderEngine() {
        sysPill.background = pillBg(engine == "system")
        aiPill.background = pillBg(engine == "openai")
        voiceRow.visibility = if (engine == "openai") View.VISIBLE else View.GONE
        rateRow.visibility = if (engine == "system") View.VISIBLE else View.GONE
    }

    // ================= 接口 =================

    private fun buildApiSection() {
        val card = section("🔑  OpenAI 接口", "API Key 只保存在这台手机上。")
        keyEt = field(card, "API Key", prefs.apiKey, "sk-…", secret = true)
        urlEt = field(card, "接口地址（用中转服务时修改）", prefs.baseUrl)
        sttEt = field(card, "语音识别模型", prefs.sttModel, "gpt-4o-transcribe / gpt-4o-mini-transcribe / whisper-1")
        langEt = field(card, "识别语言（zh 中文 / en 英文，留空自动）", prefs.language)
        sttPromptEt = field(card, "识别提示（常用专有名词、人名，提高准确率）", prefs.sttPrompt, "例如：VoiceKey、张伟、Kubernetes", multi = true)
        chatEt = field(card, "文字处理模型", prefs.chatModel, "gpt-4o-mini")
        ttsModelEt = field(card, "朗读模型（使用 OpenAI 语音时）", prefs.ttsModel, "gpt-4o-mini-tts")
    }

    // ================= 其他 =================

    private fun buildOtherSection() {
        val card = section("⚙️  其他")
        autoStartSw = switchRow(card, "打开软件后自动开始录音", prefs.autoStart)
        autoCopySw = switchRow(card, "得到结果后自动复制", prefs.autoCopy)
        content.addView(label("设置会在返回时自动保存", 12f, C.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(20), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))
    }

    // ================= 小工具 =================

    private fun section(title: String, sub: String? = null): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(C.GLASS, 24f, C.STROKE)
            setPadding(px(18), px(18), px(18), px(18))
        }
        card.addView(label(title, 17f, C.TEXT, medium = true))
        if (sub != null) card.addView(label(sub, 12.5f, C.SUB).apply {
            setPadding(0, px(5), 0, px(4))
            setLineSpacing(0f, 1.2f)
        })
        content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        card.enter(80L + 70L * sectionCount++)
        return card
    }

    private fun field(parent: LinearLayout, title: String, value: String, hint: String = "",
                      multi: Boolean = false, secret: Boolean = false): EditText {
        parent.addView(label(title, 12.5f, C.SUB).apply { setPadding(0, px(14), 0, px(6)) })
        val et = styledEdit(value, hint, multi, secret)
        if (multi) et.minLines = 2
        parent.addView(et, LinearLayout.LayoutParams(-1, -2))
        return et
    }

    private fun switchRow(parent: LinearLayout, text: String, checked: Boolean): Switch {
        val sw = Switch(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(C.TEXT)
            isChecked = checked
            setPadding(0, px(12), 0, px(12))
        }
        parent.addView(sw, LinearLayout.LayoutParams(-1, -2))
        return sw
    }
}
