package io.github.wi_wissen.goldfish.store

/** A wait of [ms] from [since] on, in `elapsedRealtime` of the start with the number [bootCount]. */
data class LoginWait(val bootCount: Int, val since: Long, val ms: Long)

/**
 * Checks the admin password and slows guessing down, also across restarts. It never looks at the clock,
 * because everybody can change that in the Android settings.
 */
class AdminAuth(
    private val state: LocalState,
    private val storedHash: () -> String?,
    private val bootCount: () -> Int,
    private val now: () -> Long,
) {
    sealed interface Result {
        data object Ok : Result
        data object Wrong : Result
        data class Wait(val seconds: Long) : Result
    }

    /** In seconds. */
    @Synchronized
    fun remainingWait(): Long {
        val wait = state.loginWait ?: return 0
        // How long the tablet was off is not known, so after a restart the wait begins again.
        val since = if (wait.bootCount == bootCount()) wait.since else 0
        val left = since + wait.ms - now()
        if (left <= 0) state.loginWait = null
        return if (left <= 0) 0 else left.ceilSeconds()
    }

    /** Slow on purpose, call it off the main thread. */
    @Synchronized
    fun check(password: String): Result {
        remainingWait().let { if (it > 0) return Result.Wait(it) }
        if (storedHash()?.let { PasswordHash.verify(password, it) } == true) {
            state.failedLogins = 0
            state.loginWait = null
            return Result.Ok
        }
        val failures = state.failedLogins + 1
        state.failedLogins = failures
        if (failures < FREE_ATTEMPTS) return Result.Wrong
        val doublings = (failures - FREE_ATTEMPTS).coerceAtMost(10)
        val wait = (FIRST_WAIT_MS shl doublings).coerceAtMost(MAX_WAIT_MS)
        state.loginWait = LoginWait(bootCount(), now(), wait)
        return Result.Wait(wait.ceilSeconds())
    }

    private fun Long.ceilSeconds() = (this + 999) / 1000

    companion object {
        const val FREE_ATTEMPTS = 5
        const val FIRST_WAIT_MS = 30_000L
        const val MAX_WAIT_MS = 15 * 60_000L
    }
}
