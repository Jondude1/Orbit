package com.jondude1.orbit.ai

import com.jondude1.orbit.builder.BuildConfigState
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.builder.Http
import com.jondude1.orbit.builder.HttpError
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64

/** Where an answer came from, shown on the card. */
data class AiAnswer(val text: String, val source: String)

class AiUnavailable(message: String) : Exception(message)

/** What the hub sent back: the text, and the model that wrote it when it says. */
data class HubReply(val text: String, val model: String = "")

/**
 * All of Orbit's AI goes through the Nexus hub over Tailscale. The hub tries
 * Hermes first, then the Nexus brain, and keeps every key itself, so nothing
 * secret lives on the phone or tablet.
 */
object Ai {
    const val HUB_PATH = "/atlas/ask-claude"
    const val SOURCE = "Nexus hub"

    /** The full address to post to, from what's in Settings. */
    fun endpoint(cfg: BuildConfigState): String {
        val base = cfg.hubUrl.trim().trimEnd('/')
        return if (base.endsWith(HUB_PATH)) base else base + HUB_PATH
    }

    /** Blocking. Call from Dispatchers.IO. */
    fun ask(
        system: String,
        prompt: String,
        images: List<ByteArray> = emptyList(),
        maxTokens: Int = 2000,
        cfg: BuildConfigState = BuildSetup.current,
        good: (String) -> Boolean = { it.isNotBlank() },
        call: (url: String, body: JSONObject) -> JSONObject = { url, body ->
            Http.json("POST", url, body = body, readTimeoutMs = 300_000)
        },
    ): AiAnswer {
        if (!cfg.aiReady) throw AiUnavailable("Add the Nexus hub's address in Settings first.")
        val url = endpoint(cfg)
        val reply = try {
            parse(call(url, body(system, prompt, images, maxTokens)))
        } catch (e: HttpError) {
            // The hub may not take pictures; ask again with words only.
            if (images.isNotEmpty() && e.code in 400..499) {
                try {
                    parse(call(url, body(system, "$prompt\n\n(Photos were attached but couldn't be sent.)", emptyList(), maxTokens)))
                } catch (e2: Exception) {
                    throw plain(e2)
                }
            } else {
                throw plain(e)
            }
        } catch (e: Exception) {
            throw plain(e)
        }
        val text = clean(reply.text)
        if (!good(text)) throw AiUnavailable("The Nexus hub answered, but with too little to use. Try again in a minute.")
        return AiAnswer(text, label(reply.model))
    }

    fun label(model: String): String = if (model.isBlank()) SOURCE else "$SOURCE · $model"

    /** Turns a failure into a sentence a person can act on. */
    fun plain(e: Exception): AiUnavailable = when (e) {
        is AiUnavailable -> e
        is HttpError -> when (e.code) {
            in 500..599 -> AiUnavailable("Neither Hermes nor the Nexus brain could answer just now. Try again in a few minutes.")
            404 -> AiUnavailable("The Nexus hub didn't know this request. Check the hub address in Settings.")
            else -> AiUnavailable("The Nexus hub turned this down (${e.code}).")
        }
        is IOException -> AiUnavailable("Couldn't reach the Nexus hub. Check that this device is on Tailscale and Nexus is awake.")
        else -> AiUnavailable("The Nexus hub sent back something Orbit couldn't read.")
    }

    /** OpenAI-shaped messages. Pictures go as data URLs on the user message. */
    fun body(system: String, prompt: String, images: List<ByteArray>, maxTokens: Int): JSONObject {
        val user: Any = if (images.isEmpty()) prompt else JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", prompt))
            images.forEach { img ->
                put(JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${b64(img)}")))
            }
        }
        return JSONObject()
            .put("max_tokens", maxTokens)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
    }

    /** Reads choices[0].message.content, as text or as a list of text parts. */
    fun parse(res: JSONObject): HubReply {
        val message = res.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        val text = when (val c = message?.opt("content")) {
            is String -> c
            is JSONArray -> buildString {
                for (i in 0 until c.length()) {
                    val part = c.opt(i)
                    if (part is JSONObject) append(part.optString("text")) else if (part is String) append(part)
                }
            }
            else -> ""
        }
        return HubReply(text, res.optString("model"))
    }

    /** Drops "thinking" a model leaks and code fences around the answer. */
    fun clean(raw: String): String {
        var s = raw.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        if (s.startsWith("```")) s = s.substringAfter('\n').substringBeforeLast("```").trim()
        return s
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    /** The first {...} object in a reply, or null. */
    fun jsonObjectIn(text: String): JSONObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull()
    }
}
