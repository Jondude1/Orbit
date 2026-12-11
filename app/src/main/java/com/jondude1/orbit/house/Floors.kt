package com.jondude1.orbit.house

/** Lining rooms up into a floor plan. */
object Floors {
    /**
     * Where [moving] has to sit on the floor plan so its opening [movingDoor]
     * meets [fixed]'s opening [fixedDoor]: the two doorways share a middle and
     * the rooms end up on opposite sides of it. Returns the moved room's shape
     * with its new place, or null when either opening isn't on a wall.
     */
    fun join(fixed: RoomShape, fixedDoor: Opening, moving: RoomShape, movingDoor: Opening): RoomShape? {
        val a = fixed.center(fixedDoor) ?: return null
        val b = moving.center(movingDoor) ?: return null
        val aIn = fixed.inward(fixedDoor.wall).rotated(fixed.turn)
        val bIn = moving.inward(movingDoor.wall)
        if (aIn == Pt.ZERO || bIn == Pt.ZERO) return null
        // The moving room's inward direction has to point the opposite way to the fixed room's.
        val turn = norm((aIn * -1.0).angle - bIn.angle)
        val aFloor = fixed.toFloor(a)
        val origin = aFloor - b.rotated(turn)
        return moving.copy(origin = origin, turn = turn)
    }

    /** Every room's outline on the floor's plan. */
    fun outlines(rooms: List<Pair<String, RoomShape>>): List<Pair<String, List<Pt>>> =
        rooms.filter { it.second.hasOutline }.map { (uid, s) -> uid to s.outline.map(s::toFloor) }

    /** Rooms that overlap on the plan by more than [slack] inches, which usually means a join went wrong. */
    fun overlapping(rooms: List<Pair<String, RoomShape>>, slack: Double = 6.0): List<Pair<String, String>> {
        val shrunk = outlines(rooms).map { (uid, poly) ->
            val c = Geo.centroid(poly)
            uid to poly.map { p -> p + (c - p).unit() * slack }
        }
        val out = ArrayList<Pair<String, String>>()
        for (i in shrunk.indices) for (j in i + 1 until shrunk.size) {
            if (Geo.overlaps(shrunk[i].second, shrunk[j].second)) out += shrunk[i].first to shrunk[j].first
        }
        return out
    }

    fun norm(deg: Double): Double {
        var d = deg % 360.0
        if (d < 0) d += 360.0
        return if (d >= 359.9999) 0.0 else d
    }
}
