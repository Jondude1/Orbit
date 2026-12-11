package com.jondude1.orbit.house

/** Small helpers for moving things around the model by hand. */
object Snap {
    /** How close (in inches past touching) a box has to come to a wall before it lines up against it. */
    const val WALL_PULL = 8.0

    /**
     * A box dropped near a wall turns to face into the room and sits flat
     * against it; anywhere else it stays where it was dropped.
     */
    fun box(p: Placed, room: RoomShape): Placed {
        if (p.shape != PlacedShape.BOX || !room.hasOutline) return p
        val walls = room.walls
        val i = walls.indices.minByOrNull { walls[it].distTo(p.at) } ?: return p
        val w = walls[i]
        val gap = w.distTo(p.at) - p.d / 2
        if (gap > WALL_PULL) return p
        val inward = room.inward(i)
        val along = w.closest(p.at)
        // Keep it inside the wall's length.
        val half = p.w / 2
        val t = w.along(along).coerceIn(minOf(half, w.length / 2), maxOf(w.length - half, w.length / 2))
        val onWall = w.a + w.dir * t
        return p.copy(at = onWall + inward * (p.d / 2), turn = Floors.norm(inward.angle - 90.0))
    }

    /** A fixture or opening dropped anywhere lands on the nearest wall. */
    fun onWall(p: Pt, room: RoomShape): Pt {
        val (i, along) = room.snap(p) ?: return p
        val w = room.walls[i]
        return w.a + w.dir * along
    }
}

/** Building an outline from walls measured one after another. */
object Walls {
    /** A wall's length and which way you turn at its end to follow the next one. */
    data class Run(val length: Double, val turnRight: Boolean = true)

    data class Result(val outline: List<Pt>, val gap: Double)

    /**
     * Corners from walking the walls: start at a corner, go along each wall,
     * turn left or right. The last wall closes the shape by itself; [Result.gap]
     * says how far the walk missed its start, which is how far off the
     * measurements are.
     */
    fun outline(runs: List<Run>): Result {
        if (runs.size < 3) return Result(emptyList(), 0.0)
        var at = Pt.ZERO
        var heading = 0.0
        val corners = ArrayList<Pt>()
        for (r in runs) {
            corners += at
            at += Pt(r.length, 0.0).rotated(heading)
            heading += if (r.turnRight) 90.0 else -90.0
        }
        return Result(corners, at.dist(Pt.ZERO))
    }
}
