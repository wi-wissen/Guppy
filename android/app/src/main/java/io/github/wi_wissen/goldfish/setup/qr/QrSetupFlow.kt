package io.github.wi_wissen.goldfish.setup.qr

import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.ConfigResult
import io.github.wi_wissen.goldfish.config.DeviceConfig
import io.github.wi_wissen.goldfish.config.DeviceRole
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
    /** Setup code and number are asked for. */
    data class Code(val busy: Boolean = false, val message: Message? = null, val problems: List<QrProblem> = emptyList()) : QrState

    /** The code was right. The name stays for good, so a person looks at it once more: a typing error would not be noticed. */
    data class Name(val name: String, val busy: Boolean = false) : QrState

    /** Only a person can give the app the access to all files, on a page of Android. */
    data class Files(val name: String) : QrState

    /** Only a person can switch the accessibility service on: remote control, and the note that somebody watches. */
    data class Help(val name: String) : QrState
    data object Done : QrState

    enum class Message {
        WRONG_CODE, WRONG_NUMBER, UNREADABLE, BAD_FILES,

        /** Nobody typed one, and the code has no list of tablets. */
        NO_NUMBER,

        /** Nobody typed one, and this tablet is not in the list. */
        NOT_LISTED,
    }
}

/**
 * The setup with a QR code (docs/SETUP-PROTOCOL.md): opens the sealed configuration of the provisioning, makes
 * `device.json` for this tablet and ends with the same finish as over USB.
 */
class QrSetupFlow(
    private val sealed: String,
    private val staged: SetupStore,
    private val finisher: SetupFinisher,
    private val tablet: Tablet,
    private val accepted: () -> Unit,
) {
    interface Tablet {
        fun grantOwnRights()
        val hasAllFiles: Boolean

        /** The accessibility service runs. */
        val helps: Boolean

        /** Null if Android does not tell it. Asked only if the code has a list of tablets and nobody typed a number. */
        fun serialNumber(): String?
    }

    private val current = MutableStateFlow<QrState>(QrState.Code())
    private var needsHelp = false
    val state: StateFlow<QrState> = current.asStateFlow()
    private val lock = Mutex()

    /** [code] and [number] as typed. Without a number the tablet looks for itself in the list of the code. */
    suspend fun enter(code: String, number: String) = step {
        current.value = QrState.Code(busy = true)
        current.value = when (val result = QrSetup.open(sealed, code)) {
            QrSetup.Result.WrongCode -> QrState.Code(message = QrState.Message.WRONG_CODE)
            QrSetup.Result.Unreadable -> QrState.Code(message = QrState.Message.UNREADABLE)
            is QrSetup.Result.Opened -> take(result.setup, number.trim())
        }
    }

    private fun take(setup: QrSetup, number: String): QrState {
        val device = if (number.isNotEmpty()) {
            setup.deviceFile(number)
        } else {
            if (!setup.hasTablets) return QrState.Code(message = QrState.Message.NO_NUMBER)
            val found = tablet.serialNumber()?.let(setup::find) ?: return QrState.Code(message = QrState.Message.NOT_LISTED)
            setup.deviceFile(found.number, found.room)
        }
        val own = GoldfishConfig.parse(ConfigFile.DEVICE, device).getOrNull() as? DeviceConfig
            ?: return QrState.Code(message = QrState.Message.WRONG_NUMBER)
        val files = setup.files + (ConfigFile.DEVICE to device)
        val checked = GoldfishConfig.parsePackage(files, null)
        if (checked is ConfigResult.Invalid) return badFiles(checked.problems.map { QrProblem("${it.file}: ${it.en}", "${it.file}: ${it.de}") })
        staged.clear()
        files.forEach { (file, content) -> staged.write(file.fileName, content.inputStream()) }
        needsHelp = own.role == DeviceRole.PUPIL
        return QrState.Name(own.name)
    }

    /** The name is right. */
    suspend fun confirm() = step {
        val name = (current.value as? QrState.Name)?.name ?: return@step
        current.value = QrState.Name(name, busy = true)
        tablet.grantOwnRights() // not before somebody has agreed to the setup
        current.value = next(name)
    }

    /** Back to code and number. */
    suspend fun change() = step {
        if (current.value !is QrState.Name) return@step
        staged.clear()
        current.value = QrState.Code()
    }

    private fun next(name: String): QrState = when {
        !tablet.hasAllFiles -> QrState.Files(name)
        needsHelp && !tablet.helps -> QrState.Help(name)
        else -> finish()
    }

    /** Back from a page of Android: goes on as soon as what was asked for is there. */
    suspend fun returned() = step {
        when (val state = current.value) {
            is QrState.Files -> current.value = next(state.name)
            is QrState.Help -> current.value = next(state.name)
            else -> Unit
        }
    }

    /** Without remote control. An admin can catch up on it in the device setup. */
    suspend fun skipHelp() = step {
        if (current.value is QrState.Help) current.value = finish()
    }

    /** The other way: nothing of the QR code stays, the installer does the rest. */
    suspend fun useUsbInstead() = step {
        staged.clear()
        current.value = QrState.Done
    }

    private fun finish(): QrState = when (val outcome = finisher.finish()) {
        is FinishOutcome.Refused -> badFiles(outcome.problems.map { QrProblem(it.en, it.de) })
        FinishOutcome.Closed -> QrState.Done
        FinishOutcome.Accepted -> {
            accepted()
            QrState.Done
        }
    }

    private fun badFiles(problems: List<QrProblem>) = QrState.Code(message = QrState.Message.BAD_FILES, problems = problems)

    private suspend fun step(action: () -> Unit) = withContext(Dispatchers.Default) { lock.withLock { action() } }
}
