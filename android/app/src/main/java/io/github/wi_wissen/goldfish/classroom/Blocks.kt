package io.github.wi_wissen.goldfish.classroom

import android.os.UserManager
import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The switches of the classroom on this tablet. They last until they are lifted or until the next start. */
class Blocks(
    private val control: DeviceControl,
    private val state: LocalState,
    private val bootCount: () -> Int,
    private val browsers: () -> List<String>,
    private val ownPackage: String,
    private val scope: CoroutineScope,
) {
    private val current = MutableStateFlow<Set<Block>>(emptySet())
    val active: StateFlow<Set<Block>> = current.asStateFlow()

    /** What a teacher has asked for. The block of the internet can fall away; it is set again until it holds. */
    private var wanted = emptySet<Block>()
    private var guard: Job? = null
    private val watched by lazy { control.onInternetBlockLost(::internetLost) }
    private val storageWatched by lazy { control.onStorageChanged(::lookAtStorage) }

    /** After the app itself started: what this boot set stays, what an earlier one set is lifted. */
    @Synchronized
    fun restore() {
        val saved = state.blocks
        val known = saved?.second.orEmpty().mapNotNull { id -> Block.entries.find { it.id == id } }.toSet()
        if (saved == null || saved.first == bootCount()) {
            wanted = known
            // Nothing is claimed about the internet before it is proven.
            current.value = known - Block.INTERNET
            if (Block.INTERNET in known) guardInternet()
            if (Block.STORAGE in known) lookAtStorage()
            return
        }
        known.forEach { set(it, false, null) }
        current.value = emptySet()
        wanted = emptySet()
        remember()
    }

    /** Returns whether the block is in force afterwards. */
    @Synchronized
    fun set(block: Block, on: Boolean, settings: WebfilterSettings?): Boolean {
        val inForce = try {
            apply(block, on, settings).also { if (on && !it) runCatching { apply(block, false, null) } }
        } catch (e: RuntimeException) {
            Log.w("Guppy", "block ${block.id} failed: ${e.javaClass.simpleName}")
            // Half set is not set. If lifting failed, it is still there.
            if (on) runCatching { apply(block, false, null) }
            !on
        }
        current.value = if (inForce) current.value + block else current.value - block
        wanted = if (inForce) wanted + block else wanted - block
        if (block == Block.INTERNET && inForce) guardInternet()
        remember()
        if (block == Block.STORAGE && inForce) lookAtStorage()
        return block in current.value
    }

    /**
     * Android refuses every stick that comes from now on, but one that is already in stays usable, and an app has no
     * way to take it away. So the block is wanted, but claimed only when none is left.
     */
    @Synchronized
    private fun lookAtStorage() {
        storageWatched
        if (Block.STORAGE !in wanted) return
        current.value = if (control.hasRemovableStorage()) current.value - Block.STORAGE else current.value + Block.STORAGE
    }

    @Synchronized
    private fun internetLost() {
        if (Block.INTERNET !in current.value) return
        Log.w("Guppy", "the internet block has fallen away")
        current.value -= Block.INTERNET
        guard?.cancel() // it may be in the middle of its long pause
        guard = null
        guardInternet()
    }

    /** Looks after the block as long as it is wanted: sets it again if it is gone, and asks it now and then. */
    private fun guardInternet() {
        watched
        if (guard?.isActive == true) return
        guard = scope.launch(Dispatchers.IO) {
            while (isGuarded()) delay(if (Block.INTERNET in current.value) LOOK_MS else AGAIN_MS)
        }
    }

    @Synchronized
    private fun isGuarded(): Boolean {
        if (Block.INTERNET !in wanted) return false
        if (Block.INTERNET in current.value) {
            if (!control.internetBlockHolds()) internetLost()
        }
        if (Block.INTERNET !in current.value) {
            // After a crash of the app the block is usually still there; setting it again could open a gap.
            val holds = runCatching { control.internetBlockHolds() || control.setInternetBlocked(true) }.getOrDefault(false)
            if (holds) current.value += Block.INTERNET
        }
        return true
    }

    /** Before the app gives the tablet back. */
    @Synchronized
    fun liftAll() = wanted.forEach { set(it, false, null) }

    private fun remember() {
        state.blocks = bootCount() to wanted.map { it.id }
    }

    private fun apply(block: Block, on: Boolean, settings: WebfilterSettings?): Boolean = when (block) {
        Block.INTERNET -> control.setInternetBlocked(on)
        Block.WEBFILTER -> webfilter(on, settings)
        // "Meine Dateien" follows [active] and lets nobody sign in.
        Block.DRIVES -> on
        Block.LOCALSEND -> {
            check(control.setSuspended(listOf(LOCALSEND), on).isEmpty()) { "not suspended" }
            on
        }
        Block.STORAGE -> restrict(UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA, on)
        Block.MEDIA -> restrict(UserManager.DISALLOW_USB_FILE_TRANSFER, on)
    }

    private fun restrict(key: String, on: Boolean): Boolean {
        control.setRestriction(key, on)
        return control.isRestricted(key)
    }

    /** Chrome follows the lists. Other browsers know no such rule, so they pause while the filter is on. */
    private fun webfilter(on: Boolean, settings: WebfilterSettings?): Boolean {
        val policy = if (on) ChromePolicy.of(settings ?: WebfilterSettings.DEFAULT) else null
        control.setAppPolicy(CHROME, policy?.let(::values).orEmpty())
        // The windows of websites read the lists here, and a newer WebView obeys them by itself as well.
        control.setAppPolicy(ownPackage, policy?.let { mapOf(WEBVIEW + "URLBlocklist" to it.urlBlocklist, WEBVIEW + "URLAllowlist" to it.urlAllowlist) }.orEmpty())
        val others = browsers().filter { it != CHROME && it != ownPackage }
        val refused = control.setSuspended(others, on)
        check(refused.isEmpty() || !on) { "a browser without filter" }
        return on
    }

    /** https://chromeenterprise.google/policies/ */
    private fun values(policy: ChromePolicy): Map<String, Any> = buildMap {
        put("URLBlocklist", policy.urlBlocklist)
        put("URLAllowlist", policy.urlAllowlist)
        // The names before Chrome 86. Without a Google account nobody updates the Chrome a tablet came with.
        put("URLBlacklist", policy.urlBlocklist)
        put("URLWhitelist", policy.urlAllowlist)
        put("IncognitoModeAvailability", policy.incognitoModeAvailability)
        policy.searchUrl?.let {
            put("DefaultSearchProviderEnabled", true)
            put("DefaultSearchProviderSearchURL", it)
        }
    }

    companion object {
        private const val LOOK_MS = 10_000L
        private const val AGAIN_MS = 500L
        const val CHROME = "com.android.chrome"
        /** In front of the names of Chrome's policies when they are for WebView inside another app. */
        const val WEBVIEW = "com.android.browser:"
        const val LOCALSEND = "org.localsend.localsend_app"
    }
}
