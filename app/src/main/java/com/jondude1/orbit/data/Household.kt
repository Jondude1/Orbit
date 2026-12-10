package com.jondude1.orbit.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Who this device belongs to, as Nexus said on the last sync. The owner sees
 * all of Orbit; a guest (Jenna) sees the house side and can add ideas to it.
 * Until the first sync, a device counts as the owner's.
 */
object Household {
    const val OWNER = "owner"
    const val GUEST = "guest"
    private const val NAME_KEY = "sync.name"
    private const val ROLE_KEY = "sync.role"

    data class Me(val name: String = "", val role: String = "") {
        val guest: Boolean get() = role == GUEST
    }

    private val _me = MutableStateFlow(Me())
    val me: StateFlow<Me> = _me
    val isGuest: Boolean get() = _me.value.guest

    /** Call after Settings.init. */
    fun init() {
        _me.value = Me(Settings.getString(NAME_KEY), Settings.getString(ROLE_KEY))
    }

    /** For tests and for what Nexus reports. Saved only when Settings is ready. */
    fun set(name: String, role: String, save: Boolean = true) {
        val me = Me(name.trim(), role.trim())
        if (me == _me.value) return
        _me.value = me
        if (save) {
            Settings.putString(NAME_KEY, me.name)
            Settings.putString(ROLE_KEY, me.role)
        }
    }
}
