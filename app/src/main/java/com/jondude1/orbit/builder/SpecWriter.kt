package com.jondude1.orbit.builder

import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.ai.Ai

/** Turns a captured idea into a one-page build spec through the Nexus hub. */
object SpecWriter {

    private val system = """
        You turn a rough idea someone jotted down into a short, practical one-page build spec.
        The builder is a hands-on solo developer who builds with AI coding help (Claude Code).
        Android apps are native Kotlin + Jetpack Compose, sideloaded (not Play Store), and update
        themselves from GitHub Releases. Keep scope to something a first version can ship in a weekend.

        Reply with markdown only, no preamble, in exactly this shape:

        # <Short app or project name, 1-3 words>

        > <One sentence: what it is and who it's for>

        ## Problem
        ## MVP features
        (5-8 bullets, each one concrete and testable)
        ## Screens
        (one bullet per screen: name — what's on it)
        ## Data
        (what gets stored, where; prefer local storage unless sync is essential)
        ## Later, not now
        (3-5 bullets)
        ## First three build steps
        (numbered, tiny)
        ## Open questions
        (only real ones; 0-3 bullets)

        Stay under 450 words. Use the person's own words for the idea where you can.
    """.trimIndent()

    private fun userPrompt(t: Thought): String = buildString {
        appendLine("Kind: ${t.kind.label}")
        appendLine("Idea title: ${t.title}")
        if (t.body.isNotBlank()) appendLine("More from the idea:\n${t.body}")
        if (t.notes.isNotBlank()) appendLine("Notes:\n${t.notes}")
        if (t.nextStep.isNotBlank()) appendLine("Their next step: ${t.nextStep}")
        if (t.visibleTags.isNotEmpty()) appendLine("Tags: ${t.visibleTags.joinToString(", ")}")
        if (t.kind == Kind.APP) appendLine("Target: Android phone and Samsung Galaxy Tab (large screen) friendly.")
    }

    /** Blocking. Call from Dispatchers.IO. Asks the Nexus hub, like the rest of Orbit's AI. */
    fun write(t: Thought, cfg: BuildConfigState = BuildSetup.current): String =
        clean(Ai.ask(system, userPrompt(t), maxTokens = 2000, cfg = cfg).text)

    /** Drop code fences and any "thinking" a local model leaks before the spec. */
    internal fun clean(raw: String): String {
        var s = raw.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        s = s.removePrefix("```markdown").removePrefix("```md").removePrefix("```").removeSuffix("```").trim()
        val h1 = s.indexOf("# ")
        if (h1 > 0 && s.substring(0, h1).isNotBlank() && !s.substring(0, h1).contains("\n#")) s = s.substring(h1)
        if (s.isBlank()) error("The Nexus hub sent back an empty spec")
        return s
    }

    /** The "# Name" line of a spec, if it has one. */
    fun nameFrom(spec: String): String? =
        spec.lineSequence().firstOrNull { it.startsWith("# ") }?.removePrefix("# ")?.trim()?.takeIf { it.isNotBlank() }

    /** Names for the repo, from the spec's title or what the person typed. */
    fun repoName(name: String): String =
        name.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
            .joinToString("") { w -> w.replaceFirstChar { it.uppercase() } }
            .ifBlank { "NewApp" }.take(60)

    /** The "> one-liner" of a spec, if it has one. */
    fun summaryFrom(spec: String): String? =
        spec.lineSequence().firstOrNull { it.startsWith("> ") }?.removePrefix("> ")?.trim()?.takeIf { it.isNotBlank() }
}
