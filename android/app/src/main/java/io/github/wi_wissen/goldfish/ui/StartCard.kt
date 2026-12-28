package io.github.wi_wissen.goldfish.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
 * Who is here, on which tablet, with the way in and out, and "Melden", for a teacher "Klassenraum". Date, clock and battery
 * are in Android's own bar. Where there is nothing to do, only the name of the tablet is left.
 */
@Composable
internal fun StartCard(state: StartState, actions: StartActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    if (state.account == null && state.raise == null && !state.classroom) {
        Surface(modifier, color = colors.surface.copy(alpha = 0.8f), shape = CircleShape) {
            Text(state.deviceName, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
        return
    }
    val phone = isPhone()
    // Large text needs a second line there.
    val stacked = phone && LocalDensity.current.fontScale > 1.15f
    Surface(modifier.fillMaxWidth(), color = colors.surface, shape = RoundedCornerShape(28.dp), shadowElevation = 1.dp) {
        if (stacked) {
            Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                WhoAndWhere(state)
                Row(Modifier.fillMaxWidth(), Arrangement.End, Alignment.CenterVertically) { CardButtons(state, actions, 4.dp, short = false) }
            }
        } else {
            Row(Modifier.heightIn(min = 56.dp).padding(start = if (phone) 20.dp else 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!phone) PersonMark(state.user, 40.dp)
                WhoAndWhere(state, Modifier.weight(1f).padding(start = if (phone) 0.dp else 12.dp, end = 4.dp))
                CardButtons(state, actions, if (phone) 4.dp else 8.dp, short = phone)
            }
        }
    }
}

@Composable
internal fun StartState.who(): String = user ?: stringResource(if (teacher) R.string.start_teacher else R.string.start_guest)

/** Longer names of signs would leave no room for the person on a phone: there the picture stands for them. */
private const val SHORT = 10

/** A long name is shortened, the buttons never. */
@Composable
private fun WhoAndWhere(state: StartState, modifier: Modifier = Modifier) = Column(modifier) {
    Text(state.who(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(state.deviceName, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun PersonMark(user: String?, size: Dp) =
    Box(Modifier.size(size).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        val color = MaterialTheme.colorScheme.onSecondaryContainer
        if (user.isNullOrBlank()) Icon(painterResource(R.drawable.ic_person), null, Modifier.size(size * 0.55f), tint = color)
        else Text(user.first().uppercase(), color = color, style = MaterialTheme.typography.titleMedium)
    }

@Composable
private fun CardButtons(state: StartState, actions: StartActions, gap: Dp, short: Boolean) {
    val colors = MaterialTheme.colorScheme
    when (state.account) {
        Account.SIGN_IN -> CardButton(stringResource(R.string.files_sign_in), null, colors.primary, colors.onPrimary) { state.act(actions) }
        Account.SIGN_OUT -> CardButton(stringResource(R.string.files_sign_out), null, Color.Transparent, colors.primary) { state.act(actions) }
        null -> Unit
    }
    if (state.account != null) Spacer(Modifier.size(gap))
    if (state.classroom) CardButton(stringResource(R.string.classroom), R.drawable.ic_tablet, colors.primary, colors.onPrimary, onClick = actions.classroom)
    else state.raise?.let { Raise(it, short, actions.raise) }
}

/** "Melden": the choices, or what is raised, which a touch takes back. Grey without a teacher, but always in its place. */
@Composable
private fun Raise(state: RaiseState, short: Boolean, raise: (Sign?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var open by remember(state.connected) { mutableStateOf(false) }
    Box {
        val raised = state.raised
        when {
            raised != null -> {
                val back = stringResource(R.string.sign_take_back, raised.label())
                CardButton(raised.label().takeIf { !short || it.length <= SHORT }, raised.icon(), Brand.Amber, Brand.DeepNavy, Modifier.semantics { contentDescription = back }, closes = true) { raise(null) }
            }
            state.connected -> CardButton(stringResource(R.string.sign_menu), Sign.QUESTION.icon(), colors.secondaryContainer, colors.onSecondaryContainer) { open = true }
            else -> CardButton(stringResource(R.string.sign_menu), Sign.QUESTION.icon(), colors.surfaceContainerHigh, colors.onSurfaceVariant) {
                Toast.makeText(context, R.string.sign_no_teacher, Toast.LENGTH_SHORT).show()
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
internal fun CardButton(text: String?, icon: Int?, ground: Color, ink: Color, modifier: Modifier = Modifier, closes: Boolean = false, onClick: () -> Unit) {
    val end = if (isPhone()) 14.dp else 18.dp
    // As high as a finger needs it, the button in it a little lower.
    Box(modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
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
}
