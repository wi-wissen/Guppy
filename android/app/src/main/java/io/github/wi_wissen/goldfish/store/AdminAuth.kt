package io.github.wi_wissen.goldfish.store

/** A wait of [ms] from [since] on, in `elapsedRealtime` of the start with the number [bootCount]. */
data class LoginWait(val bootCount: Int, val since: Long, val ms: Long)

/**
 * Checks the admin password and the main password, and slows guessing down, also across restarts. It never looks at the clock,
 * because everybody can change that in the Android settings.
 */
class AdminAuth(
    private val state: LocalState,
    private val storedHash: (AdminRight) -> String?,
    private val bootCount: () -> Int,
    private val now: () -> Long,
) {
    sealed interface Result {
        /** The [right] of the password that was typed. */
        data class Ok(val right: AdminRight) : Result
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

    /**
     * Slow on purpose, call it off the main thread. The main password opens what the admin password opens; with [needed]
     * as [AdminRight.MAIN] the admin password counts as a wrong one.
     */
    fun check(password: String, needed: AdminRight = AdminRight.ADMIN): Result {
        fun fits(right: AdminRight) = storedHash(right)?.let { PasswordHash.verify(password, it) } == true
        return attempt { AdminRight.entries.firstOrNull { it >= needed && fits(it) } }
    }

    /** Anything else that a password opens: [open] gives the right it proves, or null for a wrong password. All share one count and one wait. */
    @Synchronized
    fun attempt(open: () -> AdminRight?): Result {
        remainingWait().let { if (it > 0) return Result.Wait(it) }
        open()?.let {
            state.failedLogins = 0
            state.loginWait = null
            return Result.Ok(it)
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
