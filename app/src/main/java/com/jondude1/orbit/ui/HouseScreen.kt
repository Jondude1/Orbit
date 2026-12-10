package com.jondude1.orbit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.item
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.data.Money
import com.jondude1.orbit.data.Orbit
import com.jondude1.orbit.data.ShopItem
import com.jondude1.orbit.data.Shopping
import com.jondude1.orbit.data.ThoughtStore

/** The house side: what to buy across every open physical idea, and the upkeep that comes round. */
@Composable
fun HouseScreen(onOpen: (Long) -> Unit) {
    val all by ThoughtStore.thoughts.collectAsState()
    val groups = remember(all) { Shopping.list(all) }
    val upkeep = remember(all) { Shopping.upkeep(all) }
    val total = Shopping.totalCents(groups)

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Spacer(Modifier.height(24.dp))
            Text("House", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Shopping list", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (total > 0) {
                    Text("about ${Money.text(total)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                if (groups.isEmpty()) "Nothing to buy. Parts you don't own yet on open House, Build, Fix and Gear ideas show up here."
                else "Tick a part once you have it. Prices are the estimates on each card.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        groups.forEach { g ->
            item(key = "store:${g.store.lowercase()}") {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(g.store.ifBlank { "Anywhere" }, Modifier.weight(1f))
                    if (g.totalCents > 0) {
                        Text(
                            Money.text(g.totalCents) + if (g.unpriced > 0) " + ${g.unpriced} unpriced" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
            }
            items(g.items, key = { "part:${it.part.id}" }) { item -> ShopRow(item, onOpen) }
        }
        item {
            Spacer(Modifier.height(28.dp))
            Text("Upkeep and seasons", style = MaterialTheme.typography.titleLarge)
            Text(
                if (upkeep.isEmpty()) "Set \"Best time of year\" or \"Does it come round again\" on a card and it shows up here."
                else "These come back in review when they're due.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        items(upkeep, key = { "upkeep:${it.id}" }) { t ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(t.id) }.padding(vertical = 8.dp)) {
                Text(t.title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    buildList {
                        add("due ${Orbit.whenText(t.surfaceAt)}")
                        if (t.lastDoneAt > 0) add("last done ${Orbit.agoText(t.lastDoneAt)}")
                        if (t.place.isNotBlank()) add(t.place)
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun ShopRow(item: ShopItem, onOpen: (Long) -> Unit) {
    val p = item.part
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(max = 720.dp)) {
        Checkbox(checked = false, onCheckedChange = {
            ThoughtStore.update(item.thoughtId) { t ->
                t.copy(parts = t.parts.map { if (it.id == p.id) it.copy(owned = true) else it })
            }
        })
        Column(Modifier.weight(1f).clickable { onOpen(item.thoughtId) }.padding(vertical = 6.dp)) {
            Text(if (p.quantity > 1) "${p.name} × ${p.quantity}" else p.name, style = MaterialTheme.typography.bodyLarge)
            Text("for ${item.thoughtTitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        p.costCents?.let {
            Text(Money.text(p.toBuyCents), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
