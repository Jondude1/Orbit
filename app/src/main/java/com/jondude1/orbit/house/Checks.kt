package com.jondude1.orbit.house

import java.security.MessageDigest
import kotlin.math.roundToInt

enum class Level { OK, INFO, CONCERN, FAIL }

/** One measured check on a placed idea. [detail] is a plain sentence a person can act on. */
data class Check(val name: String, val level: Level, val detail: String)

/** Something already in the room, for clash checks. */
data class Obstacle(val name: String, val footprint: List<Pt>, val z: Double, val top: Double, val existing: Boolean)

/** A Zigbee router somewhere on the same floor, already turned into floor-plan inches. */
data class Router(val name: String, val atFloor: Pt)

/**
 * Everything the checks need to know about the room around a placed object.
 * Positions are in the room's own inches, except [routers], which are on the floor's plan.
 */
data class Scene(
    val room: RoomShape,
    val roomName: String = "",
    val others: List<Obstacle> = emptyList(),
    val routers: List<Router> = emptyList(),
    val toBuyCents: Long = 0L,
    val hasCosts: Boolean = false,
    val partCount: Int = 0,
    val tools: Int = 0,
    val steps: Int = 0,
    val stepsDone: Int = 0,
)

/**
 * The app's side of judging an idea: clearances, distances, coverage and
 * lengths, all computed from the model. AI only ever turns these into words.
 */
object Checks {
    const val WALKWAY = 30.0
    const val ZIGBEE_GOOD = 30.0 * 12
    const val ZIGBEE_FAR = 50.0 * 12

    fun run(p: Placed, s: Scene): List<Check> {
        val room = s.room
        if (!room.hasOutline) return listOf(Check("Room", Level.CONCERN, "This room has no measurements yet, so nothing can be checked. Measure or scan it first."))
        return buildList {
            add(fit(p, room))
            doors(p, room)?.let(::add)
            windows(p, room)?.let(::add)
            walkway(p, s)?.let(::add)
            power(p, room)?.let(::add)
            reach(p, room)?.let(::add)
            zigbee(p, s)?.let(::add)
            clashes(p, s)?.let(::add)
            cost(s)?.let(::add)
        }
    }

    fun fit(p: Placed, room: RoomShape): Check {
        val name = "Fit"
        return when (p.shape) {
            PlacedShape.LINE -> {
                if (p.points.size < 2) return Check(name, Level.CONCERN, "The line needs at least two points.")
                val len = Geo.polylineLength(p.points)
                val outside = p.points.count { !Geo.contains(room.outline, it, tol = 1.0) }
                if (outside > 0) Check(name, Level.FAIL, "Part of the run goes outside the room's walls.")
                else Check(name, Level.OK, "The run is ${Length.text(len)} long.")
            }
            else -> {
                val fp = p.footprint()
                if (fp.size < 3) return Check(name, Level.CONCERN, "It needs an outline to check.")
                when {
                    !Geo.inside(fp, room.outline) -> Check(name, Level.FAIL, "It sticks through a wall where it is now.")
                    p.shape == PlacedShape.BOX && p.top > room.ceiling + 0.25 ->
                        Check(name, Level.FAIL, "At ${Length.text(p.top)} tall it's higher than the ${Length.text(room.ceiling)} ceiling.")
                    p.shape == PlacedShape.AREA -> Check(name, Level.OK, "It fits, covering ${Length.sqft(Geo.area(fp))}.")
                    else -> {
                        val gap = room.walls.minOf { w -> fp.minOf { w.distTo(it) } }
                        val head = room.ceiling - p.top
                        val tight = p.shape == PlacedShape.BOX && p.z == 0.0 && head in 0.0..1.0
                        if (tight) Check(name, Level.CONCERN, "It fits with ${Length.text(head)} to spare under the ceiling, too tight to stand it up. Check with a tape.")
                        else Check(name, Level.OK, "It fits, ${Length.text(gap)} from the nearest wall.")
                    }
                }
            }
        }
    }

    /** Doors that would hit it as they open, and doorways it blocks. */
    fun doors(p: Placed, room: RoomShape): Check? {
        val fp = p.footprint()
        val doors = room.openings.filter { it.kind != OpeningKind.WINDOW }
        if (doors.isEmpty()) return null
        if (p.shape == PlacedShape.LINE) {
            val crosses = doors.count { o ->
                val pass = room.passage(o) ?: return@count false
                p.points.zipWithNext().any { (a, b) ->
                    val seg = Seg(a, b)
                    Geo.edges(pass).any { Geo.intersects(seg, it) } || Geo.contains(pass, seg.mid, tol = -1.0)
                }
            }
            return if (crosses > 0) Check("Doors", Level.CONCERN, "The run crosses a doorway on the floor, which is a trip spot.")
            else Check("Doors", Level.OK, "The run stays clear of the doorways.")
        }
        if (fp.size < 3 || p.z >= 84.0) return Check("Doors", Level.OK, "It's above the doors, out of their way.")
        for (o in doors) {
            val swing = room.swingArea(o)
            if (swing != null && Geo.overlaps(fp, swing) && p.z < o.height) {
                return Check("Doors", Level.FAIL, "The ${o.kind.label.lowercase()} on wall ${o.wall + 1} would hit it as it opens.")
            }
            val pass = room.passage(o)
            if (pass != null && Geo.overlaps(fp, pass) && p.z < 80.0) {
                return Check("Doors", Level.FAIL, "It blocks the way through the ${o.kind.label.lowercase()} on wall ${o.wall + 1}.")
            }
        }
        return Check("Doors", Level.OK, "Every door opens fully and the doorways stay clear.")
    }

    /** Something tall in front of a window. */
    fun windows(p: Placed, room: RoomShape): Check? {
        if (p.shape != PlacedShape.BOX) return null
        val windows = room.openings.filter { it.kind == OpeningKind.WINDOW }
        if (windows.isEmpty()) return null
        val fp = p.footprint()
        for (o in windows) {
            val e = room.ends(o) ?: continue
            val near = fp.any { e.distTo(it) < 8.0 } || Geo.edges(fp).any { Geo.intersects(it, e) }
            val covers = p.top > o.sill + 2 && p.z < o.sill + o.height
            if (near && covers) return Check("Windows", Level.CONCERN, "It stands in front of the window on wall ${o.wall + 1}, above its sill.")
        }
        return Check("Windows", Level.OK, "The windows stay clear.")
    }

    /** Room to use it, and walking room past it. */
    fun walkway(p: Placed, s: Scene): Check? {
        val fa = p.frontArea() ?: return null
        val room = s.room
        if (!Geo.inside(fa, room.outline)) return Check("Walkway", Level.CONCERN, "There isn't ${Length.text(p.front)} in front of it to use it; a wall is in the way.")
        val blocker = s.others.firstOrNull { it.z < 60.0 && Geo.overlaps(fa, it.footprint) }
        if (blocker != null) return Check("Walkway", Level.CONCERN, "${blocker.name} is in the ${Length.text(p.front)} it needs in front.")
        for (o in room.openings) {
            val swing = room.swingArea(o) ?: continue
            if (Geo.overlaps(fa, swing)) return Check("Walkway", Level.CONCERN, "A door swings through the space in front of it.")
        }
        return Check("Walkway", Level.OK, "It has ${Length.text(p.front)} clear in front.")
    }

    /** The nearest outlet and whether its cord reaches. */
    fun power(p: Placed, room: RoomShape): Check? {
        if (!p.needsPower) return null
        val outlets = room.fixtures.filter { it.kind == FixtureKind.OUTLET }
        if (outlets.isEmpty()) return Check("Power", Level.CONCERN, "No outlets are marked in this room yet, so I can't tell if it reaches one.")
        val from = if (p.shape == PlacedShape.BOX) p.footprint() + p.at else p.points.ifEmpty { listOf(p.center) }
        val plugZ = if (p.shape == PlacedShape.BOX) p.z else 0.0
        val best = outlets.minByOrNull { o -> cordTo(from, plugZ, o) }!!
        val need = cordTo(from, plugZ, best)
        return when {
            need <= p.cord -> Check("Power", Level.OK, "An outlet is ${Length.text(need)} away by the wall, within its ${Length.text(p.cord)} cord.")
            need <= p.cord + 72 -> Check("Power", Level.CONCERN, "The nearest outlet is ${Length.text(need)} away, past its ${Length.text(p.cord)} cord. It needs an extension or a new outlet.")
            else -> Check("Power", Level.FAIL, "The nearest outlet is ${Length.text(need)} away. It needs a new outlet or a wire run.")
        }
    }

    /** Cord length: across the floor to under the outlet, plus up or down to it. */
    private fun cordTo(from: List<Pt>, z: Double, o: Fixture): Double {
        val flat = from.minOf { it.dist(o.at) }
        return flat + kotlin.math.abs(z - o.z.coerceAtLeast(0.0))
    }

    /** What a camera, sensor or light covers, measured on a grid across the floor. */
    fun reach(p: Placed, room: RoomShape): Check? {
        if (!p.effect.hasCone || p.range <= 0) return null
        val grid = Geo.grid(room.outline, 6.0)
        if (grid.isEmpty()) return null
        val src = p.source
        val half = p.spread / 2
        val seen = grid.count { g ->
            val d = g.dist(src)
            d <= p.range && kotlin.math.abs(Geo.turn(p.facing, (g - src).angle)) <= half && Geo.sees(room.outline, src, g)
        }
        val pct = (seen * 100.0 / grid.size).roundToInt()
        val doors = room.openings.filter { it.kind != OpeningKind.WINDOW }
        val doorsSeen = doors.count { o ->
            val c = room.center(o) ?: return@count false
            val inside = c + room.inward(o.wall) * 6.0
            inside.dist(src) <= p.range && kotlin.math.abs(Geo.turn(p.facing, (inside - src).angle)) <= half && Geo.sees(room.outline, src, inside)
        }
        val what = when (p.effect) {
            Effect.CAMERA -> "sees"
            Effect.LIGHT -> "lights"
            else -> "covers"
        }
        val doorText = if (doors.isEmpty()) "" else " and $doorsSeen of ${doors.size} doorways"
        val text = "It $what $pct% of the floor$doorText."
        val weak = pct < 35 || (p.effect != Effect.LIGHT && doors.isNotEmpty() && doorsSeen == 0)
        return Check("Reach", if (weak) Level.CONCERN else Level.OK, text)
    }

    /** How far a Zigbee device is from the nearest router on the same floor. */
    fun zigbee(p: Placed, s: Scene): Check? {
        if (p.effect != Effect.ZIGBEE) return null
        if (s.routers.isEmpty()) return Check("Zigbee", Level.CONCERN, "No Zigbee router is placed on this floor yet, so its signal can't be judged.")
        val here = s.room.toFloor(p.center)
        val best = s.routers.minByOrNull { it.atFloor.dist(here) }!!
        val d = best.atFloor.dist(here)
        val text = "${best.name} is ${Length.feet(d)} away in a straight line."
        return when {
            d <= ZIGBEE_GOOD -> Check("Zigbee", Level.OK, text)
            d <= ZIGBEE_FAR -> Check("Zigbee", Level.CONCERN, "$text Walls between may weaken it; a router closer would help.")
            else -> Check("Zigbee", Level.FAIL, "$text That's likely too far without a router in between.")
        }
    }

    /** Overlap with what's already in the room and with other open ideas. */
    fun clashes(p: Placed, s: Scene): Check? {
        val fp = p.footprint()
        val lineSegs = if (p.shape == PlacedShape.LINE) p.points.zipWithNext().map { Seg(it.first, it.second) } else emptyList()
        if (fp.size < 3 && lineSegs.isEmpty()) return null
        val zLo = if (p.shape == PlacedShape.LINE) 0.0 else p.z
        val zHi = if (p.shape == PlacedShape.LINE) 1.0 else p.top
        val hits = s.others.filter { o ->
            val heights = zLo < o.top && o.z < zHi
            val floor = if (fp.size >= 3) Geo.overlaps(fp, o.footprint)
            else lineSegs.any { seg -> Geo.edges(o.footprint).any { Geo.crossesInside(seg, it) } || Geo.contains(o.footprint, seg.mid, tol = -1.0) }
            heights && floor
        }
        val existing = hits.firstOrNull { it.existing }
        val idea = hits.firstOrNull { !it.existing }
        return when {
            existing != null && p.shape == PlacedShape.LINE -> Check("Clashes", Level.CONCERN, "The run passes under or through ${existing.name}.")
            existing != null -> Check("Clashes", Level.FAIL, "It runs into ${existing.name}, which is already there.")
            idea != null -> Check("Clashes", Level.CONCERN, "It overlaps another open idea, ${idea.name}.")
            s.others.isEmpty() -> Check("Clashes", Level.OK, "Nothing else is placed in this room yet.")
            else -> Check("Clashes", Level.OK, "It doesn't touch anything else in the room.")
        }
    }

    fun cost(s: Scene): Check? {
        if (s.partCount == 0 && s.steps == 0) return null
        val money = if (s.hasCosts) "about ${money(s.toBuyCents)} left to buy" else "no prices yet"
        val work = when {
            s.steps == 0 -> ""
            s.stepsDone > 0 -> ", ${s.stepsDone} of ${s.steps} steps done"
            else -> ", ${s.steps} steps"
        }
        val tools = if (s.tools > 0) ", ${s.tools} tools" else ""
        return Check("Cost and effort", Level.INFO, "${s.partCount} parts, $money$work$tools.")
    }

    private fun money(cents: Long): String = com.jondude1.orbit.data.Money.text(cents).ifBlank { "$0" }

    /** The app's own call from the checks: a no for anything that can't work, a maybe for a worry. */
    fun verdict(checks: List<Check>, key: String = key(checks), now: Long = System.currentTimeMillis()): Verdict {
        val fail = checks.firstOrNull { it.level == Level.FAIL }
        val concern = checks.firstOrNull { it.level == Level.CONCERN }
        return when {
            fail != null -> Verdict(Call.NO, fail.detail, SOURCE, key, now)
            concern != null -> Verdict(Call.MAYBE, concern.detail, SOURCE, key, now)
            else -> Verdict(Call.YES, "It fits and nothing measured is in its way.", SOURCE, key, now)
        }
    }

    const val SOURCE = "Measured"

    /** A short fingerprint of the checks, so a verdict knows when it's out of date. */
    fun key(checks: List<Check>): String {
        val text = checks.joinToString("|") { "${it.name}:${it.level}:${it.detail}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
