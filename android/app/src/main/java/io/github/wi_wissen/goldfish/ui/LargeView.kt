package io.github.wi_wissen.goldfish.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Frame
import io.github.wi_wissen.goldfish.classroom.RemoteView.Button
import io.github.wi_wissen.goldfish.classroom.ViewMode
import kotlinx.coroutines.delay
import kotlin.math.min

data class LargeViewState(
    val name: String,
    val seat: String,
    val mode: ViewMode,
    val frame: Frame? = null,
    val locked: Boolean = false,
    val mayControl: Boolean = true,
    /** The device setup is open over there. */
    val secluded: Boolean = false,
    /** A second display is connected: no picture of a pupil. */
    val covered: Boolean = false,
)

interface LargeViewActions {
    fun close() = Unit
    fun setMode(mode: ViewMode) = Unit
    fun setLocked(locked: Boolean) = Unit
    fun step(by: Int) = Unit
    fun pointer(x: Int, y: Int, buttons: Set<Button>) = Unit
    fun scroll(x: Int, y: Int, dx: Int, dy: Int) = Unit
    fun text(text: String) = Unit

    /** An X11 keysym, pressed and let go. */
    fun key(keysym: Int, down: Boolean) = Unit
    fun press(keysym: Int) {
        key(keysym, true)
        key(keysym, false)
    }
}

/** Where a point of the page lies in the picture, or null beside it. */
fun toPicture(x: Float, y: Float, page: IntSize, width: Int, height: Int): Pair<Int, Int>? {
    val scale = min(page.width.toFloat() / width, page.height.toFloat() / height)
    if (scale <= 0) return null
    val px = ((x - (page.width - width * scale) / 2) / scale).toInt()
    val py = ((y - (page.height - height * scale) / 2) / scale).toInt()
    return if (px in 0 until width && py in 0 until height) px to py else null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LargeView(state: LargeViewState, actions: LargeViewActions) {
    var typing by remember { mutableStateOf(false) }
    val control = state.mode == ViewMode.CONTROL && !state.locked && !state.secluded && !state.covered
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.seat_name, state.seat, state.name), maxLines = 1) },
                navigationIcon = { BarIcon(rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack), R.string.close, actions::close) },
                actions = {
                    if (control) {
                        BarIcon(painterResource(R.drawable.ic_keyboard), R.string.view_keyboard) { typing = !typing }
                        BarIcon(painterResource(R.drawable.ic_back), R.string.view_back) { actions.press(Keys.ESCAPE) }
                        BarIcon(rememberVectorPainter(Icons.Filled.Home), R.string.view_home) { actions.press(Keys.SUPER) }
                    }
                    SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 8.dp)) {
                        SegmentedButton(state.mode == ViewMode.WATCH, { actions.setMode(ViewMode.WATCH) }, SegmentedButtonDefaults.itemShape(0, 2)) {
                            Text(stringResource(R.string.view_watch))
                        }
                        SegmentedButton(
                            state.mode == ViewMode.CONTROL,
                            { actions.setMode(ViewMode.CONTROL) },
                            SegmentedButtonDefaults.itemShape(1, 2),
                            enabled = state.mayControl && !state.secluded,
                        ) { Text(stringResource(R.string.view_control)) }
                    }
                    OutlinedButton({ actions.setLocked(!state.locked) }) {
                        Text(stringResource(if (state.locked) R.string.unlock else R.string.lock))
                    }
                    BarIcon(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowLeft), R.string.view_previous) { actions.step(-1) }
                    BarIcon(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight), R.string.view_next) { actions.step(1) }
                },
            )
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner).imePadding().background(Color.Black), contentAlignment = Alignment.Center) {
            val frame = state.frame
            if (state.covered) {
                Text(stringResource(R.string.picture_covered), color = Color.White)
            } else if (frame == null) {
                Text(stringResource(R.string.view_opening), color = Color.White)
            } else {
                Picture(frame, control, actions)
            }
            if (typing && control) Typing(actions)
            if (state.secluded || state.locked && state.mode == ViewMode.CONTROL) {
                Text(
                    stringResource(if (state.secluded) R.string.picture_private else R.string.view_locked),
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Brand.Navy).padding(12.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun BarIcon(icon: Painter, text: Int, onClick: () -> Unit) {
    val label = stringResource(text)
    IconButton(onClick, Modifier.semantics { contentDescription = label }) { Icon(icon, null) }
}

/** The picture; with [control] fingers and the mouse go to the device, and the keys of a real keyboard. */
@Composable
private fun Picture(frame: Frame, control: Boolean, actions: LargeViewActions) {
    val current by rememberUpdatedState(frame)
    val focus = remember { FocusRequester() }
    var modifier: Modifier = Modifier.fillMaxSize()
    if (control) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        modifier = modifier
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                val keysym = Keys.of(event.nativeKeyEvent) ?: return@onPreviewKeyEvent false
                actions.key(keysym, event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN)
                true
            }
            .focusable()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var last = 0 to 0
                    var pressed = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        val place = toPicture(change.position.x, change.position.y, size, current.width, current.height)
                        if (place != null) last = place
                        when (event.type) {
                            PointerEventType.Scroll -> if (place != null) {
                                val by = change.scrollDelta
                                actions.scroll(last.first, last.second, by.x.toInt(), by.y.toInt())
                            }
                            PointerEventType.Press, PointerEventType.Move, PointerEventType.Release -> {
                                val buttons = when {
                                    change.type != PointerType.Mouse -> if (change.pressed) setOf(Button.LEFT) else emptySet()
                                    else -> buildSet {
                                        if (event.buttons.isPrimaryPressed) add(Button.LEFT)
                                        if (event.buttons.isTertiaryPressed) add(Button.MIDDLE)
                                        if (event.buttons.isSecondaryPressed) add(Button.RIGHT)
                                    }
                                }
                                // A press beside the picture means nothing; one that began inside also ends.
                                if (pressed || place != null) actions.pointer(last.first, last.second, buttons)
                                pressed = buttons.isNotEmpty()
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                }
            }
    }
    FramePicture(frame, modifier)
}

/** An invisible field that brings up the keyboard. What arrives in it goes to the device at once. */
@Composable
private fun Typing(actions: LargeViewActions) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val typed = remember { TypedText() }
    var value by remember { mutableStateOf(TypedText.REST.atEnd()) }
    LaunchedEffect(value) {
        if (value.text == TypedText.REST) return@LaunchedEffect
        delay(STILL_MS)
        typed.startOver()
        value = TypedText.REST.atEnd()
    }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    BasicTextField(
        value,
        { next ->
            typed.changedTo(next.text).forEach { part ->
                when (part) {
                    "\b" -> actions.press(Keys.BACKSPACE)
                    "\n" -> actions.press(Keys.ENTER)
                    else -> actions.text(part)
                }
            }
            value = next
        },
        Modifier.size(1.dp).alpha(0f).focusRequester(focus),
        // No suggestions: a word that is still being composed could not be sent letter by letter.
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    )
}

private const val STILL_MS = 1_000L

private fun String.atEnd() = TextFieldValue(this, TextRange(length))

/**
 * Tells what is new in a text field that is only there to catch the letters of a keyboard. Fast letters come before the
 * field shows an emptied text, so it compares with what it has seen instead of emptying the field after each one.
 */
internal class TypedText {
    private var seen = REST

    /** The text before [startOver]: the keyboard may still work on it. */
    private var before: String? = null

    /** Letters to send, "\b" for a backspace and "\n" for enter. */
    fun changedTo(text: String): List<String> {
        val old = before?.takeIf {
            // One more letter or one less. After a single letter it is a new one: somebody types the same word again.
            text.length > it.length && text.startsWith(it) || text == it.dropLast(1) && text.length > REST.length + 1
        } ?: seen
        before = null
        seen = text
        val same = old.commonPrefixWith(text).length
        return buildList {
            repeat(old.length - same) { add("\b") }
            text.substring(same).split('\n').forEachIndexed { index, line ->
                if (index > 0) add("\n")
                if (line.isNotEmpty()) add(line)
            }
        }
    }

    /** The field gets [REST] again. */
    fun startOver() {
        before = seen
        seen = REST
    }

    companion object {
        /** Something has to stand in front of the cursor, otherwise the keyboard sends no backspace. */
        const val REST = "        "
    }
}

/** X11 keysyms for the keys of Android. */
object Keys {
    const val BACKSPACE = 0xff08
    const val ENTER = 0xff0d
    const val ESCAPE = 0xff1b
    const val SUPER = 0xffeb

    private val SPECIAL = mapOf(
        KeyEvent.KEYCODE_DEL to BACKSPACE, KeyEvent.KEYCODE_TAB to 0xff09, KeyEvent.KEYCODE_ENTER to ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER to 0xff8d, KeyEvent.KEYCODE_ESCAPE to ESCAPE, KeyEvent.KEYCODE_FORWARD_DEL to 0xffff,
        KeyEvent.KEYCODE_MOVE_HOME to 0xff50, KeyEvent.KEYCODE_DPAD_LEFT to 0xff51, KeyEvent.KEYCODE_DPAD_UP to 0xff52,
        KeyEvent.KEYCODE_DPAD_RIGHT to 0xff53, KeyEvent.KEYCODE_DPAD_DOWN to 0xff54, KeyEvent.KEYCODE_PAGE_UP to 0xff55,
        KeyEvent.KEYCODE_PAGE_DOWN to 0xff56, KeyEvent.KEYCODE_MOVE_END to 0xff57, KeyEvent.KEYCODE_INSERT to 0xff63,
        KeyEvent.KEYCODE_SHIFT_LEFT to 0xffe1, KeyEvent.KEYCODE_SHIFT_RIGHT to 0xffe2, KeyEvent.KEYCODE_CTRL_LEFT to 0xffe3,
        KeyEvent.KEYCODE_CTRL_RIGHT to 0xffe4, KeyEvent.KEYCODE_ALT_LEFT to 0xffe9, KeyEvent.KEYCODE_ALT_RIGHT to 0xfe03,
        KeyEvent.KEYCODE_META_LEFT to SUPER, KeyEvent.KEYCODE_META_RIGHT to 0xffec,
    )

    /** Null for keys that stay on this tablet, such as the volume. */
    fun of(event: KeyEvent): Int? {
        SPECIAL[event.keyCode]?.let { return it }
        if (event.keyCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12) return 0xffbe + event.keyCode - KeyEvent.KEYCODE_F1
        // With Ctrl the key gives no character, but the device wants to know which one it is.
        val character = event.unicodeChar.takeIf { it != 0 } ?: event.getUnicodeChar(event.metaState and KeyEvent.META_CTRL_MASK.inv())
        if (character == 0 || character and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) return null
        return if (character in 0x20..0x7e || character in 0xa0..0xff) character else 0x01000000 + character
    }
}
