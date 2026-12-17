package com.jondude1.orbit.builder

import com.jondude1.orbit.data.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where Orbit's AI lives. Only an address: no keys or tokens are kept on the
 * device. The Nexus hub holds the secrets and picks who answers (Hermes first,
 * then the Nexus brain).
 */
data class BuildConfigState(
    val hubUrl: String = DEFAULT_HUB_URL,
    /** Orbit's own sync service on Nexus, which keeps the Pixel and the Tab in step. */
    val syncUrl: String = DEFAULT_SYNC_URL,
) {
    val aiReady: Boolean get() = hubUrl.isNotBlank()
    val syncReady: Boolean get() = syncUrl.isNotBlank()

    companion object {
        /** Nexus over Tailscale. Editable in Settings. */
        const val DEFAULT_HUB_URL = "http://100.65.202.81:8765"
        /** Port 8767: 8766 on Nexus belongs to the Life OS service. */
        const val DEFAULT_SYNC_URL = "http://100.65.202.81:8767"

        /** Sync addresses earlier versions used as their default. A device that saved one moves to the new default. */
        internal val OLD_DEFAULT_SYNC_URLS = setOf("http://100.65.202.81:8766")
    }
}

object BuildSetup {
    private const val HUB_KEY = "build.hubUrl"
    private const val SYNC_KEY = "sync.url"

    /** Keys and addresses earlier versions kept. Cleared on start so no secret stays on the device. */
    internal val RETIRED_KEYS = arrayOf(
        "build.provider", "build.claudeKey", "build.claudeModel",
        "build.localUrl", "build.localModel", "build.githubToken",
    )

    private val _state = MutableStateFlow(BuildConfigState())
    val state: StateFlow<BuildConfigState> = _state
    val current: BuildConfigState get() = _state.value

    /** Call after Settings.init. */
    fun init() {
        Settings.remove(*RETIRED_KEYS)
        _state.value = BuildConfigState(
            hubUrl = if (Settings.has(HUB_KEY)) Settings.getString(HUB_KEY) else BuildConfigState.DEFAULT_HUB_URL,
            syncUrl = savedSyncUrl(),
        )
    }

    /** The saved sync address, or the default when none is saved or the saved one was an earlier default. */
    private fun savedSyncUrl(): String {
        if (!Settings.has(SYNC_KEY)) return BuildConfigState.DEFAULT_SYNC_URL
        val saved = Settings.getString(SYNC_KEY)
        if (saved.trim().trimEnd('/') in BuildConfigState.OLD_DEFAULT_SYNC_URLS) {
            Settings.putString(SYNC_KEY, BuildConfigState.DEFAULT_SYNC_URL)
            return BuildConfigState.DEFAULT_SYNC_URL
        }
        return saved
    }

    fun update(block: (BuildConfigState) -> BuildConfigState) {
        val s = block(_state.value)
        _state.value = s
        Settings.putString(HUB_KEY, s.hubUrl.trim())
        Settings.putString(SYNC_KEY, s.syncUrl.trim())
    }
}
