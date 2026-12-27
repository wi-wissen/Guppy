package io.github.wi_wissen.goldfish.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.ClassroomDevice
import io.github.wi_wissen.goldfish.classroom.ClassroomState
import io.github.wi_wissen.goldfish.classroom.Connection
import io.github.wi_wissen.goldfish.classroom.Feature
import io.github.wi_wissen.goldfish.classroom.KioskApp
import io.github.wi_wissen.goldfish.classroom.Mark
import io.github.wi_wissen.goldfish.classroom.PictureState
import io.github.wi_wissen.goldfish.classroom.RoomSwitch
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ViewMode
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings

/** names = null: every device of the room. */
interface ClassroomActions {
    fun close() = Unit
    fun selectRoom(room: String) = Unit
    fun setRoom(switch: RoomSwitch, on: Boolean) = Unit
    fun setDevice(name: String, switch: RoomSwitch, on: Boolean) = Unit
    fun setWebfilter(settings: WebfilterSettings) = Unit
    fun open(name: String, mode: ViewMode) = Unit
    fun show(mode: ShowMode, names: Collection<String>?) = Unit
    fun stopShow() = Unit
    fun clearSigns(names: Collection<String>?) = Unit
    fun reboot(names: Collection<String>?) = Unit
    fun reset(names: Collection<String>?) = Unit
    fun powerOff(names: Collection<String>?) = Unit
    fun wake(names: Collection<String>?) = Unit
    fun kiosk(names: Collection<String>?, packages: List<String>) = Unit
}

private enum class Question(val title: Int, val text: Int, val button: Int, val feature: Feature) {
    REBOOT(R.string.ask_reboot, R.string.ask_unsaved, R.string.management_reboot, Feature.REBOOT),
    RESET(R.string.ask_reset, R.string.ask_reset_text, R.string.start_reset, Feature.RESET),
    POWER_OFF(R.string.ask_poweroff, R.string.ask_unsaved, R.string.poweroff, Feature.POWEROFF),
}

/** What a dialog is about: these devices, or null for the whole room. */
private class Asked(val question: Question, val names: List<String>?)
private class KioskFor(val names: List<String>?)

val RoomSwitch.title: Int
    get() = when (this) {
        RoomSwitch.Lock -> R.string.switch_screens
        is RoomSwitch.Blocked -> when (block) {
            Block.INTERNET -> R.string.switch_internet
            Block.WEBFILTER -> R.string.switch_webfilter
            Block.DRIVES -> R.string.switch_drives
            Block.LOCALSEND -> R.string.switch_localsend
            Block.STORAGE -> R.string.switch_storage
            Block.MEDIA -> R.string.switch_media
        }
    }

private val RoomSwitch.offeredWith: Feature
    get() = when (this) {
        RoomSwitch.Lock -> Feature.LOCK
        is RoomSwitch.Blocked -> Feature.entries.first { it.id == block.id }
    }

/** The words for a device without a current picture, or null. */
private fun ClassroomDevice.stateText(hasPicture: Boolean): Int? = when {
    connection == Connection.GONE -> R.string.device_gone
    connection == Connection.ASLEEP -> R.string.device_asleep
    connection == Connection.UNREACHABLE -> R.string.device_unreachable
    connection == Connection.CONNECTING -> R.string.device_connecting
    picture == PictureState.PRIVATE -> R.string.picture_private
    picture == PictureState.OFF -> R.string.picture_off
    picture == PictureState.PAUSED && hasPicture -> null
    picture == PictureState.NONE -> R.string.picture_none
    picture == PictureState.STARTING || !hasPicture -> R.string.picture_starting
    else -> null
}

@Composable
private fun ClassroomDevice.decoded(): ImageBitmap? = remember(thumbnail) {
    thumbnail?.let { BitmapFactory.decodeByteArray(it.bytes, 0, it.bytes.size)?.asImageBitmap() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassroomScreen(
    state: ClassroomState,
    showing: Boolean,
    actions: ClassroomActions,
    messages: SnackbarHostState = remember { SnackbarHostState() },
    pictureOf: @Composable (ClassroomDevice) -> ImageBitmap? = { it.decoded() },
) {
    var asked by remember { mutableStateOf<Asked?>(null) }
    var kiosk by remember { mutableStateOf<KioskFor?>(null) }
    var webfilter by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    // Several tiles at once, by a long press as everywhere on Android. Who has left the room is not among them any more.
    var marked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val chosen = state.devices.filter { it.name in marked }
    BackHandler(chosen.isNotEmpty()) { marked = emptyList() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val panel: @Composable ColumnScope.() -> Unit = {
            Panel(state, showing, actions, { asked = Asked(it, null) }, { kiosk = KioskFor(null) }, { webfilter = true })
        }
        Scaffold(
            snackbarHost = { SnackbarHost(messages) },
            topBar = {
                if (chosen.isNotEmpty()) {
                    ChosenBar(chosen, showing, actions, { asked = Asked(it, chosen.names()) }, { kiosk = KioskFor(chosen.names()) }) { marked = emptyList() }
                    return@Scaffold
                }
                TopAppBar(
                    title = { RoomSelect(state, actions::selectRoom) },
                    navigationIcon = {
                        val close = stringResource(R.string.close)
                        IconButton(actions::close, Modifier.semantics { contentDescription = close }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                        }
                    },
                    actions = {
                        if (showing) {
                            Button(actions::stopShow, Modifier.padding(end = 12.dp), colors = ButtonDefaults.buttonColors(Brand.Orange, Brand.DeepNavy)) {
                                Text(stringResource(R.string.show_stop))
                            }
                        }
                        if (!wide) TextButton({ sheet = true }) { Text(stringResource(R.string.devices)) }
                    },
                )
            },
        ) { inner ->
            Row(Modifier.fillMaxSize().padding(inner)) {
                if (state.devices.isEmpty()) {
                    NoDevices(state, Modifier.weight(1f))
                } else {
                    LazyVerticalGrid(
                        GridCells.Adaptive(220.dp),
                        Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = PaddingValues(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(state.devices, key = { it.name }) { device ->
                            DeviceTile(
                                device, pictureOf(device), actions, { asked = Asked(it, listOf(device.name)) }, { kiosk = KioskFor(listOf(device.name)) },
                                chosen = if (chosen.isEmpty()) null else device in chosen,
                            ) { marked = if (device.name in marked) marked - device.name else marked + device.name }
                        }
                    }
                }
                if (wide) {
                    Column(
                        Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 20.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = panel,
                    )
                }
            }
        }
        if (sheet && !wide) {
            ModalBottomSheet({ sheet = false }) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = panel,
                )
            }
        }
    }
    asked?.let { question ->
        AskDialog(question, actions) { done ->
            asked = null
            if (done) marked = emptyList()
        }
    }
    kiosk?.let { target ->
        val devices = state.devices.filter { target.names == null || it.name in target.names }
        KioskDialog(devices.flatMap { it.kioskApps }.distinctBy { it.packageName }.sortedBy { it.label }, { kiosk = null }) {
            actions.kiosk(target.names, it)
            marked = emptyList()
            kiosk = null
        }
    }
    if (webfilter) WebfilterDialog(state.webfilter, actions::setWebfilter) { webfilter = false }
}

@Composable
private fun RoomSelect(state: ClassroomState, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.classroom))
        Box(Modifier.padding(start = 16.dp)) {
            OutlinedButton({ open = true }) {
                Text(stringResource(R.string.room_name, state.room))
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
                (state.rooms + state.room).distinct().sorted().forEach { room ->
                    DropdownMenuItem({ Text(stringResource(R.string.room_name, room)) }, { open = false; onSelect(room) })
                }
            }
        }
    }
}

@Composable
private fun NoDevices(state: ClassroomState, modifier: Modifier) {
    Box(modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_tablet), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
            Text(
                stringResource(if (state.permissionEnded) R.string.permission_ended else R.string.no_devices),
                Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            if (!state.permissionEnded) {
                Text(
                    stringResource(R.string.no_devices_text, state.room),
                    Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun DeviceTile(
    device: ClassroomDevice,
    picture: ImageBitmap?,
    actions: ClassroomActions,
    ask: (Question) -> Unit,
    kiosk: () -> Unit,
    /** Null: nobody is choosing. */
    chosen: Boolean?,
    choose: () -> Unit,
) {
    val connected = device.connection == Connection.CONNECTED
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = when {
            chosen == true -> BorderStroke(4.dp, MaterialTheme.colorScheme.primary)
            device.mark != null -> BorderStroke(3.dp, Brand.Orange)
            else -> null
        },
    ) {
        val touch = if (chosen == null) {
            Modifier.combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.choose), onLongClick = choose) {
                if (connected) actions.open(device.name, ViewMode.WATCH)
            }
        } else {
            Modifier.toggleable(chosen, role = Role.Checkbox) { choose() }
        }
        Column(touch) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (picture != null && connected) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                device.stateText(picture != null)?.let {
                    Surface(color = Brand.Navy.copy(alpha = 0.82f), contentColor = Color.White, shape = RoundedCornerShape(8.dp)) {
                        Text(stringResource(it), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    }
                }
                device.mark?.let {
                    Surface(Modifier.align(Alignment.TopStart).padding(8.dp), color = Brand.Orange, contentColor = Brand.Navy, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            stringResource(if (it == Mark.NEW) R.string.mark_new else R.string.mark_restarted),
                            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                if (chosen == true) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
                device.sign?.let { sign ->
                    val label = sign.label()
                    Surface(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50)).semantics { contentDescription = label }
                            .clickable(role = Role.Button) { actions.clearSigns(listOf(device.name)) },
                        color = Brand.Amber,
                        contentColor = Brand.DeepNavy,
                        shape = RoundedCornerShape(50),
                    ) {
                        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            device.signOrder?.let { Text("$it", Modifier.padding(end = 6.dp), fontWeight = FontWeight.Bold) }
                            Icon(painterResource(sign.icon()), null, Modifier.size(20.dp))
                        }
                    }
                }
            }
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Brand.Navy, contentColor = Color.White, shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))) {
                    Text(device.seat, Modifier.padding(horizontal = 8.dp, vertical = 1.dp), fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(device.user.ifEmpty { device.name }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    if (device.blocks.isNotEmpty() || device.kiosk.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            device.blocks.sorted().forEach {
                                Icon(painterResource(it.icon()), stringResource(it.text()), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (device.kiosk.isNotEmpty()) {
                                Text(stringResource(R.string.start_kiosk), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (device.locked) Icon(Icons.Filled.Lock, stringResource(R.string.device_locked), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                if (chosen == null) DeviceMenu(device, actions, ask, kiosk, choose) else Box(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun DeviceMenu(device: ClassroomDevice, actions: ClassroomActions, ask: (Question) -> Unit, kiosk: () -> Unit, choose: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val connected = device.connection == Connection.CONNECTED
    val one = listOf(device.name)
    Box {
        val more = stringResource(R.string.more)
        IconButton({ open = true }, Modifier.semantics { contentDescription = more }) { Icon(Icons.Filled.MoreVert, null) }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            @Composable
            fun item(text: Int, checked: Boolean? = null, action: () -> Unit) = DropdownMenuItem(
                { Text(stringResource(text)) },
                { open = false; action() },
                trailingIcon = checked?.let { { Checkbox(it, null) } },
            )
            if (connected) {
                item(R.string.view_watch) { actions.open(device.name, ViewMode.WATCH) }
                if (Feature.CONTROL in device.features && device.picture != PictureState.PRIVATE) item(R.string.view_control) { actions.open(device.name, ViewMode.CONTROL) }
                HorizontalDivider()
                if (Feature.LOCK in device.features) {
                    item(if (device.locked) R.string.unlock else R.string.lock) { actions.setDevice(device.name, RoomSwitch.Lock, !device.locked) }
                }
                Block.entries.map { RoomSwitch.Blocked(it) }.filter { it.offeredWith in device.features }.forEach { switch ->
                    val on = switch.block in device.blocks
                    item(switch.block.text(), on) { actions.setDevice(device.name, switch, !on) }
                }
                HorizontalDivider()
                if (Feature.KIOSK in device.features) {
                    if (device.kiosk.isEmpty()) item(R.string.kiosk_one, action = kiosk) else item(R.string.kiosk_end) { actions.kiosk(one, emptyList()) }
                }
                if (device.sign != null) item(R.string.sign_clear) { actions.clearSigns(one) }
                Question.entries.filter { it.feature in device.features }.forEach { question -> item(question.button) { ask(question) } }
            }
            if (device.canWake) item(R.string.wake) { actions.wake(one) }
            item(R.string.choose, action = choose)
        }
    }
}

private fun List<ClassroomDevice>.names() = map { it.name }

/** What can be done with several devices. A block is on when all of them have it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChosenBar(chosen: List<ClassroomDevice>, showing: Boolean, actions: ClassroomActions, ask: (Question) -> Unit, kiosk: () -> Unit, end: () -> Unit) {
    val there = chosen.filter { it.connection == Connection.CONNECTED }
    val names = chosen.names()
    fun able(feature: Feature) = there.filter { feature in it.features }
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.chosen, chosen.size, chosen.size), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) },
        navigationIcon = {
            val label = stringResource(R.string.choose_end)
            IconButton(end, Modifier.semantics { contentDescription = label }) { Icon(Icons.Filled.Close, null) }
        },
        actions = {
            val lockable = able(Feature.LOCK)
            if (lockable.isNotEmpty()) {
                val locked = lockable.all { it.locked }
                TextButton({ lockable.forEach { actions.setDevice(it.name, RoomSwitch.Lock, !locked) } }) { Text(stringResource(if (locked) R.string.unlock else R.string.lock)) }
            }
            if (!showing && there.isNotEmpty()) {
                TextButton({ actions.show(ShowMode.FULLSCREEN, there.names()); end() }) { Text(stringResource(R.string.show_start)) }
            }
            var open by remember { mutableStateOf(false) }
            Box {
                val more = stringResource(R.string.more)
                IconButton({ open = true }, Modifier.semantics { contentDescription = more }) { Icon(Icons.Filled.MoreVert, null) }
                DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
                    @Composable
                    fun item(text: Int, checked: Boolean? = null, action: () -> Unit) = DropdownMenuItem(
                        { Text(stringResource(text)) },
                        { open = false; action() },
                        trailingIcon = checked?.let { { Checkbox(it, null) } },
                    )
                    Block.entries.map { RoomSwitch.Blocked(it) }.forEach { switch ->
                        val devices = able(switch.offeredWith)
                        if (devices.isEmpty()) return@forEach
                        val on = devices.all { switch.block in it.blocks }
                        item(switch.block.text(), on) { devices.forEach { actions.setDevice(it.name, switch, !on) } }
                    }
                    if (there.isNotEmpty()) HorizontalDivider()
                    if (able(Feature.KIOSK).isNotEmpty()) {
                        if (there.any { it.kiosk.isNotEmpty() }) item(R.string.kiosk_end) { actions.kiosk(names, emptyList()) } else item(R.string.kiosk_one, action = kiosk)
                    }
                    if (chosen.any { it.sign != null }) item(R.string.signs_clear) { actions.clearSigns(names) }
                    Question.entries.filter { able(it.feature).isNotEmpty() }.forEach { question -> item(question.button) { ask(question) } }
                    if (chosen.any { it.canWake }) item(R.string.wake) { actions.wake(chosen.filter { it.canWake }.names()) }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}

/** "Alle Geräte", in the order of Goldfish OS. */
@Composable
private fun ColumnScope.Panel(
    state: ClassroomState,
    showing: Boolean,
    actions: ClassroomActions,
    ask: (Question) -> Unit,
    kiosk: () -> Unit,
    webfilter: () -> Unit,
) {
    val offered = state.devices.filter { it.connection == Connection.CONNECTED }.flatMap { it.features }.toSet()
    Text(stringResource(R.string.all_devices), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleLarge)
    Part(R.string.group_lock) {
        RoomSwitch.ALL.forEach { switch ->
            val current = state.switches[switch]
            val on = current?.on == true
            Row(
                Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { actions.setRoom(switch, it) }.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(switch.title), Modifier.weight(1f))
                current?.count?.let {
                    Text(stringResource(R.string.count_of, it.on, it.of), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                if (switch == RoomSwitch.Blocked(Block.WEBFILTER)) {
                    val label = stringResource(R.string.webfilter_set)
                    IconButton(webfilter, Modifier.semantics { contentDescription = label }) { Icon(Icons.Filled.Settings, null, Modifier.size(20.dp)) }
                }
                Switch(on, null, Modifier.padding(start = 8.dp))
            }
        }
    }
    Part(R.string.group_show) {
        var mode by rememberSaveable { mutableStateOf(ShowMode.FULLSCREEN) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            listOf(ShowMode.FULLSCREEN to R.string.show_fullscreen, ShowMode.WINDOW to R.string.show_window).forEachIndexed { index, (value, text) ->
                SegmentedButton(mode == value, { mode = value }, SegmentedButtonDefaults.itemShape(index, 2)) { Text(stringResource(text)) }
            }
        }
        if (showing) {
            PanelButton(R.string.show_stop, danger = true, onClick = actions::stopShow)
        } else {
            PanelButton(R.string.show_start) { actions.show(mode, null) }
        }
    }
    Part(R.string.group_signs) {
        PanelButton(R.string.signs_clear, enabled = state.devices.any { it.sign != null }) { actions.clearSigns(null) }
    }
    Part(R.string.group_power) {
        if (state.devices.any { it.canWake }) PanelButton(R.string.wake_all) { actions.wake(null) }
        PanelButton(R.string.reboot_all, enabled = Feature.REBOOT in offered) { ask(Question.REBOOT) }
        if (Feature.RESET in offered) PanelButton(R.string.reset_all) { ask(Question.RESET) }
        if (Feature.KIOSK in offered) PanelButton(R.string.kiosk_all, onClick = kiosk)
        if (state.devices.any { it.kiosk.isNotEmpty() }) PanelButton(R.string.kiosk_end) { actions.kiosk(null, emptyList()) }
        if (Feature.POWEROFF in offered) PanelButton(R.string.poweroff_all, danger = true) { ask(Question.POWER_OFF) }
    }
}

@Composable
private fun Part(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            stringResource(title),
            Modifier.padding(start = 16.dp, bottom = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(vertical = 4.dp), content = content)
        }
    }
}

@Composable
private fun PanelButton(text: Int, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(
        onClick,
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
    ) { Text(stringResource(text), Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
}

@Composable
private fun AskDialog(asked: Asked, actions: ClassroomActions, close: (done: Boolean) -> Unit) {
    val names = asked.names
    val whom = names?.let { it.singleOrNull() ?: pluralStringResource(R.plurals.some_devices, it.size, it.size) } ?: stringResource(R.string.all_devices)
    AlertDialog(
        onDismissRequest = { close(false) },
        title = { Text(stringResource(asked.question.title, whom)) },
        text = { Text(stringResource(asked.question.text)) },
        confirmButton = {
            Button({
                when (asked.question) {
                    Question.REBOOT -> actions.reboot(names)
                    Question.RESET -> actions.reset(names)
                    Question.POWER_OFF -> actions.powerOff(names)
                }
                close(true)
            }) { Text(stringResource(asked.question.button)) }
        },
        dismissButton = { TextButton({ close(false) }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun KioskDialog(apps: List<KioskApp>, close: () -> Unit, start: (List<String>) -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.start_kiosk)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(if (apps.isEmpty()) R.string.kiosk_dialog_none else R.string.kiosk_dialog_text), Modifier.padding(bottom = 8.dp))
                apps.forEach { app ->
                    val on = app.packageName in chosen
                    Row(
                        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + app.packageName else chosen - app.packageName }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, null)
                        Text(app.label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { Button({ start(chosen.toList()) }, enabled = chosen.isNotEmpty()) { Text(stringResource(R.string.start)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Every change applies at once, as in Goldfish OS. */
@Composable
fun WebfilterDialog(settings: WebfilterSettings, onChange: (WebfilterSettings) -> Unit, close: () -> Unit) {
    val allow = settings.mode == WebfilterSettings.Mode.ALLOW
    fun change(
        mode: WebfilterSettings.Mode = settings.mode,
        categories: Set<WebfilterSettings.Category> = settings.categories,
        sites: List<String> = if (allow) settings.allow else settings.block,
    ) = onChange(WebfilterSettings(mode, categories, if (allow) settings.block else sites, if (allow) sites else settings.allow))
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.switch_webfilter)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(
                    Triple(WebfilterSettings.Mode.BLOCK, R.string.webfilter_block, R.string.webfilter_block_hint),
                    Triple(WebfilterSettings.Mode.ALLOW, R.string.webfilter_allow, R.string.webfilter_allow_hint),
                ).forEach { (mode, title, hint) ->
                    Choice(title, hint, Modifier.selectable(settings.mode == mode, role = Role.RadioButton) { change(mode = mode) }) {
                        RadioButton(settings.mode == mode, null)
                    }
                }
                if (!allow) {
                    Heading(R.string.webfilter_categories)
                    listOf(
                        Triple(WebfilterSettings.Category.AI, R.string.webfilter_ai, R.string.webfilter_ai_hint),
                        Triple(WebfilterSettings.Category.GAMES, R.string.webfilter_games, R.string.webfilter_games_hint),
                    ).forEach { (category, title, hint) ->
                        val on = category in settings.categories
                        Choice(title, hint, Modifier.toggleable(on, role = Role.Checkbox) { change(categories = if (it) settings.categories + category else settings.categories - category) }) {
                            Checkbox(on, null)
                        }
                    }
                }
                Heading(if (allow) R.string.webfilter_allowed else R.string.webfilter_more)
                val sites = if (allow) settings.allow else settings.block
                sites.forEach { site ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(WebfilterSettings.shown(site), Modifier.weight(1f))
                        val remove = stringResource(R.string.remove)
                        IconButton({ change(sites = sites - site) }, Modifier.semantics { contentDescription = remove }) { Icon(Icons.Filled.Close, null) }
                    }
                }
                AddSite { change(sites = (sites + it).distinct()) }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Heading(text: Int) =
    Text(stringResource(text), Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)

@Composable
private fun Choice(title: Int, hint: Int, modifier: Modifier, mark: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        mark()
        Column(Modifier.padding(start = 12.dp)) {
            Text(stringResource(title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AddSite(onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    val add = {
        val site = WebfilterSettings.site(text)
        bad = site == null && text.isNotBlank()
        if (site != null) {
            onAdd(site)
            text = ""
        }
    }
    OutlinedTextField(
        text,
        { text = it; bad = false },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.webfilter_add)) },
        singleLine = true,
        isError = bad,
        supportingText = if (bad) { { Text(stringResource(R.string.webfilter_bad)) } } else null,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
        trailingIcon = {
            val label = stringResource(R.string.add)
            IconButton(add, Modifier.semantics { contentDescription = label }) { Icon(Icons.Filled.Add, null) }
        },
    )
}
