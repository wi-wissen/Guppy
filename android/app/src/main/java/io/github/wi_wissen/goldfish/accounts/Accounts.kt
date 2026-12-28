package io.github.wi_wissen.goldfish.accounts

import android.util.Log
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.toJson
import io.github.wi_wissen.goldfish.store.Arranged
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

data class Account(val user: Long, val name: String)

/**
 * Further users of the tablet beside the shared account, as in Goldfish OS: each has a password and keeps its files and
 * apps, and the rules for pupils do not hold there. This is the side of the shared account, which alone may add and
 * remove them. Android's own name of a user is not readable for apps, so the names are kept here.
 */
class Accounts(
    private val control: AccountControl,
    private val config: ConfigStore,
    private val state: LocalState,
    private val bootCount: () -> Int,
) {
    private val known = MutableStateFlow(read())
    val list: StateFlow<List<Account>> = known.asStateFlow()

    private val asks = MutableStateFlow(false)

    /** The start screen asks who signs in. */
    val choosing: StateFlow<Boolean> = asks.asStateFlow()

    private val gone = MutableStateFlow(state.awayBoot == bootCount()) // also if Guppy has died meanwhile

    /** A further account is in front, so nothing of a teacher and no rule for pupils may reach the screen. */
    val away: StateFlow<Boolean> = gone.asStateFlow()

    private val changing = Mutex()

    /** After every start and whenever the shared account was emptied. */
    fun offer() {
        asks.value = known.value.isNotEmpty() || config.settings()?.device?.loginScreen == true
    }

    fun chooseShared() {
        asks.value = false
    }

    /** Null: done. An account never stays without its password. */
    suspend fun add(name: String, password: String): AccountProblem? = changing.withLock {
        val user = when (val added = control.add(name)) {
            is Added.Refused -> return added.why
            is Added.User -> added.serial
        }
        var done = false
        try {
            done = control.setPassword(user, password)
            if (done) save(known.value + Account(user, name))
        } finally {
            if (!done) withContext(NonCancellable) { control.remove(user) }
        }
        AccountProblem.PASSWORD.takeUnless { done }
    }

    /** With everything that is in it. */
    suspend fun remove(account: Account): Boolean = changing.withLock {
        control.remove(account.user).also { if (it) save(known.value - account) }
    }

    /** False: Android does not switch. [prepare] comes after everything knows that the shared account is leaving. */
    suspend fun enter(account: Account, prepare: suspend () -> Unit): Boolean {
        if (gone.value) return true // touched twice: Android would forget where to go back to
        var done = false
        try {
            onFront(false) // before the other account shows anything
            prepare()
            done = control.switchTo(account.user)
        } finally {
            if (!done) onFront(true) // also if Android throws: nobody has left
        }
        return done
    }

    /** The shared account is in front or not any more, by whatever way. */
    @Synchronized
    fun onFront(front: Boolean) {
        if (gone.value == !front) return
        state.awayBoot = if (front) -1 else bootCount()
        gone.value = !front
    }

    /** Asked by the Guppy of [user] that cannot sign out by itself. */
    suspend fun bringBack(user: Long, scope: CoroutineScope): Boolean {
        if (known.value.none { it.user == user }) return false
        return control.bringBack(user).also { if (it) scope.launch { control.close(user) } }
    }

    /** An account whose setting up was interrupted has no password, and one Android no longer has is only a name. */
    suspend fun tidy(): Unit = changing.withLock {
        val there = try {
            control.users()
        } catch (e: RuntimeException) {
            Log.w("Guppy", "accounts not known: ${e.javaClass.simpleName}")
            return
        }
        val named = known.value.map { it.user }.toSet()
        for (user in there - named) {
            Log.w("Guppy", "an unfinished account is removed")
            control.remove(user)
        }
        if (!there.containsAll(named)) save(known.value.filter { it.user in there })
    }

    /** Before Guppy gives up the tablet. */
    suspend fun removeAll(): Boolean = known.value.all { remove(it) }

    /** Null for a user that is no account of here. */
    fun handout(user: Long): Handout? {
        val name = known.value.find { it.user == user }?.name ?: return null
        val files = Handout.FILES.mapNotNull { file -> config.raw(file)?.let { file to it } }.toMap()
        if (ConfigFile.DEVICE !in files) return null
        return Handout(files, config.wallpaper.takeIf { it.isFile }?.readBytes(), name, config.arranged(Arranged.IN_FORCE)?.toJson())
    }

    private fun save(accounts: List<Account>) {
        val json = JSONObject()
        accounts.forEach { json.put(it.user.toString(), it.name) }
        config.putSecret(STORE, json.toString().toByteArray())
        known.value = accounts
    }

    private fun read(): List<Account> = try {
        config.secret(STORE)?.let { JSONObject(it.decodeToString()) }?.let { json -> json.keys().asSequence().map { Account(it.toLong(), json.getString(it)) }.toList() }.orEmpty()
    } catch (_: JSONException) {
        emptyList()
    }

    companion object {
        private const val STORE = "accounts"

        /** Android takes no shorter password. */
        const val SHORTEST = 4
    }
}
