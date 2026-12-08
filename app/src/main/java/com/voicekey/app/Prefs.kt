package com.voicekey.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一个"语音操作"：图标 + 名称 + 发给 AI 的提示词。提示词为空 = 只转写，不处理。 */
data class Preset(val name: String, val prompt: String, val icon: String = "⚡")

val DEFAULT_PRESETS = listOf(
    Preset("只转写", "", "📝"),
    Preset("回答问题", "用户正在用语音向你提问。请直接、简洁地用中文回答他的问题，适合朗读，不要使用 Markdown 符号。", "💬"),
    Preset("整理成文", "把下面这段口述内容整理成通顺的书面文字：修正错别字、去掉口头禅和重复，不要添加原文没有的信息。只输出整理后的文字。", "✨"),
    Preset("总结要点", "用简短的几句话总结下面这段话的要点，用中文输出。", "📌"),
    Preset("翻译英文", "把下面的内容翻译成自然地道的英文，只输出译文。", "🌐"),
)

/** 新建操作时可一键套用的模板 */
val TEMPLATES = listOf(
    Preset("回复消息", "我口述了想回复别人的内容，请帮我写成一条自然、礼貌的聊天消息，只输出消息正文。", "💌"),
    Preset("待办清单", "从下面的口述中提取所有待办事项，输出成简洁的清单，每行一条。", "✅"),
    Preset("写成邮件", "把下面的口述内容写成一封正式、简洁的中文邮件，包含主题和正文。", "📧"),
    Preset("中英互译", "如果内容是中文就翻译成英文，如果是英文就翻译成中文，只输出译文。", "🔁"),
    Preset("灵感扩写", "把下面零散的想法整理并扩写成一段有条理的文字，保持原意。", "💡"),
    Preset("翻译日语", "把下面的内容翻译成自然的日语，只输出译文。", "🗾"),
)

val OPENAI_VOICES = listOf("coral", "alloy", "ash", "ballad", "echo", "fable", "nova", "onyx", "sage", "shimmer", "verse")

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun str(key: String, def: String) = sp.getString(key, def) ?: def
    private fun put(key: String, v: String) = sp.edit().putString(key, v).apply()

    var apiKey: String
        get() = str("api_key", "")
        set(v) = put("api_key", v.trim())

    var baseUrl: String
        get() = str("base_url", "https://api.openai.com/v1")
        set(v) = put("base_url", v.trim().ifBlank { "https://api.openai.com/v1" })

    var sttModel: String
        get() = str("stt_model", "gpt-4o-transcribe")
        set(v) = put("stt_model", v.trim().ifBlank { "gpt-4o-transcribe" })

    var language: String
        get() = str("language", "zh")
        set(v) = put("language", v.trim())

    var sttPrompt: String
        get() = str("stt_prompt", "")
        set(v) = put("stt_prompt", v.trim())

    var chatModel: String
        get() = str("chat_model", "gpt-4o-mini")
        set(v) = put("chat_model", v.trim().ifBlank { "gpt-4o-mini" })

    // ---- 朗读 ----
    var autoSpeak: Boolean
        get() = sp.getBoolean("auto_speak", true)
        set(v) = sp.edit().putBoolean("auto_speak", v).apply()

    /** "system" 或 "openai" */
    var ttsEngine: String
        get() = str("tts_engine", "system")
        set(v) = put("tts_engine", v)

    var ttsVoice: String
        get() = str("tts_voice", "coral")
        set(v) = put("tts_voice", v)

    var ttsModel: String
        get() = str("tts_model", "gpt-4o-mini-tts")
        set(v) = put("tts_model", v.trim().ifBlank { "gpt-4o-mini-tts" })

    var ttsRate: Float
        get() = sp.getFloat("tts_rate", 1.0f)
        set(v) = sp.edit().putFloat("tts_rate", v).apply()

    // ---- 其他 ----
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
                    Preset(o.optString("name"), o.optString("prompt"), o.optString("icon", "⚡").ifBlank { "⚡" })
                }.ifEmpty { DEFAULT_PRESETS }
            } catch (e: Exception) {
                DEFAULT_PRESETS
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach { a.put(JSONObject().put("name", it.name).put("prompt", it.prompt).put("icon", it.icon)) }
            sp.edit().putString("presets", a.toString()).apply()
        }

    fun activePreset(): Preset {
        val list = presets
        return list[activeIndex.coerceIn(0, list.size - 1)]
    }
}
