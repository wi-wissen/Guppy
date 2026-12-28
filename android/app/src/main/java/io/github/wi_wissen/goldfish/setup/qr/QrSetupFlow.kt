package io.github.wi_wissen.goldfish.setup.qr

import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigResult
import io.github.wi_wissen.goldfish.config.DeviceConfig
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.QrSetup
import io.github.wi_wissen.goldfish.setup.FinishOutcome
import io.github.wi_wissen.goldfish.setup.SetupFinisher
import io.github.wi_wissen.goldfish.setup.SetupStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A problem in both languages, as `:config` and the finish report it. */
data class QrProblem(val en: String, val de: String)

sealed interface QrState {
    /** Nothing to ask yet: open settings are being read. */
    data object Reading : QrState

    /** The settings are sealed, the setup code is asked for. */
    data class Code(val busy: Boolean = false, val wrong: Boolean = false) : QrState

    /** The QR code does not say how this tablet is called, or only the [room]. */
    data class Place(val room: String = "", val number: String = "", val wrong: Boolean = false) : QrState

    /**
     * The name stays for good, so a person who has typed it looks at it once more: a typing error would not be
     * noticed. With [busy] nothing is asked any more.
     */
    data class Name(val name: String, val busy: Boolean = false) : QrState

    /** Nothing on this tablet helps, only another QR code or the cable. No [problems]: made for another version. */
    data class Failed(val problems: List<QrProblem> = emptyList()) : QrState

    /** Only a person can give the app the access to all files, on a page of Android. */
    data class Files(val name: String) : QrState

    data object Done : QrState
}

/**
 * The setup with a QR code (docs/SETUP-PROTOCOL.md): opens the settings of the provisioning, asks for what they do not
 * say, makes `device.json` for this tablet and ends with the same finish as over USB.
 */
class QrSetupFlow(
    private val settings: String,
    private val staged: SetupStore,
    private val finisher: SetupFinisher,
    private val tablet: Tablet,
    private val accepted: () -> Unit,
) {
    interface Tablet {
        fun grantOwnRights()
        val hasAllFiles: Boolean
    }

    private val current = MutableStateFlow(if (QrSetup.isSealed(settings)) QrState.Code() else QrState.Reading)
    val state: StateFlow<QrState> = current.asStateFlow()
    private val lock = Mutex()
    private var setup: QrSetup? = null

    /** Open settings need nobody. */
    suspend fun start() = step {
        if (current.value == QrState.Reading) read(QrSetup.open(settings))
    }

    /** The setup code as typed. */
    suspend fun enter(code: String) = step {
        if (current.value !is QrState.Code) return@step
        current.value = QrState.Code(busy = true)
        read(QrSetup.open(settings, code))
    }

    private fun read(result: QrSetup.Result) {
        val setup = when (result) {
            QrSetup.Result.WrongCode -> return Unit.also { current.value = QrState.Code(wrong = true) }
            QrSetup.Result.Unreadable -> return Unit.also { current.value = QrState.Failed() }
            is QrSetup.Result.Opened -> result.setup
        }
        // Before anybody types a name for nothing.
        val checked = GoldfishConfig.parsePackage(setup.files + (ConfigFile.DEVICE to setup.deviceFile("a", "1")), null, setup.passwordHash)
        if (checked is ConfigResult.Invalid) {
            current.value = QrState.Failed(checked.problems.map { QrProblem("${it.file}: ${it.en}", "${it.file}: ${it.de}") })
            return
        }
        this.setup = setup
        val room = setup.room
        val number = setup.number
        if (room == null || number == null) {
            current.value = QrState.Place(room.orEmpty())
        } else {
            name(setup, room, number)
            confirmName()
        }
    }

    /** Room and number as typed. */
    suspend fun place(room: String, number: String) = step {
        setup?.takeIf { current.value is QrState.Place }?.let { name(it, room, number) }
    }

    private fun name(setup: QrSetup, room: String, number: String) {
        val device = setup.deviceFile(room.trim(), number.trim())
        val own = GoldfishConfig.parse(ConfigFile.DEVICE, device).getOrNull() as? DeviceConfig
        if (own == null) {
            current.value = QrState.Place(room, number, wrong = true)
            return
        }
        staged.clear()
        (setup.files + (ConfigFile.DEVICE to device)).forEach { (file, content) -> staged.write(file.fileName, content.inputStream()) }
        typed = room to number
        current.value = QrState.Name(own.name)
    }

    private var typed = "" to ""

    /** The name is right. */
    suspend fun confirm() = step { confirmName() }

    private fun confirmName() {
        val name = (current.value as? QrState.Name)?.name ?: return
        current.value = QrState.Name(name, busy = true)
        tablet.grantOwnRights() // not before the name is settled
        current.value = next(name)
    }

    /** Back to room and number. */
    suspend fun change() = step {
        if (current.value !is QrState.Name) return@step
        staged.clear()
        current.value = QrState.Place(typed.first, typed.second)
    }

    private fun next(name: String): QrState = if (tablet.hasAllFiles) finish() else QrState.Files(name)

    /** Back from a page of Android: goes on as soon as what was asked for is there. */
    suspend fun returned() = step {
        (current.value as? QrState.Files)?.let { current.value = next(it.name) }
    }

    /** The other way: nothing of the QR code stays, the installer does the rest. */
    suspend fun useUsbInstead() = step {
        staged.clear()
        setup = null
        current.value = QrState.Done
    }

    private fun finish(): QrState = when (val outcome = finisher.finish(setup?.passwordHash)) {
        is FinishOutcome.Refused -> QrState.Failed(outcome.problems.map { QrProblem(it.en, it.de) })
        FinishOutcome.Closed -> QrState.Done
        FinishOutcome.Accepted -> {
            setup = null
            accepted()
            QrState.Done
        }
    }

    private suspend fun step(action: () -> Unit) = withContext(Dispatchers.Default) { lock.withLock { action() } }
}
