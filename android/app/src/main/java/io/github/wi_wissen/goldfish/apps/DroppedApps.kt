package io.github.wi_wissen.goldfish.apps

import android.util.Log
import io.github.wi_wissen.goldfish.config.AndroidConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Removes apps that this app once installed and that neither `android.json`, the standard list nor an admin wants any more. Runs
 * only with a reset or right after a restart, never while somebody works. What came with the tablet stays, and so does
 * everything while `android.json` is damaged.
 */
class DroppedApps(
    private val packages: Packages,
    /** With every app of the tablet, see [StandardApps.resolve]; null if a stored file is damaged. */
    private val config: () -> AndroidConfig?,
    /** The apps of the kiosk in force, also of one from the classroom. */
    private val kiosk: () -> Set<String>,
    private val ownPackage: String,
    /** What an admin has installed on this tablet by hand. */
    private val byHand: () -> Set<String> = { emptySet() },
) {
    suspend fun remove() {
        val android = config() ?: return
        val kept = android.apps.map { it.packageName }.toSet() + android.kiosk.packages + kiosk() + byHand() + ownPackage
        withTimeoutOrNull(LIMIT_MS) {
            for (name in packages.installedByUs() - kept) {
                try {
                    packages.remove(name)
                    Log.i("Guppy", "removed $name, it is not listed any more")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    Log.w("Guppy", "$name not removed: ${e.message}")
                } catch (e: RuntimeException) {
                    Log.w("Guppy", "$name not removed: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    private companion object {
        /** The reset waits for it, so not endlessly. What is left goes the next time. */
        const val LIMIT_MS = 60_000L
    }
}
