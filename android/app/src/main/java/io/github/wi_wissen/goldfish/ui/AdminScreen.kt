package io.github.wi_wissen.goldfish.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.admin.FactoryResetProtection
import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.config.Versions
import io.github.wi_wissen.goldfish.projector.Projector
import io.github.wi_wissen.goldfish.apps.AppResult
import io.github.wi_wissen.goldfish.apps.HandState
import io.github.wi_wissen.goldfish.devicetest.TestItem
import io.github.wi_wissen.goldfish.devicetest.TestResult
import io.github.wi_wissen.goldfish.devicetest.TestVerdict

enum class AdminSection(@StringRes val title: Int) {
    DEVICE(R.string.section_device),
    WIFI(R.string.section_wifi),
    APPS(R.string.section_apps),
    KIOSK(R.string.section_kiosk),
    USERS(R.string.section_users),
    SERVER(R.string.section_server),
    PROTECTION(R.string.section_protection),
    TEST(R.string.section_test),
    MANAGEMENT(R.string.section_management),
}

data class AppRow(val packageName: String, val label: String, val version: String?, val result: AppResult?)
data class KioskChoice(val packageName: String, val label: String)

/** Whether this tablet can be seen in the classroom, or lead it. */
enum class ClassroomKey {
    /** No school key at all. */
    OFF,
    READY,

    /** The school server has not signed the certificate yet. */
    WAITING,

    /** Without a school server only classroom.json helps. */
    NEEDS_KEY,

    /** A teacher tablet with the locked key of the server: "Klassenraum" asks for the admin password once. */
    LOCKED,
}

data class AdminState(
    /** Opened with the main password. With the admin password the rest stays visible and says why it is closed. */
    val hasMain: Boolean = true,
    val name: String = "",
    val room: String = "",
    val number: String = "",
    val teacher: Boolean = false,
    val schoolKey: String? = null,
    val classroom: ClassroomKey = ClassroomKey.READY,
    /** Why the school server signs nothing, for [ClassroomKey.WAITING]. */
    val refused: String? = null,
    /** There is no school server, and the private key is given away: a new name or role needs classroom.json again. */
    val renamedNeedsKey: Boolean = false,
    val model: String = "",
    val version: String = "",
    val versions: Versions = Versions.NONE,
    val testingChannel: Boolean = false,
    val ssid: String = "",
    val wifiOpen: Boolean = false,
    val wifiHidden: Boolean = false,
    val apps: List<AppRow> = emptyList(),
    /** What android.json puts on the start screen and this tablet leaves out. */
    val homeWithout: List<String> = emptyList(),
    /** An app from a file, step by step. */
    val byHand: HandState? = null,
    val updating: Boolean = false,
    val selfUpdate: AppResult? = null,
    val kioskEnabled: Boolean = false,
    val kioskPackages: Set<String> = emptySet(),
    val kioskChoices: List<KioskChoice> = emptyList(),
    /** Switched on, but nothing of it is on this tablet, so it does not hold. */
    val kioskIdle: Boolean = false,
    val kioskUntil: String? = null,
    /** The kiosk should have no files, but the tablet does not let the file app be stopped. */
    val kioskFilesGap: Boolean = false,
    /** Text of the rule and whether it is in force. */
    val rules: List<Pair<Int, Boolean>> = emptyList(),
    val recovery: FactoryResetProtection? = null,
    /** Null on a teacher tablet, where Android's settings are open. */
    val settingsGaps: List<String>? = null,
    val projector: Projector.State = Projector.State.READY,
    val usbOpen: Boolean = false,
    /** Time of the last reset and what it could not do. */
    val lastReset: Pair<String, String?>? = null,
    val test: Map<TestItem, TestResult> = emptyMap(),
    val testRunning: Boolean = false,
    val server: ServerView = ServerView(),
    /** The names of the further accounts. */
    val accounts: List<String> = emptyList(),
    /** Files that are not on a drive yet. */
    val unsaved: Int = 0,
    /** Rights only a setup over USB or the admin can give. */
    val missing: List<MissingRight> = emptyList(),
)

enum class MissingRight(val title: Int, val hint: Int, val canAsk: Boolean) {
    FILES(R.string.right_files, R.string.right_files_hint, true),
    INPUT(R.string.right_input, R.string.right_input_hint, true),
    NOTICES(R.string.right_notices, R.string.right_notices_hint, true),
    CAPTURE(R.string.right_capture, R.string.right_capture_hint, false),
    DARK(R.string.right_dark, R.string.right_dark_hint, false),
}

data class ServerView(val name: String? = null, val code: String = "", val problem: String? = null, val keepsOldPassword: Boolean = false)

/** Everything that stores something returns the problem as text, or null when it worked. */
interface AdminActions {
    fun close() = Unit

    /** Back to the page of the password, for the main one. */
    fun askMain() = Unit

    /** classroom.json from a file. */
    fun chooseKey() = Unit
    suspend fun saveDevice(room: String, number: String, teacher: Boolean): String? = null
    suspend fun saveWifi(ssid: String, password: String?, hidden: Boolean): String? = null
    fun checkUpdates() = Unit

    /** Of Guppy and Android. */
    fun updateNow() = Unit

    /** Android's own page, where a person can search. */
    fun openAndroidUpdates() = Unit
    fun chooseApp() = Unit
    fun installApp() = Unit
    fun dismissApp() = Unit
    suspend fun saveKiosk(enabled: Boolean, packages: Set<String>): String? = null
    fun arrange() = Unit
    fun startKiosk(packages: Set<String>) = Unit
    fun stopKiosk() = Unit
    fun setUsbOpen(open: Boolean) = Unit
    fun runTest() = Unit
    /** The code of the server at [address] to compare, or null and a sentence. */
    suspend fun inspectServer(address: String): Pair<String?, String?> = null to null
    suspend fun pairServer(password: CharArray): String? = null
    suspend fun unpairServer() = Unit
    suspend fun syncServer() = Unit
    suspend fun addAccount(name: String, password: String): String? = null
    suspend fun removeAccount(name: String): String? = null
    fun askRight(right: MissingRight) = Unit

    /** They close again when the start screen comes, at the latest after [SettingsGuard.OPEN_MINUTES]. */
    fun openSettings() = Unit
    fun noteTest(item: TestItem, ok: Boolean) = Unit
    fun showLockPage() = Unit
    fun reset() = Unit
    fun reboot() = Unit
    suspend fun removeManagement(): Boolean = true
}

/** What the password page shows below the field. */
sealed interface LoginMessage {
    data object Wrong : LoginMessage
    data class Wait(val time: String) : LoginMessage
}

@Composable
fun LoginScreen(checking: Boolean, message: LoginMessage?, main: Boolean, onMain: (Boolean) -> Unit, onCancel: () -> Unit, onOpen: (String) -> Unit) {
    // Not saveable on purpose: the password must not land in the saved state of the activity.
    var password by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(message) { if (message != null) password = "" }
    val blocked = message is LoginMessage.Wait
    val open = { if (password.isNotEmpty() && !checking && !blocked) onOpen(password) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.admin_title), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(R.string.login_text),
                Modifier.padding(top = 8.dp, bottom = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PasswordField(
                password,
                { password = it },
                stringResource(if (main) R.string.login_main_password else R.string.login_password),
                Modifier.focusRequester(focus).widthIn(max = 420.dp).fillMaxWidth(),
                error = when (message) {
                    is LoginMessage.Wait -> stringResource(R.string.login_wait, message.time)
                    LoginMessage.Wrong -> stringResource(R.string.login_wrong)
                    null -> null
                },
                onDone = open,
            )
            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onCancel) { Text(stringResource(R.string.cancel)) }
                Button(open, enabled = password.isNotEmpty() && !checking && !blocked) {
                    if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(stringResource(R.string.login_open))
                }
            }
            TextButton({ password = ""; onMain(!main) }, Modifier.padding(top = 12.dp), enabled = !checking) {
                Text(stringResource(if (main) R.string.login_with_admin else R.string.login_with_main))
            }
        }
    }
}

@Composable
internal fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    onDone: () -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value,
        onChange,
        modifier,
        enabled = enabled,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            val text = stringResource(if (visible) R.string.password_hide else R.string.password_show)
            IconButton({ visible = !visible }, Modifier.semantics { contentDescription = text }) {
                Icon(painterResource(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye), null)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(state: AdminState, actions: AdminActions, start: AdminSection = AdminSection.DEVICE) {
    var section by rememberSaveable { mutableStateOf(start) }
    val messages = remember { SnackbarHostState() }
    Scaffold(
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.admin_title), style = MaterialTheme.typography.titleLarge)
                        Text(state.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    val close = stringResource(R.string.close)
                    IconButton(actions::close, Modifier.semantics { contentDescription = close }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner).imePadding()) {
            if (maxWidth >= 720.dp) {
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.width(260.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AdminSection.entries.forEach {
                            NavigationDrawerItem(
                                label = { Text(stringResource(it.title)) },
                                selected = it == section,
                                onClick = { section = it },
                                icon = { Icon(it.icon(), null) },
                                colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = MaterialTheme.colorScheme.background),
                            )
                        }
                    }
                    Page(section, state, actions, messages, Modifier.weight(1f))
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    PrimaryScrollableTabRow(section.ordinal) {
                        AdminSection.entries.forEach {
                            Tab(it == section, { section = it }, text = { Text(stringResource(it.title)) })
                        }
                    }
                    Page(section, state, actions, messages, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AdminSection.icon(): Painter = when (this) {
    AdminSection.DEVICE -> painterResource(R.drawable.ic_tablet)
    AdminSection.WIFI -> painterResource(R.drawable.ic_wifi)
    AdminSection.APPS -> painterResource(R.drawable.ic_apps)
    AdminSection.KIOSK -> rememberVectorPainter(Icons.Filled.Lock)
    AdminSection.USERS -> painterResource(R.drawable.ic_person)
    AdminSection.SERVER -> painterResource(R.drawable.ic_web)
    AdminSection.PROTECTION -> painterResource(R.drawable.ic_shield)
    AdminSection.TEST -> rememberVectorPainter(Icons.Filled.Build)
    AdminSection.MANAGEMENT -> rememberVectorPainter(Icons.Filled.Settings)
}

@Composable
private fun Page(section: AdminSection, state: AdminState, actions: AdminActions, messages: SnackbarHostState, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp).widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (section) {
            AdminSection.DEVICE -> DevicePage(state, actions, messages)
            AdminSection.WIFI -> WifiPage(state, actions, messages)
            AdminSection.APPS -> AppsPage(state, actions)
            AdminSection.KIOSK -> KioskPage(state, actions, messages)
            AdminSection.USERS -> UsersPage(state.accounts, state.hasMain, actions, messages)
            AdminSection.SERVER -> ServerPage(state.server, state.hasMain, actions)
            AdminSection.PROTECTION -> ProtectionPage(state, actions)
            AdminSection.TEST -> TestPage(state, actions)
            AdminSection.MANAGEMENT -> ManagementPage(state, actions, messages)
        }
    }
}

/** What only the main password opens stays visible. This says why it does not react, and leads to the password. */
@Composable
internal fun NeedsMain(hasMain: Boolean, actions: AdminActions) {
    if (hasMain) return
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, Modifier.size(20.dp))
            Text(stringResource(R.string.needs_main_note), Modifier.weight(1f).padding(horizontal = 12.dp))
            TextButton(actions::askMain, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) { Text(stringResource(R.string.needs_main_enter)) }
        }
    }
}

@Composable
private fun DevicePage(state: AdminState, actions: AdminActions, messages: SnackbarHostState) {
    var room by rememberSaveable(state.room) { mutableStateOf(state.room) }
    var number by rememberSaveable(state.number) { mutableStateOf(state.number) }
    var teacher by rememberSaveable(state.teacher) { mutableStateOf(state.teacher) }
    NeedsMain(state.hasMain, actions)
    if (!state.teacher) MissingRights(state.missing.filter { it == MissingRight.INPUT || it == MissingRight.NOTICES }, state.hasMain, actions)
    ClassroomRow(state, actions)
    Group {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(room, { room = it }, Modifier.weight(1f), enabled = state.hasMain, label = { Text(stringResource(R.string.device_room)) }, singleLine = true, keyboardOptions = ExactName)
            OutlinedTextField(number, { number = it }, Modifier.weight(1f), enabled = state.hasMain, label = { Text(stringResource(R.string.device_number)) }, singleLine = true, keyboardOptions = ExactName)
        }
        SwitchRow(stringResource(R.string.device_teacher), stringResource(R.string.device_teacher_hint), teacher, state.hasMain) { teacher = it }
        if (state.renamedNeedsKey && state.hasMain && (room != state.room || number != state.number || teacher != state.teacher)) {
            Text(
                stringResource(R.string.classroom_rename_hint),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SaveRow(state.hasMain && (room != state.room || number != state.number || teacher != state.teacher), messages) {
            actions.saveDevice(room, number, teacher)
        }
    }
    Group {
        InfoRow(stringResource(R.string.device_name), state.name)
        InfoRow(
            stringResource(R.string.device_school_key),
            state.schoolKey ?: stringResource(R.string.device_school_key_missing),
        )
        InfoRow(stringResource(R.string.device_model), state.model)
        InfoRow(
            stringResource(R.string.device_projector),
            stringResource(
                when (state.projector) {
                    Projector.State.READY -> R.string.device_projector_ready
                    Projector.State.NO_PAGE -> R.string.device_projector_none
                },
            ),
        )
        InfoRow(
            stringResource(R.string.device_updates),
            stringResource(if (state.testingChannel) R.string.channel_testing else R.string.channel_stable),
        )
    }
    var updating by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.versions_title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    Group {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { VersionLines(state.versions) }
        ActionRow(stringResource(R.string.apps_check), stringResource(R.string.update_hint)) {
            OutlinedButton(actions::checkUpdates, enabled = !state.updating) { Text(stringResource(if (state.updating) R.string.apps_checking else R.string.apps_check)) }
        }
        if (state.versions.isWaiting) ActionRow(stringResource(R.string.update_now), stringResource(R.string.update_now_hint)) {
            OutlinedButton({ updating = true }) { Text(stringResource(R.string.update_now)) }
        }
        ActionRow(stringResource(R.string.update_android), stringResource(R.string.update_android_hint)) {
            OutlinedButton(actions::openAndroidUpdates, enabled = state.hasMain) { Text(stringResource(R.string.login_open)) }
        }
    }
    if (updating) {
        UpdateDialog(state.name, { updating = false }) {
            updating = false
            actions.updateNow()
        }
    }
}

/** Only if something is missing for the classroom. */
@Composable
private fun ClassroomRow(state: AdminState, actions: AdminActions) {
    val text = when (state.classroom) {
        ClassroomKey.OFF, ClassroomKey.READY -> return
        ClassroomKey.WAITING -> state.refused ?: stringResource(R.string.classroom_waiting)
        ClassroomKey.NEEDS_KEY -> stringResource(R.string.classroom_needs_key)
        ClassroomKey.LOCKED -> stringResource(R.string.classroom_locked)
    }
    Group {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StatusRow(stringResource(R.string.classroom), text, false) }
            if (state.classroom == ClassroomKey.NEEDS_KEY) {
                OutlinedButton(actions::chooseKey, Modifier.padding(end = 16.dp), enabled = state.hasMain) { Text(stringResource(R.string.classroom_choose_key)) }
            }
        }
    }
}

@Composable
private fun WifiPage(state: AdminState, actions: AdminActions, messages: SnackbarHostState) {
    var ssid by rememberSaveable(state.ssid) { mutableStateOf(state.ssid) }
    var password by remember(state.ssid) { mutableStateOf("") }
    var open by rememberSaveable(state.wifiOpen) { mutableStateOf(state.wifiOpen) }
    var hidden by rememberSaveable(state.wifiHidden) { mutableStateOf(state.wifiHidden) }
    // Another network cannot use the stored password.
    val keeps = state.ssid.isNotEmpty() && ssid == state.ssid && !state.wifiOpen
    Text(stringResource(R.string.wifi_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    NeedsMain(state.hasMain, actions)
    Group {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), enabled = state.hasMain, label = { Text(stringResource(R.string.wifi_name)) }, singleLine = true, keyboardOptions = ExactName)
            PasswordField(
                password,
                { password = it },
                stringResource(R.string.wifi_password),
                Modifier.fillMaxWidth(),
                hint = if (keeps && !open) stringResource(R.string.wifi_password_keep) else null,
                enabled = !open && state.hasMain,
            )
        }
        SwitchRow(stringResource(R.string.wifi_open), null, open, state.hasMain) { open = it }
        SwitchRow(stringResource(R.string.wifi_hidden), null, hidden, state.hasMain) { hidden = it }
        val changed = ssid != state.ssid || open != state.wifiOpen || hidden != state.wifiHidden || password.isNotEmpty()
        SaveRow(state.hasMain && changed && ssid.isNotEmpty() && (open || keeps || password.isNotEmpty()), messages) {
            val problem = actions.saveWifi(ssid, if (open) "" else password.ifEmpty { null }, hidden)
            if (problem == null) password = ""
            problem
        }
    }
}

@Composable
private fun AppsPage(state: AdminState, actions: AdminActions) {
    state.byHand?.let { HandDialog(it, actions) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(actions::checkUpdates, enabled = !state.updating) {
            Text(stringResource(if (state.updating) R.string.apps_checking else R.string.apps_check))
        }
        OutlinedButton(actions::chooseApp, enabled = !state.updating && state.byHand == null) { Text(stringResource(R.string.hand_title)) }
        OutlinedButton(actions::arrange) { Text(stringResource(R.string.arrange_title)) }
        if (state.updating) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
    }
    Group {
        if (state.apps.isEmpty()) InfoRow(stringResource(R.string.apps_none), null)
        state.apps.forEach { app ->
            val text = app.result?.let { stringResource(it.text()) }
                ?: stringResource(if (app.version == null) R.string.app_missing else R.string.app_installed)
            StatusRow(app.label, listOfNotNull(app.version, text).joinToString(" · "), app.result?.ok ?: (app.version != null))
        }
    }
    if (state.homeWithout.isNotEmpty()) {
        Text(stringResource(R.string.apps_home), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Group { state.homeWithout.forEach { StatusRow(it, stringResource(if ("://" in it) R.string.apps_home_page else R.string.apps_home_app), false) } }
    }
    Group {
        StatusRow(
            stringResource(R.string.app_name),
            listOfNotNull(state.version, state.selfUpdate?.let { stringResource(it.text()) }).joinToString(" · "),
            state.selfUpdate?.ok ?: true,
        )
    }
}

private fun AppResult.text(): Int = when (this) {
    AppResult.CURRENT -> R.string.app_current
    AppResult.UPDATED -> R.string.app_updated
    AppResult.CHECKING -> R.string.app_checking
    AppResult.LOADING -> R.string.app_loading
    AppResult.INSTALLING -> R.string.app_installing
    AppResult.WRONG_SIGNER -> R.string.app_wrong_signer
    AppResult.WRONG_PACKAGE -> R.string.app_wrong_package
    AppResult.NO_EXTRA_FILES -> R.string.app_no_extra_files
    AppResult.NO_SPACE -> R.string.app_no_space
    AppResult.WRONG_PROCESSOR -> R.string.app_wrong_processor
    AppResult.DAMAGED -> R.string.app_damaged
    AppResult.OLDER -> R.string.app_older
    AppResult.NOT_FOUND -> R.string.app_not_found
    AppResult.NO_CONNECTION -> R.string.app_no_connection
    AppResult.REFUSED -> R.string.app_refused
    AppResult.NO_SERVER -> R.string.app_no_server
}

@Composable
private fun KioskPage(state: AdminState, actions: AdminActions, messages: SnackbarHostState) {
    var enabled by rememberSaveable(state.kioskEnabled) { mutableStateOf(state.kioskEnabled) }
    var chosen by remember(state.kioskPackages) { mutableStateOf(state.kioskPackages) }
    Text(stringResource(R.string.kiosk_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.kioskFilesGap) Text(stringResource(R.string.kiosk_files_gap), color = MaterialTheme.colorScheme.error)
    Group {
        SwitchRow(stringResource(R.string.kiosk_on), when {
            enabled && chosen.isEmpty() -> stringResource(R.string.kiosk_choose)
            enabled && state.kioskIdle -> stringResource(R.string.kiosk_idle)
            else -> null
        }, enabled) { enabled = it }
        state.kioskChoices.forEach { app ->
            val checked = app.packageName in chosen
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(checked, role = Role.Checkbox) { chosen = if (it) chosen + app.packageName else chosen - app.packageName }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked, null)
                Text(app.label, Modifier.padding(start = 16.dp))
            }
        }
        SaveRow((enabled != state.kioskEnabled || chosen != state.kioskPackages) && (!enabled || chosen.isNotEmpty()), messages) {
            actions.saveKiosk(enabled, chosen)
        }
    }
    Group {
        ActionRow(
            stringResource(R.string.kiosk_temporary),
            state.kioskUntil?.let { stringResource(R.string.kiosk_running, it) } ?: stringResource(R.string.kiosk_temporary_hint),
        ) {
            if (state.kioskUntil == null) {
                Button({ actions.startKiosk(chosen) }, enabled = chosen.isNotEmpty()) { Text(stringResource(R.string.start)) }
            } else {
                OutlinedButton(actions::stopKiosk) { Text(stringResource(R.string.stop)) }
            }
        }
    }
}

@Composable
private fun ServerPage(server: ServerView, hasMain: Boolean, actions: AdminActions) {
    var address by rememberSaveable { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val run = rememberAction()
    fun work(action: suspend () -> Unit) = run {
        busy = true
        problem = null
        try {
            action()
        } finally {
            busy = false
        }
    }
    Text(stringResource(if (server.name == null) R.string.server_none_hint else R.string.server_admin_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
    NeedsMain(hasMain, actions)
    if (server.name != null) {
        if (server.keepsOldPassword) Text(stringResource(R.string.server_old_password), color = MaterialTheme.colorScheme.error)
        Group {
            StatusRow(stringResource(R.string.server_connected, server.name), server.problem, server.problem == null)
            InfoRow(stringResource(R.string.server_code), server.code)
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                OutlinedButton({ work { actions.unpairServer() } }, enabled = !busy && hasMain) { Text(stringResource(R.string.server_disconnect)) }
                Button({ work { actions.syncServer() } }, enabled = !busy) { Text(stringResource(R.string.server_sync)) }
            }
        }
        return
    }
    Group {
        StatusRow(stringResource(R.string.server_none), server.problem, if (server.problem == null) null else false)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            OutlinedTextField(
                address,
                { address = it; problem = null },
                Modifier.fillMaxWidth(),
                enabled = hasMain,
                label = { Text(stringResource(R.string.server_address)) },
                singleLine = true,
                isError = problem != null && code == null,
                supportingText = problem?.takeIf { code == null }?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button({
                    work {
                        val (found, text) = actions.inspectServer(address.trim())
                        code = found
                        problem = text
                    }
                }, enabled = !busy && hasMain && address.isNotBlank()) { Text(stringResource(R.string.server_connect)) }
            }
        }
    }
    code?.let { shown ->
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { code = null },
            title = { Text(stringResource(R.string.server_code)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(shown, style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.server_compare))
                    PasswordField(password, { password = it }, stringResource(R.string.server_main_password), Modifier.fillMaxWidth(), error = problem, enabled = !busy)
                }
            },
            confirmButton = {
                Button({
                    val typed = password.toCharArray()
                    password = ""
                    work {
                        problem = actions.pairServer(typed)
                        if (problem == null) code = null
                    }
                }, enabled = !busy && password.isNotEmpty()) { Text(stringResource(R.string.server_connect)) }
            },
            dismissButton = { TextButton({ code = null; problem = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MissingRights(rights: List<MissingRight>, hasMain: Boolean, actions: AdminActions) {
    if (rights.isEmpty()) return
    Group {
        rights.forEach { right ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { StatusRow(stringResource(right.title), stringResource(right.hint), false) }
                if (right.canAsk) {
                    OutlinedButton({ actions.askRight(right) }, Modifier.padding(end = 16.dp), enabled = hasMain) { Text(stringResource(R.string.right_allow)) }
                }
            }
        }
    }
}

@Composable
private fun ProtectionPage(state: AdminState, actions: AdminActions) {
    NeedsMain(state.hasMain, actions)
    MissingRights(state.missing, state.hasMain, actions)
    Group {
        state.rules.forEach { (text, active) -> StatusRow(stringResource(text), null, active) }
        state.settingsGaps?.let { gaps ->
            StatusRow(
                stringResource(if (gaps.isEmpty()) R.string.rule_settings else R.string.rule_settings_gaps),
                gaps.joinToString().ifEmpty { null },
                gaps.isEmpty(),
            )
        }
        StatusRow(
            stringResource(
                when (state.recovery) {
                    FactoryResetProtection.ACTIVE -> R.string.rule_recovery
                    FactoryResetProtection.UNSUPPORTED -> R.string.rule_recovery_unsupported
                    else -> R.string.rule_recovery_none
                },
            ),
            null,
            state.recovery == FactoryResetProtection.ACTIVE,
        )
    }
    Group {
        SwitchRow(stringResource(R.string.usb_open), stringResource(R.string.usb_open_hint), state.usbOpen, state.hasMain, actions::setUsbOpen)
    }
    Group {
        val reset = state.lastReset
        StatusRow(
            stringResource(R.string.last_reset),
            when {
                reset == null -> stringResource(R.string.last_reset_never)
                reset.second == null -> stringResource(R.string.last_reset_ok, reset.first)
                else -> stringResource(R.string.last_reset_failed, reset.first, reset.second.orEmpty())
            },
            reset?.second == null,
        )
    }
}

@Composable
private fun TestPage(state: AdminState, actions: AdminActions) {
    Text(stringResource(R.string.test_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(actions::runTest, enabled = !state.testRunning) {
            Text(stringResource(if (state.testRunning) R.string.test_running else R.string.test_run))
        }
        if (state.testRunning) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
    }
    Group {
        TestItem.entries.forEach { item ->
            val result = state.test[item] ?: TestResult(TestVerdict.OPEN)
            val verdict = stringResource(
                when (result.verdict) {
                    TestVerdict.OPEN -> R.string.test_open
                    TestVerdict.OK -> R.string.test_ok
                    TestVerdict.FAILED -> R.string.test_failed
                },
            )
            StatusRow(
                stringResource(item.text()),
                listOf(verdict, result.detail).filter(String::isNotEmpty).joinToString(" · "),
                when (result.verdict) {
                    TestVerdict.OPEN -> null
                    TestVerdict.OK -> true
                    TestVerdict.FAILED -> false
                },
            )
            if (item.manual) {
                Row(Modifier.padding(start = 48.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item == TestItem.LOCK_PAGE) {
                        TextButton(actions::showLockPage) { Text(stringResource(R.string.test_lock_page_show)) }
                    }
                    TextButton({ actions.noteTest(item, true) }) { Text(stringResource(R.string.test_works)) }
                    TextButton({ actions.noteTest(item, false) }) { Text(stringResource(R.string.test_works_not)) }
                }
            }
        }
    }
}

private fun TestItem.text(): Int = when (this) {
    TestItem.DEVICE_OWNER -> R.string.test_device_owner
    TestItem.CAPTURE -> R.string.test_capture
    TestItem.FILES -> R.string.test_files
    TestItem.DRIVES -> R.string.test_drives
    TestItem.ACCESSIBILITY -> R.string.test_accessibility
    TestItem.NOTICES -> R.string.test_notices
    TestItem.SETTINGS -> R.string.test_settings
    TestItem.NETWORK -> R.string.test_network
    TestItem.CLEAR_APPS -> R.string.test_clear_apps
    TestItem.WEB_VIEW -> R.string.test_web_view
    TestItem.FACTORY_RESET -> R.string.test_factory_reset
    TestItem.LOCK_PAGE -> R.string.test_lock_page
}

@Composable
private fun ManagementPage(state: AdminState, actions: AdminActions, messages: SnackbarHostState) {
    var resetting by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val refused = stringResource(R.string.management_remove_failed)
    val run = rememberAction()
    Group {
        ActionRow(stringResource(R.string.management_reset), stringResource(R.string.management_reset_hint)) {
            OutlinedButton({ resetting = true }) { Text(stringResource(R.string.start_reset)) }
        }
        ActionRow(stringResource(R.string.management_reboot), stringResource(R.string.management_reboot_hint)) {
            OutlinedButton(actions::reboot) { Text(stringResource(R.string.management_reboot)) }
        }
    }
    NeedsMain(state.hasMain, actions)
    Group {
        ActionRow(stringResource(R.string.management_settings), stringResource(R.string.management_settings_hint, SettingsGuard.OPEN_MINUTES)) {
            OutlinedButton(actions::openSettings, enabled = state.hasMain) { Text(stringResource(R.string.login_open)) }
        }
    }
    Group {
        ActionRow(stringResource(R.string.management_remove), stringResource(R.string.management_remove_hint)) {
            OutlinedButton({ removing = true }, enabled = state.hasMain, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.remove))
            }
        }
    }
    if (resetting) {
        ResetDialog(state.unsaved, { resetting = false }) {
            resetting = false
            actions.reset()
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            icon = { Icon(Icons.Filled.Warning, null) },
            title = { Text(stringResource(R.string.management_remove_ask)) },
            text = { Text(stringResource(R.string.management_remove_hint)) },
            confirmButton = {
                Button(
                    {
                        removing = false
                        run { if (!actions.removeManagement()) messages.showSnackbar(refused) }
                    },
                    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton({ removing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun Group(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(vertical = 8.dp), content = content)
    }
}

@Composable
private fun InfoRow(title: String, value: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, Modifier.weight(if (isPhone()) 1.3f else 1f))
        if (value != null) Text(value, Modifier.weight(1.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** [ok] null: nobody has checked it yet. */
@Composable
private fun StatusRow(title: String, text: String?, ok: Boolean?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val word = when (ok) {
            true -> R.string.test_ok
            false -> R.string.test_failed
            null -> R.string.test_open
        }
        Icon(
            if (ok == false) Icons.Filled.Warning else Icons.Filled.CheckCircle,
            stringResource(word),
            tint = when (ok) {
                true -> MaterialTheme.colorScheme.primary
                false -> MaterialTheme.colorScheme.secondary
                null -> MaterialTheme.colorScheme.outlineVariant
            },
        )
        Column(Modifier.padding(start = 16.dp)) {
            Text(title)
            if (!text.isNullOrEmpty()) {
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title)
            if (hint != null) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
internal fun ActionRow(title: String, hint: String, button: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title)
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        button()
    }
}

@Composable
private fun SaveRow(enabled: Boolean, messages: SnackbarHostState, save: suspend () -> String?) {
    val saved = stringResource(R.string.saved)
    val run = rememberAction()
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
        Button(
            {
                busy = true
                run {
                    try {
                        messages.showSnackbar(save() ?: saved)
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = enabled && !busy,
        ) {
            Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
            Text(stringResource(R.string.save), Modifier.padding(start = 8.dp))
        }
    }
}
