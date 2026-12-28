package io.github.wi_wissen.goldfish.accounts

import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.store.Arranged
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * Guppy inside a further account: only the start screen of the school. No reset, no classroom, no rules for pupils, no
 * device setup. "Meine Dateien" belongs to the shared account, as in Goldfish OS.
 */
class OwnAccount(
    private val accounts: AccountControl,
    private val control: DeviceControl,
    private val config: ConfigStore,
    private val state: LocalState,
    /** The settings are there, or others than before. */
    private val onSettings: () -> Unit,
) {
    val isHere: Boolean get() = accounts.isAccount

    private val own = MutableStateFlow(config.secret(NAME)?.decodeToString())

    /** Null until the shared account has answered for the first time. */
    val name: StateFlow<String?> = own.asStateFlow()

    private val asking = Mutex()

    /** At every start of the process, before anything else. */
    fun start() {
        guarded("join", accounts::join)
        guarded("start screen") { control.setAsHome(true) }
        guarded("notifications", control::allowOwnNotifications)
        // Whoever has one may change it, but not take it away.
        guarded("password") { control.setScreenLockRequired(true) }
    }

    /** The one from the page "Benutzer". Later only the person may change it, in Android's settings. */
    fun setFirstPassword(password: String): Boolean {
        if (!isHere || control.isScreenLockSet) return false
        return try {
            accounts.setOwnPassword(password) && control.isScreenLockSet
        } catch (e: RuntimeException) {
            Log.w("Guppy", "password refused: ${e.javaClass.simpleName}")
            false
        }
    }

    /** Whenever the start screen comes: what the school has changed since, and apps that have come. */
    suspend fun refresh() {
        if (!asking.tryLock()) return
        try {
            val news = accounts.fetch() ?: return
            val changed = Handout.FILES.filterNot { file -> config.raw(file).contentEquals(news.files[file]) }
            val otherPicture = !(config.wallpaper.takeIf { it.isFile }?.readBytes()).contentEquals(news.wallpaper)
            if (changed.isNotEmpty() || otherPicture || own.value != news.account) {
                changed.filter { it !in news.files }.forEach(config::remove)
                config.take(news.files.filterKeys { it in changed || it == ConfigFile.DESKTOP }, news.wallpaper, null)
                if (ConfigFile.DESKTOP !in news.files) config.wallpaper.delete()
                config.putSecret(NAME, news.account.toByteArray())
                own.value = news.account
            }
            config.arrange(Arranged.IN_FORCE, news.arranged?.let(::layout))
            config.settings()?.android?.apps?.map { it.packageName }?.filterNot(control::isInstalled)?.forEach(accounts::takeOver)
            state.finished = true
            onSettings()
        } finally {
            asking.unlock()
        }
    }

    /** The start screen as an admin has arranged it on this tablet. */
    private fun layout(home: String) = (GoldfishConfig.parse(ConfigFile.ANDROID, "{\"version\": 1, \"home\": $home}".toByteArray()).getOrNull() as? AndroidConfig)?.home

    suspend fun leave() {
        try {
            if (!accounts.leave()) Log.w("Guppy", "the shared account does not come")
        } catch (e: RuntimeException) {
            if (e is CancellationException) throw e
            Log.w("Guppy", "not signed out: ${e.javaClass.simpleName}")
        }
    }

    private fun guarded(what: String, action: () -> Unit) = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "account: $what refused: ${e.javaClass.simpleName}")
        Unit
    }

    private companion object {
        const val NAME = "account"
    }
}
