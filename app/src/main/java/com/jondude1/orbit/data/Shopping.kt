package com.jondude1.orbit.data

/** One thing to buy, and the idea it's for. */
data class ShopItem(val thoughtId: Long, val thoughtTitle: String, val part: Part)

/** Everything to buy at one store. [store] is blank for "anywhere". */
data class ShopGroup(val store: String, val items: List<ShopItem>) {
    val totalCents: Long get() = items.sumOf { it.part.toBuyCents }
    val unpriced: Int get() = items.count { it.part.costCents == null }
}

/**
 * The house's shopping list: parts not yet owned on open physical ideas.
 * Suggestions AI made but nobody kept stay off the list.
 */
object Shopping {
    fun list(thoughts: List<Thought>): List<ShopGroup> {
        val items = thoughts
            .filter { it.isOpen && it.hasPhysical }
            .sortedWith(compareByDescending<Thought> { it.status == Status.ACTIVE }.thenByDescending { it.spark })
            .flatMap { t ->
                t.parts.filter { !it.owned && !it.suggested && it.name.isNotBlank() }
                    .map { ShopItem(t.id, t.title, it) }
            }
        return items.groupBy { it.part.store.trim().lowercase() }
            .map { (_, group) -> ShopGroup(group.first().part.store.trim(), group) }
            .sortedWith(compareBy<ShopGroup> { it.store.isBlank() }.thenBy { it.store.lowercase() })
    }

    fun totalCents(groups: List<ShopGroup>): Long = groups.sumOf { it.totalCents }

    /** Repeating upkeep and seasonal ideas, soonest first. */
    fun upkeep(thoughts: List<Thought>): List<Thought> =
        thoughts.filter { it.isOpen && (it.repeats || it.season != Season.NONE) }.sortedBy { it.surfaceAt }
}
