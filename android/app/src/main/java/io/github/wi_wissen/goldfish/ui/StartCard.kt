package io.github.wi_wissen.goldfish.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Sign

/** The tablet belongs to a classroom. [connected]: a teacher is there and would see a sign, whether watching or not. */
data class RaiseState(val connected: Boolean = false, val raised: Sign? = null)

/** What a person does at the top of the start screen. */
internal enum class Account { SIGN_IN, SIGN_OUT }

internal val StartState.account: Account?
    get() = when {
        user != null -> Account.SIGN_OUT.takeIf { files || !kiosk }
        files || classroomSignIn -> Account.SIGN_IN
        else -> null
    }

internal fun StartState.act(actions: StartActions) = when (account) {
    Account.SIGN_IN -> if (files) actions.files() else actions.classroom()
    Account.SIGN_OUT -> if (kiosk) actions.files() else actions.signOut() // the question before it is no page of the kiosk
    null -> Unit
}

/**
 * Who is here, on which tablet, with the way in and out, and "Melden", for a teacher "Klassenraum". On a narrow window both
 * parts share one card, on a wide one each is a widget of its own. Date, clock and battery are in Android's own bar. Where
 * there is nothing to do, only the name of the tablet is left.
 */
@Composable
internal fun StartCard(state: StartState, actions: StartActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    when {
        state.account == null && !state.hasAction -> Surface(modifier, color = colors.surface.copy(alpha = 0.8f), shape = CircleShape) {
            Text(state.deviceName, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
        isPhone() -> OneCard(state, actions, modifier)
        else -> Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(16.dp)) {
            AccountWidget(state, actions, Modifier.weight(1f).fillMaxHeight())
            if (state.hasAction) ActionWidget(state, actions, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

private val StartState.hasAction get() = raise != null || classroom

@Composable
private fun StartState.who(): String = user ?: stringResource(if (teacher) R.string.start_teacher else R.string.start_guest)

// --- Narrow: both in one card

/** Longer names of signs would leave no room for the person: there the picture stands for them. */
private const val SHORT = 10

@Composable
private fun OneCard(state: StartState, actions: StartActions, modifier: Modifier) =
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(28.dp), shadowElevation = 1.dp) {
        // Large text needs a second line.
        if (LocalDensity.current.fontScale > 1.15f) {
            Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                WhoAndWhere(state)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp, Alignment.End), Alignment.CenterVertically) { CardButtons(state, actions, short = false) }
            }
        } else {
            Row(Modifier.heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                WhoAndWhere(state, Modifier.weight(1f))
                CardButtons(state, actions, short = true)
            }
        }
    }

@Composable
private fun CardButtons(state: StartState, actions: StartActions, short: Boolean) {
    val colors = MaterialTheme.colorScheme
    if (state.account != null) CardButton({ state.act(actions) }) { AccountPill(state) }
    if (state.classroom) CardButton(actions.classroom) { Pill(stringResource(R.string.classroom), R.drawable.ic_tablet, colors.primary, colors.onPrimary) }
    else state.raise?.let { raise ->
        Raise(raise, actions.raise) { modifier, touch ->
            CardButton(touch, modifier) {
                val sign = raise.raised
                if (sign != null) Pill(sign.label().takeIf { !short || it.length <= SHORT }, sign.icon(), Brand.Amber, Brand.DeepNavy, closes = true)
                else Pill(stringResource(R.string.sign_menu), Sign.QUESTION.icon(), raise.ground(), raise.ink())
            }
        }
    }
}

/** As high as a finger needs it, what is seen of it a little lower. */
@Composable
private fun CardButton(onClick: () -> Unit, modifier: Modifier = Modifier, pill: @Composable () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) { pill() }

// --- Wide: a widget each, which can be touched everywhere

@Composable
private fun AccountWidget(state: StartState, actions: StartActions, modifier: Modifier) {
    val content: @Composable RowScope.() -> Unit = {
        PersonMark(state.user)
        WhoAndWhere(state, Modifier.weight(1f))
        if (state.account != null) AccountPill(state)
    }
    val colors = MaterialTheme.colorScheme
    Widget(if (state.account == null) null else ({ state.act(actions) }), colors.surface, colors.onSurface, modifier, content)
}

@Composable
private fun ActionWidget(state: StartState, actions: StartActions, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val raise = state.raise
    if (state.classroom) {
        Widget(actions.classroom, colors.primary, colors.onPrimary, modifier) { Told(R.drawable.ic_tablet, stringResource(R.string.classroom), stringResource(R.string.start_classroom_text)) }
    } else if (raise != null) {
        Box(modifier) {
            Raise(raise, actions.raise) { spoken, touch ->
                val sign = raise.raised
                Widget(touch, if (sign != null) Brand.Amber else if (raise.connected) colors.secondaryContainer else colors.surface.copy(alpha = 0.5f), if (sign != null) Brand.DeepNavy else raise.ink(), spoken.fillMaxSize()) {
                    if (sign != null) {
                        Told(sign.icon(), sign.label(), stringResource(R.string.sign_raised))
                        Icon(Icons.Filled.Close, null, Modifier.padding(end = 4.dp).size(24.dp))
                    } else {
                        Told(Sign.QUESTION.icon(), stringResource(R.string.sign_menu), stringResource(if (raise.connected) R.string.sign_examples else R.string.sign_nobody), marked = raise.connected)
                    }
                }
            }
        }
    }
}

@Composable
private fun Widget(onClick: (() -> Unit)?, ground: Color, ink: Color, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    val row = @Composable {
        Row(Modifier.heightIn(min = 80.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content)
    }
    val shape = RoundedCornerShape(28.dp)
    if (onClick == null) Surface(modifier, shape, ground, ink, shadowElevation = 1.dp, content = row)
    else Surface(onClick, modifier.semantics { role = Role.Button }, shape = shape, color = ground, contentColor = ink, shadowElevation = if (ground.alpha < 1f) 0.dp else 1.dp, content = row)
}

@Composable
private fun RowScope.Told(icon: Int, title: String, text: String, marked: Boolean = false) {
    // [marked]: filled as a button. The ground alone is too close to the wallpaper to say that it can be touched.
    val colors = MaterialTheme.colorScheme
    Box(if (marked) Modifier.size(48.dp).background(colors.primary, CircleShape) else Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(28.dp), tint = if (marked) colors.onPrimary else LocalContentColor.current)
    }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PersonMark(user: String?) =
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        val color = MaterialTheme.colorScheme.onSecondaryContainer
        if (user.isNullOrBlank()) Icon(painterResource(R.drawable.ic_person), null, Modifier.size(26.dp), tint = color)
        else Text(user.first().uppercase(), color = color, style = MaterialTheme.typography.titleLarge)
    }

// --- The parts of both

/** A long name is shortened, the buttons never. */
@Composable
private fun WhoAndWhere(state: StartState, modifier: Modifier = Modifier) = Column(modifier) {
    val type = MaterialTheme.typography
    val phone = isPhone()
    Text(state.who(), style = if (phone) type.titleSmall else type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(state.deviceName, color = MaterialTheme.colorScheme.onSurfaceVariant, style = if (phone) type.labelSmall else type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun AccountPill(state: StartState) {
    val colors = MaterialTheme.colorScheme
    if (state.account == Account.SIGN_IN) Pill(stringResource(R.string.files_sign_in), null, colors.primary, colors.onPrimary)
    else Pill(stringResource(R.string.files_sign_out), null, Color.Transparent, colors.primary)
}

@Composable
private fun RaiseState.ground() = if (connected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh

@Composable
private fun RaiseState.ink() = if (connected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant

/** "Melden": the choices, or what is raised, which a touch takes back. Grey without a teacher, but always in its place. */
@Composable
private fun Raise(state: RaiseState, raise: (Sign?) -> Unit, face: @Composable (modifier: Modifier, touch: () -> Unit) -> Unit) {
    val context = LocalContext.current
    var open by remember(state.connected) { mutableStateOf(false) }
    val raised = state.raised
    val back = raised?.let { stringResource(R.string.sign_take_back, it.label()) }
    Box {
        face(if (back == null) Modifier else Modifier.semantics { contentDescription = back }) {
            when {
                raised != null -> raise(null)
                state.connected -> open = true
                else -> Toast.makeText(context, R.string.sign_no_teacher, Toast.LENGTH_SHORT).show()
            }
        }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            Sign.entries.forEach { sign ->
                DropdownMenuItem(
                    text = { Text(sign.label(), style = MaterialTheme.typography.bodyLarge) },
                    onClick = { open = false; raise(sign) },
                    leadingIcon = { Icon(painterResource(sign.icon()), null, Modifier.size(24.dp)) },
                    contentPadding = PaddingValues(start = 20.dp, end = 32.dp),
                )
            }
        }
    }
}

@Composable
private fun Pill(text: String?, icon: Int?, ground: Color, ink: Color, closes: Boolean = false) {
    val end = if (isPhone()) 14.dp else 18.dp
    Row(
        Modifier.background(ground, CircleShape).heightIn(min = 40.dp).padding(start = if (icon == null) end else 12.dp, end = if (closes) 10.dp else end),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = ink)
        if (text != null) Text(text, Modifier.widthIn(max = 200.dp), color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (closes) Icon(Icons.Filled.Close, null, Modifier.size(18.dp), tint = ink)
    }
}
