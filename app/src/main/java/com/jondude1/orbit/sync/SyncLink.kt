package com.jondude1.orbit.sync

import com.jondude1.orbit.builder.HttpError
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** How Orbit talks to its sync service on Nexus. An interface so tests can stand in for Nexus. */
interface SyncLink {
    fun post(path: String, body: JSONObject): JSONObject
    fun hasMedia(name: String): Boolean
    fun putMedia(name: String, file: File)
    fun getMedia(name: String, into: File)
}

/** The real link: plain HTTP over Tailscale to the Orbit sync service. Blocking; call from Dispatchers.IO. */
class HttpSyncLink(baseUrl: String) : SyncLink {
    private val base = baseUrl.trim().trimEnd('/')

    private fun open(path: String, method: String): HttpURLConnection =
        (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 120_000
        }

    private fun fail(c: HttpURLConnection, code: Int): Nothing {
        val text = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull()
        throw HttpError(code, msg?.takeIf { it.isNotBlank() } ?: "HTTP $code")
    }

    override fun post(path: String, body: JSONObject): JSONObject {
        val c = open(path, "POST")
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) fail(c, code)
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            c.disconnect()
        }
    }

    override fun hasMedia(name: String): Boolean {
        val c = open("/orbit/media/$name", "HEAD")
        try {
            return when (val code = c.responseCode) {
                200 -> true
                404 -> false
                else -> fail(c, code)
            }
        } finally {
            c.disconnect()
        }
    }

    override fun putMedia(name: String, file: File) {
        val c = open("/orbit/media/$name", "PUT")
        try {
            c.doOutput = true
            c.setFixedLengthStreamingMode(file.length())
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
            val code = c.responseCode
            if (code !in 200..299) fail(c, code)
        } finally {
            c.disconnect()
        }
    }

    override fun getMedia(name: String, into: File) {
        val c = open("/orbit/media/$name", "GET")
        try {
            val code = c.responseCode
            if (code !in 200..299) fail(c, code)
            val part = File(into.parentFile, into.name + ".part")
            c.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
            if (!part.renameTo(into)) {
                part.delete()
                throw IOException("Couldn't save ${into.name}")
            }
        } finally {
            c.disconnect()
        }
    }
}
