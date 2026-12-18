package com.jondude1.orbit.builder

import android.content.Context
import com.jondude1.orbit.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HandoffTest {
    private val spec = "# Dog Walks\n\n> Logs walks for two.\n\n## MVP features\n- Start a walk"

    @Test fun repoLinksAreRecognised() {
        assertEquals("https://github.com/Jondude1/DogWalks", Handoff.repoUrl("https://github.com/Jondude1/DogWalks"))
        assertEquals("https://github.com/Jondude1/DogWalks", Handoff.repoUrl(" github.com/Jondude1/DogWalks.git/ "))
        assertEquals("https://github.com/Jondude1/dog-walks", Handoff.repoUrl("http://www.github.com/Jondude1/dog-walks"))
        assertNull(Handoff.repoUrl("https://github.com/Jondude1"))
        assertNull(Handoff.repoUrl("https://github.com/Jondude1/DogWalks/issues"))
        assertNull(Handoff.repoUrl("https://gitlab.com/Jondude1/DogWalks"))
        assertNull(Handoff.repoUrl("Dog Walks"))
    }

    @Test fun repoNameComesFromTheAppName() {
        assertEquals("DogWalks", SpecWriter.repoName("dog walks!"))
        assertEquals("NewApp", SpecWriter.repoName("  ?? "))
    }

    @Test fun handOffCarriesTheSpecAndTheUpdateRules() {
        val p = Handoff.prompt("DogWalks", spec, androidApp = true)
        assertTrue(p.contains("repo named DogWalks"))
        assertTrue(p.contains("updater"))
        assertTrue(p.contains("permanent signing key"))
        assertTrue(p.endsWith(spec))
        val plain = Handoff.prompt("DogWalks", spec, androidApp = false)
        assertTrue(plain.contains("No code yet"))
        assertFalse(plain.contains("Jetpack Compose"))
    }

    @Test fun oldKeysAreClearedAndOnlyTheHubRemains() {
        val context = RuntimeEnvironment.getApplication() as Context
        Settings.init(context)
        Settings.putString("build.claudeKey", "secret")
        Settings.putString("build.githubToken", "secret")
        Settings.putString("build.localUrl", "http://old")
        BuildSetup.init()
        BuildSetup.RETIRED_KEYS.forEach { assertFalse(it, Settings.has(it)) }
        assertEquals(BuildConfigState.DEFAULT_HUB_URL, BuildSetup.current.hubUrl)
        assertTrue(BuildSetup.current.aiReady)

        BuildSetup.update { it.copy(hubUrl = " http://nexus:8765 ") }
        BuildSetup.init()
        assertEquals("http://nexus:8765", BuildSetup.current.hubUrl)

        BuildSetup.update { it.copy(hubUrl = "") }
        BuildSetup.init()
        assertFalse(BuildSetup.current.aiReady)
        BuildSetup.update { it.copy(hubUrl = BuildConfigState.DEFAULT_HUB_URL) }
    }

    @Test fun aSavedOldSyncDefaultMovesToTheNewPort() {
        val context = RuntimeEnvironment.getApplication() as Context
        Settings.init(context)
        assertTrue(BuildConfigState.DEFAULT_SYNC_URL.endsWith(":8767"))

        // Saved by an earlier version, which wrote the old default whenever Settings changed.
        Settings.putString("sync.url", "http://100.65.202.81:8766")
        BuildSetup.init()
        assertEquals(BuildConfigState.DEFAULT_SYNC_URL, BuildSetup.current.syncUrl)
        BuildSetup.init()
        assertEquals(BuildConfigState.DEFAULT_SYNC_URL, BuildSetup.current.syncUrl)

        // An address Jon typed himself stays as he set it.
        BuildSetup.update { it.copy(syncUrl = "http://nexus:9000") }
        BuildSetup.init()
        assertEquals("http://nexus:9000", BuildSetup.current.syncUrl)

        BuildSetup.update { it.copy(syncUrl = BuildConfigState.DEFAULT_SYNC_URL) }
    }
}
