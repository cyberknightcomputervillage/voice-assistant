package com.myassistant.voice

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiClient {
    val DEFAULTS = mapOf(            // provider -> (model, base url)
        "gemini" to ("gemini-2.0-flash" to ""),
        "openai" to ("gpt-4o-mini" to "https://api.openai.com/v1"),
        "claude" to ("claude-haiku-5-5" to ""),
        "other"  to ("" to "https://api.groq.com/openai/v1"))
    private const val SYS = "You are a voice assistant on the user's phone. Reply in the same language the user spoke. " +
        "Use plain spoken sentences, no markdown, no lists, no emojis, usually under three sentences. " +
        "If the user wants you to DO something on the phone (open apps, send messages, change settings, tap, play, etc.), reply with exactly the single word TASK and nothing else."
    private val hist = mutableListOf<Pair<String, String>>()
    private var last = 0L

    fun ask(p: SharedPreferences, q: String, done: (String) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val r = try { call(p, q) } catch (e: Exception) { "Sorry, the AI request failed. ${e.message?.take(80) ?: ""}" }
            main.post { done(r) }
        }.start()
    }

    private fun call(p: SharedPreferences, q: String): String {
        val key = p.getString("key", "")!!.trim()
        if (key.isEmpty()) return "Please add an API key in the Voice Assistant app first."
        val prov = p.getString("provider", "gemini")!!
        val model = p.getString("model", "")!!.ifBlank { DEFAULTS[prov]!!.first }
        val base = p.getString("base", "")!!.ifBlank { DEFAULTS[prov]!!.second }.trimEnd('/')
        if (System.currentTimeMillis() - last > 300_000) hist.clear()
        val turns = hist.toList()
        val text = when (prov) {
            "gemini" -> {
                val c = JSONArray()
                for ((u, a) in turns) { c.put(msg("user", u, "parts")); c.put(msg("model", a, "parts")) }
                c.put(msg("user", q, "parts"))
                val body = JSONObject().put("contents", c)
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYS))))
                val r = JSONObject(post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                    mapOf("x-goog-api-key" to key), body))
                r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }
            "claude" -> {
                val m = JSONArray()
                for ((u, a) in turns) { m.put(JSONObject().put("role", "user").put("content", u)); m.put(JSONObject().put("role", "assistant").put("content", a)) }
                m.put(JSONObject().put("role", "user").put("content", q))
                val body = JSONObject().put("model", model).put("max_tokens", 400).put("system", SYS).put("messages", m)
                JSONObject(post("https://api.anthropic.com/v1/messages",
                    mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), body))
                    .getJSONArray("content").getJSONObject(0).getString("text")
            }
            else -> {   // ChatGPT / OpenAI and any OpenAI-compatible service
                val m = JSONArray().put(JSONObject().put("role", "system").put("content", SYS))
                for ((u, a) in turns) { m.put(JSONObject().put("role", "user").put("content", u)); m.put(JSONObject().put("role", "assistant").put("content", a)) }
                m.put(JSONObject().put("role", "user").put("content", q))
                JSONObject(post("$base/chat/completions", mapOf("Authorization" to "Bearer $key"),
                    JSONObject().put("model", model).put("messages", m)))
                    .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            }
        }.trim()
        hist.add(q to text); while (hist.size > 6) hist.removeAt(0); last = System.currentTimeMillis()
        return text
    }

    /** One-shot call with no memory; used by the screen agent. */
    fun complete(p: SharedPreferences, sys: String, user: String): String {
        val key = p.getString("key", "")!!.trim()
        if (key.isEmpty()) throw Exception("No API key")
        val prov = p.getString("provider", "gemini")!!
        val model = p.getString("model", "")!!.ifBlank { DEFAULTS[prov]!!.first }
        val base = p.getString("base", "")!!.ifBlank { DEFAULTS[prov]!!.second }.trimEnd('/')
        return when (prov) {
            "gemini" -> JSONObject(post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                mapOf("x-goog-api-key" to key),
                JSONObject().put("contents", JSONArray().put(msg("user", user, "parts")))
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                    .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))))
                .getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            "claude" -> JSONObject(post("https://api.anthropic.com/v1/messages",
                mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"),
                JSONObject().put("model", model).put("max_tokens", 300).put("system", sys)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))))
                .getJSONArray("content").getJSONObject(0).getString("text")
            else -> JSONObject(post("$base/chat/completions", mapOf("Authorization" to "Bearer $key"),
                JSONObject().put("model", model).put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", sys))
                    .put(JSONObject().put("role", "user").put("content", user)))))
                .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }.trim()
    }

    private fun msg(role: String, t: String, k: String) =
        JSONObject().put("role", role).put(k, JSONArray().put(JSONObject().put("text", t)))

    private fun post(url: String, headers: Map<String, String>, body: JSONObject): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 30000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val ok = c.responseCode < 400
        val s = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (!ok) throw Exception("HTTP ${c.responseCode} ${s.take(120)}")
        return s
    }
}
