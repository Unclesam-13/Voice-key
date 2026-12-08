package com.voicekey.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

/** 设置：API、模型、以及"识别后要做什么"的处理操作列表。离开页面时自动保存。 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout

    private lateinit var keyEt: EditText
    private lateinit var urlEt: EditText
    private lateinit var sttEt: EditText
    private lateinit var langEt: EditText
    private lateinit var sttPromptEt: EditText
    private lateinit var chatEt: EditText
    private lateinit var autoStartCb: CheckBox
    private lateinit var autoCopyCb: CheckBox

    private lateinit var spinner: Spinner
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var nameEt: EditText
    private lateinit var promptEt: EditText

    private val presets = mutableListOf<Preset>()
    private var sel = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        // ---- 处理操作 ----
        section("识别后要做的操作")
        note("下拉框里选中的那一项就是「当前操作」。提示词留空 = 只转写，不做处理。")
        presets.addAll(prefs.presets)
        sel = prefs.activeIndex.coerceIn(0, presets.size - 1)
        adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, presets.map { it.name }.toMutableList())
        spinner = Spinner(this).apply { adapter = this@SettingsActivity.adapter }
        root.addView(spinner)
        nameEt = field("操作名称", "")
        promptEt = field("提示词（告诉 AI 怎么处理识别出的文字）", "", multiLine = true)
        loadPreset()
        spinner.setSelection(sel)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos == sel) return
                commitPreset()
                sel = pos
                loadPreset()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(label: String, action: () -> Unit) = row.addView(
            Button(this).apply { text = label; setOnClickListener { action() } },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        btn("新增操作") {
            commitPreset()
            presets.add(Preset("新操作", ""))
            sel = presets.size - 1
            refreshSpinner()
            loadPreset()
        }
        btn("删除此操作") {
            if (presets.size > 1) {
                presets.removeAt(sel)
                sel = sel.coerceAtMost(presets.size - 1)
                refreshSpinner()
                loadPreset()
            }
        }
        btn("恢复默认") {
            presets.clear()
            presets.addAll(DEFAULT_PRESETS)
            sel = 0
            refreshSpinner()
            loadPreset()
        }
        root.addView(row)

        // ---- 接口 ----
        section("OpenAI 接口")
        keyEt = field("API Key", prefs.apiKey, password = true)
        urlEt = field("接口地址（用中转/代理时修改）", prefs.baseUrl)
        sttEt = field("语音识别模型（如 gpt-4o-transcribe / gpt-4o-mini-transcribe / whisper-1）", prefs.sttModel)
        langEt = field("识别语言（zh 中文 / en 英文，留空自动识别）", prefs.language)
        sttPromptEt = field("识别提示（可写常用专有名词、人名，提高准确率）", prefs.sttPrompt, multiLine = true)
        chatEt = field("文字处理模型（如 gpt-4o-mini）", prefs.chatModel)

        // ---- 其他 ----
        section("其他")
        autoStartCb = CheckBox(this).apply { text = "打开软件后自动开始录音"; isChecked = prefs.autoStart }
        autoCopyCb = CheckBox(this).apply { text = "得到结果后自动复制到剪贴板"; isChecked = prefs.autoCopy }
        root.addView(autoStartCb)
        root.addView(autoCopyCb)
        note("设置在返回时自动保存。")
    }

    override fun onPause() {
        super.onPause()
        commitPreset()
        prefs.presets = presets
        prefs.activeIndex = sel
        prefs.apiKey = keyEt.text.toString()
        prefs.baseUrl = urlEt.text.toString()
        prefs.sttModel = sttEt.text.toString()
        prefs.language = langEt.text.toString()
        prefs.sttPrompt = sttPromptEt.text.toString()
        prefs.chatModel = chatEt.text.toString()
        prefs.autoStart = autoStartCb.isChecked
        prefs.autoCopy = autoCopyCb.isChecked
    }

    // ---- 处理操作编辑 ----

    private fun loadPreset() {
        val p = presets[sel]
        nameEt.setText(p.name)
        promptEt.setText(p.prompt)
    }

    private fun commitPreset() {
        if (sel !in presets.indices) return
        val name = nameEt.text.toString().trim().ifBlank { "未命名" }
        presets[sel] = Preset(name, promptEt.text.toString().trim())
        refreshSpinner(select = false) // 只更新名字，不改选中项（否则会和用户刚选的冲突）
    }

    private fun refreshSpinner(select: Boolean = true) {
        adapter.clear()
        adapter.addAll(presets.map { it.name })
        adapter.notifyDataSetChanged()
        if (select) spinner.setSelection(sel)
    }

    // ---- 界面小工具 ----

    private fun section(title: String) {
        root.addView(TextView(this).apply {
            text = title
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(20), 0, dp(6))
        })
    }

    private fun note(text: String) {
        root.addView(TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(0, 0, 0, dp(6))
        })
    }

    private fun field(label: String, value: String, multiLine: Boolean = false, password: Boolean = false): EditText {
        root.addView(TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(Color.DKGRAY)
            setPadding(0, dp(10), 0, 0)
        })
        val et = EditText(this).apply {
            setText(value)
            inputType = when {
                password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                multiLine -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
            if (multiLine) minLines = 3
        }
        root.addView(et)
        return et
    }
}
