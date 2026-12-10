package com.jondude1.orbit.ai

import com.jondude1.orbit.builder.BuildConfigState
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.builder.Http
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** Where an answer came from, shown on the card. */
data class AiAnswer(val text: String, val source: String)

class AiUnavailable(message: String) : Exception(message)

/**
 * The physical side's AI: the local model on Nexus first, then Claude when the
 * local answer is empty, thin or fails, as Jon chose. Images (JPEG bytes) go
 * to models that read them; if Nexus's model can't, Claude gets the job.
 */
object Ai {
    enum class Brain { NEXUS, CLAUDE }

    /** The order brains are tried in for these settings. */
    fun plan(cfg: BuildConfigState): List<Brain> = buildList {
        if (cfg.localUrl.isNotBlank() && cfg.localModel.isNotBlank()) add(Brain.NEXUS)
        if (cfg.claudeKey.isNotBlank()) add(Brain.CLAUDE)
    }

    /** Blocking. Call from Dispatchers.IO. */
    fun ask(
        system: String,
        prompt: String,
        images: List<ByteArray> = emptyList(),
        maxTokens: Int = 2000,
        cfg: BuildConfigState = BuildSetup.current,
        good: (String) -> Boolean = { it.isNotBlank() },
        call: (Brain, String, String, List<ByteArray>, Int, BuildConfigState) -> String = ::callBrain,
    ): AiAnswer {
        val order = plan(cfg)
        if (order.isEmpty()) throw AiUnavailable("Add Nexus's address and model, or a Claude key, in Settings → Build")
        val problems = mutableListOf<String>()
        for (brain in order) {
            val label = label(brain, cfg)
            try {
                val text = clean(call(brain, system, prompt, images, maxTokens, cfg))
                if (good(text)) return AiAnswer(text, label)
                problems += "$label sent back too little"
            } catch (e: Exception) {
                problems += "$label: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        throw AiUnavailable(problems.joinToString(". "))
    }

    fun label(brain: Brain, cfg: BuildConfigState): String = when (brain) {
        Brain.NEXUS -> "Nexus · ${cfg.localModel}"
        Brain.CLAUDE -> "Claude"
    }

    /** Drops "thinking" a local model leaks and code fences around the answer. */
    fun clean(raw: String): String {
        var s = raw.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        if (s.startsWith("```")) s = s.substringAfter('\n').substringBeforeLast("```").trim()
        return s
    }

    private fun callBrain(brain: Brain, system: String, prompt: String, images: List<ByteArray>, maxTokens: Int, cfg: BuildConfigState): String =
        when (brain) {
            Brain.NEXUS -> local(cfg, system, prompt, images)
            Brain.CLAUDE -> claude(cfg, system, prompt, images, maxTokens)
        }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun claude(cfg: BuildConfigState, system: String, prompt: String, images: List<ByteArray>, maxTokens: Int): String {
        val content = JSONArray()
        images.forEach { img ->
            content.put(JSONObject().put("type", "image").put("source", JSONObject()
                .put("type", "base64").put("media_type", "image/jpeg").put("data", b64(img))))
        }
        content.put(JSONObject().put("type", "text").put("text", prompt))
        val body = JSONObject()
            .put("model", cfg.claudeModel.ifBlank { BuildConfigState.DEFAULT_CLAUDE_MODEL })
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val res = Http.json(
            "POST", "https://api.anthropic.com/v1/messages",
            headers = mapOf("x-api-key" to cfg.claudeKey, "anthropic-version" to "2023-06-01"),
            body = body,
            readTimeoutMs = 120_000,
        )
        val blocks = res.optJSONArray("content") ?: return ""
        return buildString {
            for (i in 0 until blocks.length()) {
                val b = blocks.getJSONObject(i)
                if (b.optString("type") == "text") append(b.optString("text"))
            }
        }
    }

    /** Any OpenAI-compatible server on Nexus: Ollama, LM Studio, llama.cpp, vLLM. */
    private fun local(cfg: BuildConfigState, system: String, prompt: String, images: List<ByteArray>): String {
        val base = cfg.localUrl.trim().trimEnd('/').removeSuffix("/v1")
        val user: Any = if (images.isEmpty()) prompt else JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", prompt))
            images.forEach { img ->
                put(JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${b64(img)}")))
            }
        }
        val body = JSONObject()
            .put("model", cfg.localModel)
            .put("stream", false)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
        val res = Http.json("POST", "$base/v1/chat/completions", body = body, readTimeoutMs = 300_000)
        return res.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
    }

    /** The first {...} object in a reply, or null. */
    fun jsonObjectIn(text: String): JSONObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull()
    }
}
