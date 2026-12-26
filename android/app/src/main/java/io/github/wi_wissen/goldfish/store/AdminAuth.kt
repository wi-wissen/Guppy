package io.github.wi_wissen.goldfish.store

/** Checks the admin password and slows guessing down, also across restarts. */
class AdminAuth(
    private val state: LocalState,
    private val storedHash: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Result {
        data object Ok : Result
        data object Wrong : Result
        data class Wait(val seconds: Long) : Result
    }

    fun remainingWait(): Long {
        val left = state.loginBlockedUntil - now()
        // A clock that was turned back must not lock the admin out for longer than one full wait.
        return if (left <= 0) 0 else minOf(left, MAX_WAIT_MS).ceilSeconds()
    }

    /** Slow on purpose, call it off the main thread. */
    @Synchronized
    fun check(password: String): Result {
        remainingWait().let { if (it > 0) return Result.Wait(it) }
        if (storedHash()?.let { PasswordHash.verify(password, it) } == true) {
            state.failedLogins = 0
            state.loginBlockedUntil = 0
            return Result.Ok
        }
        val failures = state.failedLogins + 1
        state.failedLogins = failures
        if (failures < FREE_ATTEMPTS) return Result.Wrong
        val doublings = (failures - FREE_ATTEMPTS).coerceAtMost(10)
        val wait = (FIRST_WAIT_MS shl doublings).coerceAtMost(MAX_WAIT_MS)
        state.loginBlockedUntil = now() + wait
        return Result.Wait(wait.ceilSeconds())
    }

    private fun Long.ceilSeconds() = (this + 999) / 1000

    companion object {
        const val FREE_ATTEMPTS = 5
        const val FIRST_WAIT_MS = 30_000L
        const val MAX_WAIT_MS = 15 * 60_000L
    }
}
