package io.github.wi_wissen.goldfish.admin

import android.util.Log
import io.github.wi_wissen.goldfish.apps.StandardAppFacts
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.config.AndroidConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Every app the school names, wherever it is. Websites are among them. */
val AndroidConfig.named: Set<String>
    get() = buildSet {
        apps.forEach { add(it.packageName) }
        addAll(kiosk.packages)
        addAll(home?.items.orEmpty())
        appSets.forEach { addAll(it.items) }
    }

/**
 * Makes the standard apps ready for use: they have their rights and open their files without a question. The apps that
 * came with the tablet for the same stay beside them. Pupils and teachers see the same.
 */
class StandardAppRules(
    private val control: DeviceControl,
    private val rules: () -> Rules?,
    private val isInstalled: (String) -> Boolean,
    /** By its signer. A school may have put another app of the same name on the list. */
    private val isGenuine: (StandardAppFacts) -> Boolean,
) {
    /** [kiosk]: the list in force, null if there is none. */
    class Rules(val android: AndroidConfig, val kiosk: Set<String>?)

    private val single = Mutex()

    /** After a change of the configuration or the kiosk, at every start and when an app was installed. */
    suspend fun apply() = single.withLock {
        val rules = rules() ?: return@withLock
        val present = StandardApps.chosen(rules.android).filter { isInstalled(it.packageName) }
        present.forEach { app ->
            guarded("rights", app.packageName) { control.setRights(app.packageName, app.rights + app.ownRights.associateWith { true.takeIf { isGenuine(app) } }) }
        }
        for (app in StandardApps.all) {
            // In a kiosk Android would open an app that is not on the list too, instead of the one that is.
            val opens = app in present && (rules.kiosk == null || app.packageName in rules.kiosk)
            guarded("files", app.packageName) { control.setOpener(app.packageName, if (opens) app.opens else emptyList()) }
        }
    }

    /** Before the app gives the tablet back. */
    fun clear() = StandardApps.all.forEach { app ->
        guarded("files", app.packageName) { control.setOpener(app.packageName, emptyList()) }
        if (isInstalled(app.packageName)) guarded("rights", app.packageName) { control.setRights(app.packageName, (app.rights.keys + app.ownRights).associateWith { null }) }
    }

    private inline fun guarded(what: String, app: String, action: () -> Unit) = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "$what of $app: ${e.javaClass.simpleName}")
        Unit
    }
}
