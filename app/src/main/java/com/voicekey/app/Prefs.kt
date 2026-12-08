package com.voicekey.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一个"处理操作"：名称 + 发给大模型的提示词。提示词为空 = 只转写，不处理。 */
data class Preset(val name: String, val prompt: String)

val DEFAULT_PRESETS = listOf(
    Preset("只转写", ""),
    Preset("当作问题回答", "用户正在用语音向你提问。请直接、简洁地用中文回答他的问题。"),
    Preset("整理成书面文字", "把下面这段口述内容整理成通顺的书面文字：修正错别字、去掉口头禅和重复，不要添加原文没有的信息。只输出整理后的文字。"),
    Preset("总结要点", "用简短的条目总结下面这段话的要点，用中文输出。"),
    Preset("翻译成英文", "把下面的内容翻译成自然地道的英文，只输出译文。"),
)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun str(key: String, def: String) = sp.getString(key, def) ?: def
    private fun put(key: String, v: String) = sp.edit().putString(key, v).apply()

    var apiKey: String
        get() = str("api_key", "")
        set(v) = put("api_key", v.trim())

    /** 接口地址，可换成代理/中转地址 */
    var baseUrl: String
        get() = str("base_url", "https://api.openai.com/v1")
        set(v) = put("base_url", v.trim().ifBlank { "https://api.openai.com/v1" })

    var sttModel: String
        get() = str("stt_model", "gpt-4o-transcribe")
        set(v) = put("stt_model", v.trim().ifBlank { "gpt-4o-transcribe" })

    /** 识别语言，如 zh / en，留空自动检测 */
    var language: String
        get() = str("language", "zh")
        set(v) = put("language", v.trim())

    /** 识别提示：专有名词、人名等，提高识别准确率 */
    var sttPrompt: String
        get() = str("stt_prompt", "")
        set(v) = put("stt_prompt", v.trim())

    var chatModel: String
        get() = str("chat_model", "gpt-4o-mini")
        set(v) = put("chat_model", v.trim().ifBlank { "gpt-4o-mini" })

    var autoStart: Boolean
        get() = sp.getBoolean("auto_start", true)
        set(v) = sp.edit().putBoolean("auto_start", v).apply()

    var autoCopy: Boolean
        get() = sp.getBoolean("auto_copy", false)
        set(v) = sp.edit().putBoolean("auto_copy", v).apply()

    var activeIndex: Int
        get() = sp.getInt("active_preset", 0)
        set(v) = sp.edit().putInt("active_preset", v).apply()

    var presets: List<Preset>
        get() {
            val s = sp.getString("presets", null) ?: return DEFAULT_PRESETS
            return try {
                val a = JSONArray(s)
                (0 until a.length()).map {
                    val o = a.getJSONObject(it)
                    Preset(o.optString("name"), o.optString("prompt"))
                }.ifEmpty { DEFAULT_PRESETS }
            } catch (e: Exception) {
                DEFAULT_PRESETS
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach { a.put(JSONObject().put("name", it.name).put("prompt", it.prompt)) }
            sp.edit().putString("presets", a.toString()).apply()
        }

    fun activePreset(): Preset {
        val list = presets
        return list[activeIndex.coerceIn(0, list.size - 1)]
    }
}
