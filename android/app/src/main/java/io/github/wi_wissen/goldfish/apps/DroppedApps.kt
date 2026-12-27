package io.github.wi_wissen.goldfish.apps

import android.util.Log
import io.github.wi_wissen.goldfish.config.AndroidConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Removes apps that this app once installed and that `android.json` no longer lists. Runs only with a reset or right
 * after a restart, never while somebody works. What came with the tablet stays, and so does everything if there is no
 * readable `android.json` that says which apps there are.
 */
class DroppedApps(
    private val packages: Packages,
    /** The stored `android.json`; null if it is missing or damaged. */
    private val config: () -> AndroidConfig?,
    /** The apps of the kiosk in force, also of one from the classroom. */
    private val kiosk: () -> Set<String>,
    private val ownPackage: String,
) {
    suspend fun remove() {
        val android = config() ?: return
        val kept = BasicApps.wanted(android).map { it.packageName }.toSet() + android.kiosk.packages + kiosk() + ownPackage
        // Without a list only the basic apps are known: whoever takes them out of the file does not want them any more.
        val known = packages.installedByUs().let { if (android.namesApps) it else it intersect BasicApps.packages }
        withTimeoutOrNull(LIMIT_MS) {
            for (name in known - kept) {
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
