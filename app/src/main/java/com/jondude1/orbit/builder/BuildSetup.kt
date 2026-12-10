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
        const val DEFAULT_SYNC_URL = "http://100.65.202.81:8766"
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
            syncUrl = if (Settings.has(SYNC_KEY)) Settings.getString(SYNC_KEY) else BuildConfigState.DEFAULT_SYNC_URL,
        )
    }

    fun update(block: (BuildConfigState) -> BuildConfigState) {
        val s = block(_state.value)
        _state.value = s
        Settings.putString(HUB_KEY, s.hubUrl.trim())
        Settings.putString(SYNC_KEY, s.syncUrl.trim())
    }
}
