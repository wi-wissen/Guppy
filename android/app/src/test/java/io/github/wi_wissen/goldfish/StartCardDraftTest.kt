package io.github.wi_wissen.goldfish

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.AppTile
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.SignMenu
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.icon
import io.github.wi_wissen.goldfish.ui.label
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Drafts for the maintainer to choose from: the upper part of the start screen. Nothing of it is in the app. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartCardDraftTest(private val screen: String, private val qualifiers: String, private val variant: String, private val case: String) {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val pictures = Pictures(ApplicationProvider.getApplicationContext())

    /** [user] null: the guest. [server]: there is something to sign in to. [connected]: a teacher's computer is. */
    private class Case(val user: String? = null, val server: Boolean = true, val connected: Boolean = true, val sign: Sign? = null, val teacher: Boolean = false, val menu: Boolean = false, val themed: Boolean = false, val blocked: Boolean = false)

    private val cases = mapOf(
        "1-guest" to Case(),
        "2-signed-in" to Case("mia.muster"),
        "3-choices" to Case("mia.muster", menu = true),
        "4-raised" to Case("mia.muster", sign = Sign.QUESTION),
        "5-teacher" to Case("e.beyer", teacher = true),
        "7-single-colour" to Case("mia.muster", themed = true),
        "8-single-colour-teal" to Case("mia.muster", sign = Sign.QUESTION, themed = true),
        "9-internet-off" to Case("mia.muster", blocked = true),
        "6-nothing" to Case(server = false, connected = false),
    )

    private val phone get() = screen == "phone"
    private val upright get() = screen == "upright"
    private val columns get() = if (phone) 4 else 6
    private val margin: Dp get() = if (phone) 16.dp else if (upright) 54.dp else 120.dp

    @Test
    fun draft() {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val state = cases.getValue(case)
        compose.setContent {
            GuppyTheme(false, if (case.startsWith("8")) 0x2190a4 else null) {
                Box(Modifier.fillMaxSize()) {
                    Image(pictures.backdrop(Look().picture, false, if (case.startsWith("8")) 0x2190a4 else null)!!.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Column(Modifier.fillMaxSize()) {
                        AndroidsBar()
                        when (variant) {
                            "A" -> Card(state)
                            "A2" -> WideCard(state)
                            "A3" -> Line(state)
                        }
                        Spacer(Modifier.weight(1f))
                        if (variant == "B") Widgets(state)
                        Icons(state)
                    }
                    if (state.menu && variant.length == 2) Box(Modifier.align(Alignment.TopEnd).padding(top = if (variant == "A2") 116.dp else 124.dp, end = margin + if (variant == "A2") 4.dp else 0.dp)) { SignMenu(state.sign, emptySet()) {} }
                    else if (state.menu) Box(
                        if (variant == "A") Modifier.padding(top = if (phone) 104.dp else 100.dp).padding(horizontal = margin - 4.dp).then(if (phone) Modifier.fillMaxWidth() else Modifier.width(464.dp))
                        else if (phone) Modifier.align(Alignment.TopEnd).padding(top = 226.dp, end = 18.dp) else Modifier.align(Alignment.BottomStart).padding(start = margin + 356.dp, bottom = 326.dp),
                        contentAlignment = Alignment.TopEnd,
                    ) { SignMenu(state.sign, emptySet()) {} }
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/draft-start-$variant-$screen-$case.png")
    }

    /** As Android draws it itself. */
    @Composable
    private fun AndroidsBar() = Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("09:41", style = MaterialTheme.typography.labelLarge)
        if (!phone) Text("Mo., 28. Dez.", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_wifi), null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Icon(painterResource(R.drawable.ic_battery), null, Modifier.size(16.dp))
        Text("82 %", Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelMedium)
    }

    @Composable
    private fun Person(user: String?, size: Dp) = Box(Modifier.size(size).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        if (user == null) Icon(painterResource(R.drawable.ic_person), null, Modifier.size(size * 0.55f), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        else Text(user.first().uppercase(), color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.45f).sp)
    }

    /** A button of the card. */
    @Composable
    private fun Pill(text: String, icon: Int?, ground: Color, ink: Color, closes: Boolean = false) = Surface(color = ground, contentColor = ink, shape = CircleShape) {
        Row(Modifier.height(40.dp).padding(start = if (icon == null) 16.dp else 12.dp, end = if (closes) 10.dp else if (phone) 14.dp else 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (closes) Text("✕", style = MaterialTheme.typography.labelLarge)
        }
    }

    // --- A: one slim card

    @Composable
    private fun Card(state: Case) {
        val colors = MaterialTheme.colorScheme
        if (!state.server && !state.connected) {
            Surface(Modifier.padding(start = margin, top = 12.dp), color = colors.surface.copy(alpha = 0.7f), shape = CircleShape) {
                Text("r204-07", Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            }
            return
        }
        Surface(Modifier.padding(horizontal = margin).padding(top = 12.dp).then(if (phone) Modifier.fillMaxWidth() else Modifier.widthIn(min = 456.dp, max = 456.dp)), color = colors.surface, shape = CircleShape, shadowElevation = 1.dp) {
            Row(Modifier.height(56.dp).padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!phone) Person(state.user, 40.dp)
                Column(Modifier.weight(1f).padding(start = if (phone) 14.dp else 10.dp, end = 4.dp)) {
                    Text(state.user ?: "Gast", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("r204-07", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                val beside = state.connected || state.teacher
                if (state.user == null) Pill("Anmelden", null, colors.primary, colors.onPrimary)
                else Pill("Abmelden", null, Color.Transparent, colors.primary)
                if (beside) Spacer(Modifier.width(if (phone) 4.dp else 8.dp))
                when {
                    state.teacher -> Pill("Klassenraum", R.drawable.ic_tablet, colors.primary, colors.onPrimary)
                    state.sign != null -> Pill(state.sign.label(), state.sign.icon(), AMBER, INK, closes = true)
                    state.connected -> Pill("Melden", R.drawable.sign_question, colors.secondaryContainer, colors.onSecondaryContainer)
                }
            }
        }
    }

    // --- A2: the card over the whole width

    @Composable
    private fun WideCard(state: Case) {
        if (!state.server && !state.connected) return Card(state)
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.padding(horizontal = margin).padding(top = 16.dp).fillMaxWidth(), color = colors.surface, shape = RoundedCornerShape(32.dp), shadowElevation = 1.dp) {
            Row(Modifier.height(72.dp).padding(start = 12.dp, end = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Person(state.user, 48.dp)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(state.user ?: "Gast", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("r204-07", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                if (state.blocked) Row(Modifier.padding(end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.block_internet), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    Text("Internet gesperrt", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                }
                if (state.user == null) Pill("Anmelden", null, colors.primary, colors.onPrimary) else Pill("Abmelden", null, Color.Transparent, colors.primary)
                when {
                    state.teacher -> Pill("Klassenraum", R.drawable.ic_tablet, colors.primary, colors.onPrimary)
                    state.sign != null -> Pill(state.sign.label(), state.sign.icon(), AMBER, INK, closes = true)
                    state.connected -> Pill("Melden", R.drawable.sign_question, colors.secondaryContainer, colors.onSecondaryContainer)
                }
            }
        }
    }

    // --- A3: widgets in one row, each as wide as whole columns of icons

    @Composable
    private fun Line(state: Case) {
        if (!state.server && !state.connected) return Card(state)
        val colors = MaterialTheme.colorScheme
        Row(Modifier.padding(horizontal = margin).padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            val user = state.user
            Part(user ?: "Gast", "r204-07", colors.surface, colors.onSurface, { Person(user, 48.dp) }) {
                if (user == null) Pill("Anmelden", null, colors.primary, colors.onPrimary) else Text("Abmelden", Modifier.padding(end = 8.dp), color = colors.primary, style = MaterialTheme.typography.labelLarge)
            }
            if (state.blocked) Part("Internet gesperrt", "von der Lehrkraft", colors.surface, colors.onSurface, { Picture(R.drawable.block_internet) })
            when {
                state.teacher -> Part("Klassenraum", "Tablets und PCs der Klasse", colors.primary, colors.onPrimary, { Picture(R.drawable.ic_tablet) })
                state.sign != null -> Part(state.sign.label(), "Tippen zum Zurücknehmen", AMBER, INK, { Picture(state.sign.icon()) }) { Text("✕", Modifier.padding(end = 8.dp)) }
                state.connected -> Part("Melden", "Frage, fertig, Pause …", colors.secondaryContainer, colors.onSecondaryContainer, { Picture(R.drawable.sign_question) })
            }
        }
    }

    @Composable
    private fun Picture(icon: Int) = Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(28.dp)) }

    @Composable
    private fun RowScope.Part(title: String, text: String, ground: Color, ink: Color, picture: @Composable () -> Unit, end: @Composable () -> Unit = {}) =
        Surface(Modifier.weight(1f), color = ground, contentColor = ink, shape = RoundedCornerShape(28.dp), shadowElevation = 1.dp) {
            Row(Modifier.height(80.dp).padding(horizontal = if (upright) 12.dp else 16.dp), Arrangement.spacedBy(if (upright) 8.dp else 12.dp), Alignment.CenterVertically) {
                picture()
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                end()
            }
        }

    // --- B: widgets in the grid

    @Composable
    private fun Widgets(state: Case) {
        if (!state.server && !state.connected) return
        val colors = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().padding(horizontal = margin).padding(bottom = if (phone) 20.dp else 16.dp)) {
            Widget(state.user ?: "Gast", if (state.user == null) "Anmelden" else "Abmelden", colors.surface, colors.onSurface) { Person(state.user, if (phone) 36.dp else 44.dp) }
            when {
                state.teacher -> Widget("Klassenraum", "Öffnen", colors.primary, colors.onPrimary) { Icon(painterResource(R.drawable.ic_tablet), null, Modifier.size(if (phone) 26.dp else 32.dp)) }
                state.sign != null -> Widget(state.sign.label(), "Zurücknehmen", AMBER, INK) { Icon(painterResource(state.sign.icon()), null, Modifier.size(if (phone) 26.dp else 32.dp)) }
                else -> Widget("Melden", "Frage, Fertig, …", colors.secondaryContainer, colors.onSecondaryContainer) { Icon(painterResource(R.drawable.sign_question), null, Modifier.size(if (phone) 26.dp else 32.dp)) }
            }
            if (columns > 4) Spacer(Modifier.weight((columns - 4) / 2f))
        }
    }

    @Composable
    private fun RowScope.Widget(title: String, text: String, ground: Color, ink: Color, picture: @Composable () -> Unit) =
        Surface(Modifier.weight(1f).padding(horizontal = if (phone) 6.dp else 14.dp), color = ground, contentColor = ink, shape = RoundedCornerShape(28.dp), shadowElevation = 1.dp) {
            Row(Modifier.height(80.dp).padding(horizontal = if (phone) 10.dp else 18.dp), Arrangement.spacedBy(if (phone) 8.dp else 12.dp), Alignment.CenterVertically) {
                picture()
                Column {
                    Text(title, style = if (phone) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

    // --- What stays

    @Composable
    private fun Icons(state: Case) {
        val tiles = samples.tiles.drop(3) + samples.pages + StartTile("Einstellungen", R.drawable.ic_settings)
        val dock = (if (state.server) listOf(StartTile("Meine Dateien", R.drawable.ic_folder)) else emptyList()) + samples.tiles.take(3)
        Column(Modifier.padding(horizontal = margin)) {
            tiles.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(if (phone) 108.dp else 104.dp)) {
                    row.forEach { tile ->
                        AppTile(tile, state.themed, 60.dp, {}, Modifier.weight(1f), PaddingValues(horizontal = 1.dp)) {
                            Text(tile.label, Modifier.padding(top = 6.dp), style = if (phone) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                    if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 28.dp), Arrangement.Center) {
                dock.take(columns).forEach { tile -> Box(Modifier.width(if (phone) 82.dp else if (upright) 115.dp else 173.dp), contentAlignment = Alignment.Center) { AppTile(tile, state.themed, 60.dp, {}) } }
            }
        }
    }

    companion object {
        private val AMBER = Color(0xFFFFB000)
        private val INK = Color(0xFF1B2B4B)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{2} {0} {3}")
        fun all() = listOf("landscape" to "de-w1280dp-h800dp-land-mdpi", "upright" to "de-w800dp-h1280dp-port-mdpi").flatMap { (screen, qualifiers) ->
            listOf("A2", "A3").flatMap { variant -> listOf("1-guest", "2-signed-in", "3-choices", "4-raised", "5-teacher", "7-single-colour", "8-single-colour-teal", "9-internet-off").map { arrayOf(screen, qualifiers, variant, it) } }
        }
    }
}
