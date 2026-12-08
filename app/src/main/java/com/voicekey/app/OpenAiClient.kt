package com.voicekey.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 极简 OpenAI 客户端：语音转文字 + 文字处理。在后台线程调用。 */
object OpenAiClient {

    private fun open(p: Prefs, path: String): HttpURLConnection {
        val conn = URL(p.baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 20_000
        conn.readTimeout = 180_000
        conn.setRequestProperty("Authorization", "Bearer ${p.apiKey}")
        return conn
    }

    private fun read(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val ok = code in 200..299
        val body = (if (ok) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        conn.disconnect()
        if (!ok) {
            val msg = try {
                JSONObject(body).getJSONObject("error").optString("message")
            } catch (e: Exception) {
                body.take(300)
            }
            throw IOException("HTTP $code：$msg")
        }
        return body
    }

    /** 上传音频文件，返回识别出的文字 */
    fun transcribe(p: Prefs, file: File): String {
        val boundary = "----VoiceKey${System.currentTimeMillis()}"
        val conn = open(p, "/audio/transcriptions")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        conn.outputStream.use { out ->
            fun field(name: String, value: String) {
                out.write(
                    "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
                        .toByteArray(Charsets.UTF_8)
                )
            }
            field("model", p.sttModel)
            field("response_format", "json")
            if (p.language.isNotBlank()) field("language", p.language)
            if (p.sttPrompt.isNotBlank()) field("prompt", p.sttPrompt)
            out.write(
                ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\n" +
                        "Content-Type: audio/mp4\r\n\r\n").toByteArray(Charsets.UTF_8)
            )
            file.inputStream().use { it.copyTo(out) }
            out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        }
        return JSONObject(read(conn)).optString("text").trim()
    }

    /** 文字转语音，保存为 mp3 */
    fun speech(p: Prefs, text: String, out: File) {
        val body = JSONObject()
            .put("model", p.ttsModel)
            .put("voice", p.ttsVoice)
            .put("input", text.take(4000))
            .put("response_format", "mp3")
        val conn = open(p, "/audio/speech")
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode !in 200..299) {
            read(conn) // 抛出带错误信息的异常
            return
        }
        conn.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
        conn.disconnect()
    }

    /** 用预设的提示词处理识别出的文字 */
    fun chat(p: Prefs, systemPrompt: String, userText: String): String {
        val body = JSONObject()
            .put("model", p.chatModel)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", userText))
            )
        val conn = open(p, "/chat/completions")
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        return JSONObject(read(conn))
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").optString("content").trim()
    }
}
