package com.jondude1.orbit.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ShoppingTest {
    private fun t(id: Long, kind: Kind, status: Status, vararg parts: Part, spark: Int = 1) =
        Thought(id = id, text = "Idea $id", kind = kind, status = status, spark = spark, parts = parts.toList(), createdAt = 0, updatedAt = 0, surfaceAt = 0)

    @Test fun listsWhatStillNeedsBuyingByStore() {
        val list = Shopping.list(listOf(
            t(1, Kind.HOUSE, Status.ORBITING,
                Part(name = "Sensor", quantity = 2, costCents = 1000, store = "amazon"),
                Part(name = "Screws", owned = true),
                Part(name = "Maybe bracket", suggested = true),
                Part(name = "")),
            t(2, Kind.BUILD, Status.ACTIVE, Part(name = "PETG", costCents = 2200, store = "Amazon"), Part(name = "Glue")),
            t(3, Kind.FIX, Status.DONE, Part(name = "Old part", costCents = 500)),
        ))
        assertEquals(listOf("Amazon", ""), list.map { it.store })
        // The idea in motion comes first within a store.
        assertEquals(listOf("PETG", "Sensor"), list[0].items.map { it.part.name })
        assertEquals(4200L, list[0].totalCents)
        assertEquals(listOf("Glue"), list[1].items.map { it.part.name })
        assertEquals(1, list[1].unpriced)
        assertEquals(4200L, Shopping.totalCents(list))
    }

    @Test fun upkeepListsRepeatingAndSeasonalSoonestFirst() {
        val a = t(1, Kind.FIX, Status.ORBITING).copy(repeatDays = 90, surfaceAt = 50)
        val b = t(2, Kind.HOUSE, Status.ORBITING).copy(season = Season.SPRING, surfaceAt = 10)
        val c = t(3, Kind.HOUSE, Status.ORBITING)
        val d = t(4, Kind.FIX, Status.RELEASED).copy(repeatDays = 30)
        assertEquals(listOf(2L, 1L), Shopping.upkeep(listOf(a, b, c, d)).map { it.id })
    }
}
