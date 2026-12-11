package com.jondude1.orbit.house

import com.jondude1.orbit.data.Room
import com.jondude1.orbit.data.Thing
import com.jondude1.orbit.data.Thought

/** An idea's object, with the idea it belongs to. */
data class PlacedIdea(val thought: Thought, val placed: Placed)

/** Gathers what the checks need from the house and the ideas, and keeps verdicts current. */
object Model {
    /** Every placed object of an open idea in [roomUid]. */
    fun placedIn(roomUid: String, thoughts: List<Thought>): List<PlacedIdea> =
        thoughts.filter { it.isOpen }.flatMap { t -> t.placements.filter { it.roomUid == roomUid }.map { PlacedIdea(t, it) } }

    /** The room around [placed], with what else is in it and the Zigbee routers on its floor. */
    fun scene(room: Room, thought: Thought, placed: Placed, thoughts: List<Thought>, things: List<Thing>, rooms: List<Room>): Scene {
        val others = buildList {
            placedIn(room.uid, thoughts).filter { it.placed.id != placed.id }.forEach { (t, p) ->
                val fp = p.footprint()
                if (fp.size >= 3) add(Obstacle(if (t.id == thought.id) (p.name.ifBlank { t.title }) else t.title, fp, p.z, p.top, existing = false))
            }
            things.filter { it.deletedAt == 0L && it.roomUid == room.uid }.forEach { th ->
                th.spot?.let { s -> add(Obstacle(th.name, s.footprint(), s.z, s.top, existing = true)) }
            }
        }
        return Scene(
            room = room.shape,
            roomName = room.name,
            others = others,
            routers = routersOn(room.floor, things, thoughts, rooms, except = placed.id),
            toBuyCents = thought.toBuyCents,
            hasCosts = thought.hasCosts,
            partCount = thought.parts.size,
            tools = thought.tools.size,
            steps = thought.steps.size,
            stepsDone = thought.stepsDone,
        )
    }

    /** Zigbee routers on a floor: things marked as routers, and routers that open ideas place. */
    fun routersOn(floor: String, things: List<Thing>, thoughts: List<Thought>, rooms: List<Room>, except: String = ""): List<Router> {
        val onFloor = rooms.filter { it.deletedAt == 0L && it.floor.equals(floor, ignoreCase = true) && it.measured }.associateBy { it.uid }
        val fromThings = things.filter { it.deletedAt == 0L && it.spot?.router == true }.mapNotNull { th ->
            val r = onFloor[th.roomUid] ?: return@mapNotNull null
            Router(th.name, r.shape.toFloor(th.spot!!.at))
        }
        val fromIdeas = thoughts.filter { it.isOpen }.flatMap { t ->
            t.placements.filter { it.effect == Effect.ZIGBEE_ROUTER && it.id != except }.mapNotNull { p ->
                val r = onFloor[p.roomUid] ?: return@mapNotNull null
                Router(p.name.ifBlank { t.title }, r.shape.toFloor(p.center))
            }
        }
        return fromThings + fromIdeas
    }

    /**
     * The verdict to show: the one stored on the object while it still matches
     * the checks, otherwise the app's own call from the checks as they stand.
     */
    fun current(placed: Placed, checks: List<Check>): Verdict {
        val key = Checks.key(checks)
        val stored = placed.verdict
        return if (stored != null && stored.checksKey == key) stored else Checks.verdict(checks, key)
    }

    /**
     * Keeps an AI's call honest: something the app measured as impossible
     * stays a no, whatever the words say.
     */
    fun bounded(ai: Verdict, checks: List<Check>): Verdict {
        val fail = checks.firstOrNull { it.level == Level.FAIL } ?: return ai
        return if (ai.call == Call.NO) ai else ai.copy(call = Call.NO, reason = fail.detail)
    }
}
