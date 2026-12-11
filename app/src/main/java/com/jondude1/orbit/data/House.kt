package com.jondude1.orbit.data

import com.jondude1.orbit.house.RoomShape
import com.jondude1.orbit.house.Spot
import org.json.JSONObject

/** The parts of a house that have their own page: what runs through it rather than what's in one room. */
enum class HouseSystem(val label: String) {
    HEATING("Heating and cooling"),
    PLUMBING("Plumbing"),
    ELECTRICAL("Electrical"),
    SOLAR("Solar"),
    NETWORK("Network"),
    SMART_HOME("Smart home"),
    GARAGE_AIR("Garage air");

    companion object {
        fun from(s: String?): HouseSystem? = entries.firstOrNull { it.name == s }
    }
}

/** A room of the house. Rooms read from Home Assistant keep its area id. */
data class Room(
    val uid: String = newId(),
    val name: String,
    val floor: String = "",
    val notes: String = "",
    val haAreaId: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** When it was removed (0 while it's live). Kept so the removal reaches every device. */
    val deletedAt: Long = 0L,
    val fieldTimes: Map<String, Long> = emptyMap(),
    val dirty: Boolean = false,
    /** Its measured shape (empty until measured or scanned). */
    val shape: RoomShape = RoomShape.EMPTY,
) {
    val fromHomeAssistant: Boolean get() = haAreaId.isNotBlank()

    val measured: Boolean get() = shape.hasOutline

    fun syncFields(): JSONObject = JSONObject().apply {
        put("name", name)
        put("floor", floor)
        put("notes", notes)
        put("haAreaId", haAreaId)
        put("createdAt", createdAt)
        put("deleted", deletedAt)
        put("shape", shape.toText())
    }

    companion object {
        fun fromSync(uid: String, o: JSONObject, local: Room?): Room = Room(
            uid = uid,
            name = o.optString("name").ifBlank { local?.name ?: "Room" },
            floor = o.optString("floor"),
            notes = o.optString("notes"),
            haAreaId = o.optString("haAreaId"),
            createdAt = o.optLong("createdAt", local?.createdAt ?: 0L),
            updatedAt = local?.updatedAt ?: 0L,
            deletedAt = o.optLong("deleted", 0L),
            fieldTimes = local?.fieldTimes ?: emptyMap(),
            dirty = local?.dirty ?: false,
            shape = if (o.has("shape")) RoomShape.fromText(o.optString("shape")) else local?.shape ?: RoomShape.EMPTY,
        )
    }
}

/** Something already in the house: an appliance, a sensor, the furnace. */
data class Thing(
    val uid: String = newId(),
    val name: String,
    val roomUid: String = "",
    /** [HouseSystem] name, if it belongs to one. */
    val system: String = "",
    val model: String = "",
    val maker: String = "",
    val notes: String = "",
    val haDeviceId: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long = 0L,
    val fieldTimes: Map<String, Long> = emptyMap(),
    val dirty: Boolean = false,
    /** Where it stands in its room, once placed in the model. */
    val spot: Spot? = null,
) {
    val fromHomeAssistant: Boolean get() = haDeviceId.isNotBlank()

    fun syncFields(): JSONObject = JSONObject().apply {
        put("name", name)
        put("roomUid", roomUid)
        put("system", system)
        put("model", model)
        put("maker", maker)
        put("notes", notes)
        put("haDeviceId", haDeviceId)
        put("createdAt", createdAt)
        put("deleted", deletedAt)
        put("spot", spot?.toText().orEmpty())
    }

    companion object {
        fun fromSync(uid: String, o: JSONObject, local: Thing?): Thing = Thing(
            uid = uid,
            name = o.optString("name").ifBlank { local?.name ?: "Thing" },
            roomUid = o.optString("roomUid"),
            system = o.optString("system"),
            model = o.optString("model"),
            maker = o.optString("maker"),
            notes = o.optString("notes"),
            haDeviceId = o.optString("haDeviceId"),
            createdAt = o.optLong("createdAt", local?.createdAt ?: 0L),
            updatedAt = local?.updatedAt ?: 0L,
            deletedAt = o.optLong("deleted", 0L),
            fieldTimes = local?.fieldTimes ?: emptyMap(),
            dirty = local?.dirty ?: false,
            spot = if (o.has("spot")) Spot.fromText(o.optString("spot")) else local?.spot,
        )
    }
}

/**
 * Field-by-field bookkeeping for sync. Every field remembers when it was last
 * set; when two devices disagree, the newer setting wins for that field only.
 */
object SyncFields {
    private fun text(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        else -> v.toString()
    }

    /** New times after a local edit: fields whose value changed (or are new) get [now]. */
    fun stamp(old: JSONObject?, new: JSONObject, oldTimes: Map<String, Long>, now: Long): Map<String, Long> {
        val times = oldTimes.toMutableMap()
        for (key in new.keys()) {
            if (old == null || !old.has(key) || text(old.opt(key)) != text(new.opt(key)) || key !in times) {
                times[key] = now
            }
        }
        return times
    }

    /** Every field set at [now], for something new or brought back. */
    fun all(fields: JSONObject, now: Long): Map<String, Long> = fields.keys().asSequence().associateWith { now }

    data class Merged(val fields: JSONObject, val times: Map<String, Long>, val changed: Boolean)

    /** Takes each remote field that is at least as new as ours and differs. */
    fun merge(local: JSONObject?, localTimes: Map<String, Long>, remote: JSONObject, remoteTimes: Map<String, Long>): Merged {
        val out = JSONObject(local?.toString() ?: "{}")
        val times = localTimes.toMutableMap()
        var changed = false
        for (key in remote.keys()) {
            val rt = remoteTimes[key] ?: 0L
            val lt = times[key]
            val differs = !out.has(key) || text(out.opt(key)) != text(remote.opt(key))
            if (lt == null || rt > lt || (rt == lt && differs)) {
                if (differs) {
                    out.put(key, remote.opt(key))
                    changed = true
                }
                times[key] = maxOf(rt, lt ?: 0L)
            }
        }
        return Merged(out, times, changed)
    }

    fun timesToJson(times: Map<String, Long>): String = JSONObject().apply { times.forEach { (k, v) -> put(k, v) } }.toString()

    fun timesFromJson(json: String?): Map<String, Long> {
        val o = runCatching { JSONObject(json ?: "{}") }.getOrDefault(JSONObject())
        return o.keys().asSequence().associateWith { o.optLong(it) }
    }

    fun timesFromJson(o: JSONObject?): Map<String, Long> =
        o?.keys()?.asSequence()?.associateWith { o.optLong(it) } ?: emptyMap()
}
