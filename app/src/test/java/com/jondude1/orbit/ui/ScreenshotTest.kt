package com.jondude1.orbit.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.data.HouseStore
import com.jondude1.orbit.data.Household
import com.jondude1.orbit.data.Kind
import com.jondude1.orbit.data.Settings
import com.jondude1.orbit.data.Status
import com.jondude1.orbit.data.Thought
import com.jondude1.orbit.data.ThoughtStore
import com.jondude1.orbit.data.db.OrbitDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** A plain activity with no action bar, for drawing screens on their own. */
class ShotActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(savedInstanceState)
    }
}

/**
 * Draws Orbit's main screens at the Galaxy Tab S7+ and Pixel 9 Pro XL sizes for pull request
 * reviews. Off by default; run with `./gradlew testDebugUnitTest -Porbit.screenshots=true`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: OrbitDatabase

    private val outDir = File(System.getProperty("orbit.screenshots.dir") ?: "build/screenshots")

    @Before fun seed() {
        assumeTrue("screenshots are opt-in", System.getProperty("orbit.screenshots") == "true")
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        Settings.init(context)
        BuildSetup.init()
        Household.init()
        db = OrbitDatabase.inMemory(context)
        val dir = tmp.newFolder("files")
        File(dir, ThoughtStore.LEGACY_FILE).writeText(JSONArray().apply { sample().forEach { put(it.toJson()) } }.toString())
        ThoughtStore.initWith(db.dao(), dir)
        HouseStore.initWith(db.dao())
    }

    @After fun close() {
        if (!::db.isInitialized) return
        runBlocking { ThoughtStore.flush() }
        db.close()
    }

    private fun sample(): List<Thought> {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        var n = 0L
        fun t(text: String, kind: Kind, status: Status = Status.ORBITING, spark: Int = 2, tags: List<String> = emptyList(), pinned: Boolean = false, due: Boolean = false): Thought {
            n++
            val made = now - n * 9 * hour
            val base = Thought(
                id = made, text = text, kind = kind, status = status, spark = spark, tags = tags,
                createdAt = made, updatedAt = made + hour, surfaceAt = if (due) now - hour else now + 72 * hour,
            )
            return base.withPinned(pinned)
        }
        return listOf(
            t("Hallway light switches on Zigbee\nSwap the two hallway switches for smart ones.", Kind.HOUSE, tags = listOf("zigbee", "lights"), pinned = true, spark = 3),
            t("Wall mount for the hallway tablet\nPrint a slim bracket with a cable channel.", Kind.BUILD, tags = listOf("print", "tablet"), pinned = true),
            t("App that turns voice memos into tasks", Kind.APP, Status.ACTIVE, spark = 3, tags = listOf("android", "ai"), pinned = true),
            t("Garage door sensor keeps dropping off", Kind.FIX, tags = listOf("garage"), due = true),
            t("Label maker for the workshop bins", Kind.GEAR, tags = listOf("workshop")),
            t("Learn the basics of PCB layout", Kind.LEARN, Status.ACTIVE),
            t("Weekend project: a pocket-sized weather station", Kind.PROJECT, due = true),
            t("What if the house said good morning with the lights?", Kind.THOUGHT, Status.INBOX, due = true),
            t("Shelf over the desk for the printers", Kind.BUILD),
            t("Replace the squeaky bathroom fan", Kind.FIX, Status.ACTIVE),
            t("Motion lights on the back steps", Kind.HOUSE),
            t("Reading list app that reminds me where I stopped", Kind.APP, spark = 1),
            t("Better soldering fume fan", Kind.GEAR),
            t("Ideas board for the youth lessons", Kind.PROJECT, Status.INBOX),
        )
    }

    private fun shoot(name: String, content: @Composable () -> Unit) {
        val activity = Robolectric.buildActivity(ShotActivity::class.java).setup().get()
        activity.setContent { OrbitTheme { content() } }
        val looper = shadowOf(Looper.getMainLooper())
        repeat(6) { looper.idleFor(Duration.ofMillis(300)) }
        val view: View = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        outDir.mkdirs()
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1400dp-h876dp-land-xhdpi")
    fun tabletHome() = shoot("tablet-home") { OrbitShell(null) {} }

    @Test @Config(qualifiers = "w1400dp-h876dp-land-xhdpi")
    fun tabletAllThoughts() = shoot("tablet-all-thoughts") { OrbitShell("library") {} }

    @Test @Config(qualifiers = "w448dp-h997dp-port-xxhdpi")
    fun phoneHome() = shoot("phone-home") { OrbitShell(null) {} }

    @Test @Config(qualifiers = "w448dp-h997dp-port-xxhdpi")
    fun phoneMenu() {
        val all = ThoughtStore.thoughts.value
        shoot("phone-menu") { PhoneMenu(all) }
    }

    @Composable
    private fun PhoneMenu(all: List<Thought>) {
        OrbitBackdrop {
            Box(Modifier.fillMaxSize()) {
                SideMenu(
                    dests = Dest.entries,
                    current = Dest.HOME,
                    selectedKind = null,
                    dueCount = ThoughtStore.due(list = all).size,
                    kinds = Kind.entries,
                    counts = openCounts(all),
                    onGo = {},
                    onKind = {},
                    modifier = Modifier.fillMaxHeight().width(296.dp).padding(12.dp),
                    solid = true,
                )
            }
        }
    }
}
