package com.jondude1.orbit.builder

/**
 * Orbit no longer makes GitHub repos itself (no token on the device). It hands
 * the finished spec to whoever does, then keeps the link once the repo exists.
 */
object Handoff {
    private val REPO = Regex("^(?:https?://)?(?:www\\.)?github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9._-]+?)(?:\\.git)?/?$")

    /** The message to give whoever creates the repo. */
    fun prompt(repoName: String, spec: String, androidApp: Boolean): String = buildString {
        appendLine("Please create a new public GitHub repo named $repoName for the idea below, then send me its link.")
        appendLine()
        if (androidApp) {
            appendLine("- Put the spec in SPEC.md and build its MVP features, starting with its first three build steps.")
            appendLine("- Native Android: Kotlin and Jetpack Compose, minSdk 26, working on phones and Galaxy Tab large screens.")
            appendLine("- Make it update itself like my other apps: GitHub Actions builds on every push to main and publishes a GitHub Release with a signed APK, one permanent signing key that is never replaced, and an in-app updater that installs the latest release. The repo stays public so the updater can read releases.")
            appendLine("- Keep going until the Actions build passes and the release has an APK.")
        } else {
            appendLine("- Put the spec in SPEC.md with a short README. No code yet.")
            appendLine("- Whatever gets built later must update itself: Android through GitHub Releases and an in-app updater, web through auto-deploy and a reload bar.")
        }
        appendLine()
        appendLine("--- SPEC.md ---")
        append(spec.trim())
    }

    /** Prompt to paste into Claude Code once the repo exists. */
    fun buildPrompt(repoUrl: String): String =
        "Clone $repoUrl and build the app described in SPEC.md. " +
            "Start with the MVP features and the first three build steps. Push to main and keep going until the " +
            "GitHub Actions build passes and the release has an APK."

    /** A GitHub repo link in its plain https form, or null if it isn't one. */
    fun repoUrl(input: String): String? {
        val m = REPO.find(input.trim()) ?: return null
        return "https://github.com/${m.groupValues[1]}/${m.groupValues[2]}"
    }
}
