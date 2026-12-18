package com.jondude1.orbit.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Orbit
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.notify.ReviewScheduler
import com.jondude1.orbit.sync.SyncScheduler
import com.jondude1.orbit.update.Updater
import kotlinx.coroutines.launch
import java.time.LocalTime

enum class Dest(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    REVIEW("Review", Icons.Rounded.AutoAwesome),
    LIBRARY("All thoughts", Icons.Rounded.Inventory2),
    HOUSE("House", Icons.Rounded.Cottage),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

class MainActivity : ComponentActivity() {
    private val pendingDest = mutableStateOf<String?>(null)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        ReviewScheduler.schedule(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingDest.value = intent?.getStringExtra("dest")

        if (Build.VERSION.SDK_INT >= 33 && !Settings.getBool("askedNotif") && !ReviewScheduler.canNotify(this)) {
            Settings.putBool("askedNotif", true)
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            OrbitTheme {
                OrbitShell(pendingDest.value, consumeDest = { pendingDest.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("dest")?.let { pendingDest.value = it }
    }

    override fun onStop() {
        super.onStop()
        ThoughtStore.flushAsync()
        SyncScheduler.soon(this)
    }

    override fun onResume() {
        super.onResume()
        SyncScheduler.soon(this, delaySeconds = 1)
        Updater.checkQuietly()
        ReviewScheduler.schedule(this)
    }
}

@Composable
fun OrbitShell(requestedDest: String?, consumeDest: () -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    var dest by rememberSaveable { mutableStateOf(Dest.HOME) }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var librarySelection by rememberSaveable { mutableStateOf<Long?>(null) }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var libraryKindName by rememberSaveable { mutableStateOf<String?>(null) }
    val libraryKind = libraryKindName?.let { Kind.from(it) }
    var reviewSession by rememberSaveable { mutableStateOf(0) }
    var capturing by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val all by ThoughtStore.thoughts.collectAsState()
    val me by Household.me.collectAsState()
    val dueCount = remember(all) { ThoughtStore.due(list = all).size }
    val counts = remember(all) { openCounts(all) }
    // A guest's device (Jenna's) shows the house side and Settings only.
    val dests = if (me.guest) listOf(Dest.HOUSE, Dest.SETTINGS) else Dest.entries
    // Folders open the idea list, which a guest's device doesn't have.
    val folderKinds = if (me.guest) emptyList() else Kind.entries
    LaunchedEffect(me.guest) { if (me.guest && dest !in dests) dest = Dest.HOUSE }

    fun go(d: Dest) {
        if (d == Dest.REVIEW && dest != Dest.REVIEW) reviewSession++
        // "All thoughts" from the menu means every kind, not the last folder opened.
        if (d == Dest.LIBRARY) libraryKindName = null
        dest = if (d in dests) d else Dest.HOUSE
        scope.launch { drawer.close() }
    }

    fun openFolder(k: Kind) {
        librarySelection = null
        go(Dest.LIBRARY)
        libraryKindName = k.name
    }

    fun search(q: String) {
        libraryQuery = q
        if (dest != Dest.LIBRARY && q.isNotEmpty()) go(Dest.LIBRARY)
    }

    LaunchedEffect(requestedDest) {
        when (requestedDest) {
            "review" -> go(Dest.REVIEW)
            "library" -> go(Dest.LIBRARY)
            "house" -> go(Dest.HOUSE)
            "home" -> go(Dest.HOME)
        }
        if (requestedDest != null) consumeDest()
    }

    val navIcon: @Composable (Dest) -> Unit = { d ->
        if (d == Dest.REVIEW && dueCount > 0) {
            BadgedBox(badge = { Badge { Text("$dueCount") } }) { Icon(d.icon, d.label) }
        } else {
            Icon(d.icon, d.label)
        }
    }

    val openSettings: () -> Unit = {
        openId = null
        librarySelection = null
        go(Dest.SETTINGS)
    }

    val title = when (dest) {
        Dest.HOME -> greetingFor(LocalTime.now().hour)
        Dest.REVIEW -> "Orbit review"
        Dest.LIBRARY -> libraryKind?.label ?: "All thoughts"
        Dest.HOUSE -> "House"
        Dest.SETTINGS -> "Settings"
    }
    val subtitle = when (dest) {
        Dest.HOME -> homeSubtitle()
        Dest.LIBRARY -> libraryKind?.let { "${counts[it] ?: 0} open in this folder" }
        else -> null
    }

    val menu: @Composable (Modifier, Boolean) -> Unit = { m, solid ->
        SideMenu(
            dests = dests,
            current = dest,
            selectedKind = libraryKind,
            dueCount = dueCount,
            kinds = folderKinds,
            counts = counts,
            onGo = { d -> librarySelection = null; go(d) },
            onKind = { k -> openFolder(k) },
            modifier = m,
            solid = solid,
        )
    }

    val openMenu: () -> Unit = { scope.launch { drawer.open() } }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }

    val topBar: @Composable () -> Unit = {
        OrbitTopBar(
            title = title,
            subtitle = subtitle,
            wide = wide,
            canSearch = !me.guest,
            query = libraryQuery,
            onQuery = { search(it) },
            onSearch = { go(Dest.LIBRARY) },
            onNew = { capturing = true },
            newLabel = if (me.guest) "New idea" else "New thought",
            onMenu = if (wide) null else openMenu,
        )
    }

    val content: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            topBar()
            UpdateBanner()
            SaveErrorBanner()
            when (dest) {
                Dest.HOME -> HomeScreen(
                    wide = wide,
                    snackbar = snackbar,
                    onReview = { go(Dest.REVIEW) },
                    onOpen = { id -> openId = id },
                    onLibrary = { go(Dest.LIBRARY) },
                    onKind = { k -> openFolder(k) },
                )
                Dest.REVIEW -> androidx.compose.runtime.key(reviewSession) {
                    ReviewScreen(onOpen = { id -> openId = id }, onDone = { go(Dest.HOME) })
                }
                Dest.LIBRARY -> LibraryScreen(
                    wide = wide,
                    selectedId = librarySelection,
                    onSelect = { librarySelection = it },
                    query = libraryQuery,
                    onQuery = { libraryQuery = it },
                    kind = libraryKind,
                    onKind = { libraryKindName = it?.name },
                )
                Dest.HOUSE -> HouseScreen(onOpen = { id -> openId = id })
                Dest.SETTINGS -> SettingsScreen()
            }
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalOpenSettings provides openSettings) {
    OrbitBackdrop(Modifier.fillMaxSize()) {
        if (wide) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                containerColor = Color.Transparent,
            ) { pad ->
                Row(Modifier.fillMaxSize().padding(pad).padding(start = 14.dp, top = 14.dp, bottom = 14.dp)) {
                    menu(Modifier.width(252.dp).fillMaxHeight(), false)
                    Spacer(Modifier.width(14.dp))
                    content(Modifier.weight(1f).fillMaxHeight().padding(end = 14.dp))
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                scrimColor = Color.Black.copy(alpha = 0.55f),
                drawerContent = {
                    menu(
                        Modifier
                            .width(296.dp)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.systemBars)
                            .padding(10.dp),
                        true,
                    )
                },
            ) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbar) },
                    containerColor = Color.Transparent,
                    bottomBar = {
                        NavigationBar(
                            containerColor = OrbitColors.bg.copy(alpha = 0.78f),
                            tonalElevation = 0.dp,
                            modifier = Modifier.drawBehind {
                                drawLine(OrbitColors.glassEdge, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
                            },
                        ) {
                            dests.forEach { d ->
                                NavigationBarItem(
                                    selected = dest == d && (d != Dest.LIBRARY || libraryKind == null),
                                    onClick = { librarySelection = null; go(d) },
                                    icon = { navIcon(d) },
                                    label = { Text(d.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = OrbitColors.amber,
                                        selectedTextColor = OrbitColors.amber,
                                        indicatorColor = OrbitColors.glassSelected,
                                    ),
                                )
                            }
                        }
                    },
                ) { pad ->
                    content(Modifier.fillMaxSize().padding(pad))
                }
            }
        }
    }

    openId?.let { id ->
        if (me.guest) IdeaViewDialog(id) { openId = null } else ThoughtEditorDialog(id) { openId = null }
    }
    if (capturing) {
        CaptureDialog(
            onDismiss = { capturing = false },
            onSaved = { t ->
                capturing = false
                scope.launch { snackbar.showSnackbar("Caught. It'll swing back ${Orbit.whenText(t.surfaceAt)}.") }
            },
        )
    }
    }
}

/**
 * The bar above every screen: its title, a search box and "New thought" on a
 * tablet; the menu, title, search and a plus on a phone.
 */
@Composable
fun OrbitTopBar(
    title: String,
    subtitle: String?,
    wide: Boolean,
    canSearch: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onNew: () -> Unit,
    newLabel: String,
    onMenu: (() -> Unit)?,
) {
    if (wide) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canSearch) {
                Spacer(Modifier.width(16.dp))
                GlassSearchField(query, onQuery, "Search ideas, notes, tags", Modifier.width(300.dp))
            }
            Spacer(Modifier.width(12.dp))
            GlassButton(newLabel, Icons.Rounded.Add, onNew)
        }
    } else {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onMenu != null) {
                IconButton(onClick = onMenu) { Icon(Icons.Rounded.Menu, "Menu and folders") }
            }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canSearch) {
                GlassIconButton(Icons.Rounded.Search, "Search", onSearch)
                Spacer(Modifier.width(8.dp))
            }
            GlassIconButton(Icons.Rounded.Add, newLabel, onNew, tint = OrbitColors.amber)
        }
    }
}
