package io.github.wi_wissen.goldfish.classroom

import android.os.UserManager
import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The switches of the classroom on this tablet. They last until they are lifted or until the next start. */
class Blocks(
    private val control: DeviceControl,
    private val state: LocalState,
    private val bootCount: () -> Int,
    private val browsers: () -> List<String>,
    private val ownPackage: String,
) {
    private val current = MutableStateFlow<Set<Block>>(emptySet())
    val active: StateFlow<Set<Block>> = current.asStateFlow()

    /** After the app itself started: what this boot set stays, what an earlier one set is lifted. */
    @Synchronized
    fun restore() {
        val saved = state.blocks
        val known = saved?.second.orEmpty().mapNotNull { id -> Block.entries.find { it.id == id } }.toSet()
        if (saved == null || saved.first == bootCount()) {
            current.value = known
            return
        }
        known.forEach { set(it, false, null) }
        current.value = emptySet()
        remember()
    }

    /** Returns whether the block is in force afterwards. */
    @Synchronized
    fun set(block: Block, on: Boolean, settings: WebfilterSettings?): Boolean {
        val inForce = try {
            apply(block, on, settings)
        } catch (e: RuntimeException) {
            Log.w("Guppy", "block ${block.id} failed: ${e.javaClass.simpleName}")
            // Half set is not set. If lifting failed, it is still there.
            if (on) runCatching { apply(block, false, null) }
            !on
        }
        current.value = if (inForce) current.value + block else current.value - block
        remember()
        return inForce
    }

    /** Before the app gives the tablet back. */
    @Synchronized
    fun liftAll() = current.value.forEach { set(it, false, null) }

    private fun remember() {
        state.blocks = bootCount() to current.value.map { it.id }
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
        val others = browsers().filter { it != CHROME && it != ownPackage }
        val refused = control.setSuspended(others, on)
        check(refused.isEmpty() || !on) { "a browser without filter" }
        return on
    }

    /** https://chromeenterprise.google/policies/ */
    private fun values(policy: ChromePolicy): Map<String, Any> = buildMap {
        put("URLBlocklist", policy.urlBlocklist)
        put("URLAllowlist", policy.urlAllowlist)
        put("IncognitoModeAvailability", policy.incognitoModeAvailability)
        policy.searchUrl?.let {
            put("DefaultSearchProviderEnabled", true)
            put("DefaultSearchProviderSearchURL", it)
        }
    }

    companion object {
        const val CHROME = "com.android.chrome"
        const val LOCALSEND = "org.localsend.localsend_app"
    }
}
