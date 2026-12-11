package com.jondude1.orbit.ai

import com.jondude1.orbit.house.Call
import com.jondude1.orbit.house.Check
import com.jondude1.orbit.house.Checks
import com.jondude1.orbit.house.Length
import com.jondude1.orbit.house.Model
import com.jondude1.orbit.house.Placed
import com.jondude1.orbit.house.PlacedShape
import com.jondude1.orbit.house.Verdict
import com.jondude1.orbit.data.Thought

/**
 * Judge: turns the app's measured checks into a short verdict. The numbers
 * come from the model; AI only weighs them and says the one thing that
 * matters most.
 */
object Judge {
    val system = """
        You judge a home project idea that has been placed in a measured 3D model of a room.
        The measurements below were computed by the app and are correct; never change or
        question them, and never invent new measurements. Weigh them like a practical
        homeowner would: a measured problem that can't work is a no, a worry that has an
        easy fix is a maybe, and an idea that fits and works is a yes.

        Reply with JSON only, no other text, in exactly this shape:
        {"call": "yes" or "maybe" or "no", "reason": "one plain sentence with the one reason that matters most"}
    """.trimIndent()

    fun prompt(t: Thought, p: Placed, roomName: String, checks: List<Check>): String = buildString {
        appendLine("Idea: ${t.title}")
        if (t.body.isNotBlank()) appendLine("More: ${t.body.take(600)}")
        appendLine("Room: ${roomName.ifBlank { "unnamed" }}")
        val what = p.name.ifBlank { t.title }
        when (p.shape) {
            PlacedShape.BOX -> appendLine("Object: $what, ${Length.text(p.w)} wide, ${Length.text(p.d)} deep, ${Length.text(p.h)} tall, ${Length.text(p.z)} off the floor.")
            PlacedShape.LINE -> appendLine("Object: $what, a run along the floor or wall.")
            PlacedShape.AREA -> appendLine("Object: $what, an area on the floor.")
        }
        if (p.effect.hasCone) appendLine("It's a ${p.effect.label.lowercase()} reaching ${Length.feet(p.range)} across ${p.spread.toInt()} degrees.")
        appendLine("Measured checks:")
        checks.forEach { appendLine("- ${it.name} (${it.level.name.lowercase()}): ${it.detail}") }
    }

    fun parse(text: String, checksKey: String, source: String, now: Long = System.currentTimeMillis()): Verdict? {
        val o = Ai.jsonObjectIn(text) ?: return null
        val call = Call.from(o.optString("call")) ?: return null
        val reason = o.optString("reason").trim().lineSequence().firstOrNull().orEmpty().take(240)
        if (reason.isBlank()) return null
        return Verdict(call, reason, source, checksKey, now)
    }

    /** Blocking. Asks the Nexus hub; falls back to nothing (the caller keeps the measured call). */
    fun judge(t: Thought, p: Placed, roomName: String, checks: List<Check>): Verdict {
        val key = Checks.key(checks)
        val answer = Ai.ask(system, prompt(t, p, roomName, checks), maxTokens = 300, good = { parse(it, key, "") != null })
        return Model.bounded(parse(answer.text, key, answer.source)!!, checks)
    }
}
