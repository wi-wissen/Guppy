package io.github.wi_wissen.goldfish.accounts

/** What Guppy needs of Android's users. The numbers are Android's serial numbers, which are never used twice. */
interface AccountControl {
    /** Guppy runs in a further account, not in the shared one. */
    val isAccount: Boolean

    /** On the shared account: all further users, also one that was never finished. */
    fun users(): Set<Long>

    /** Adds one, still without a password and never in front. */
    fun add(name: String): Added

    /** Asks the Guppy of that user, because only the user itself may set it. Starts the user for it and stops it again. */
    suspend fun setPassword(user: Long, password: String): Boolean

    /** Android asks for the password. */
    fun switchTo(user: Long): Boolean

    /** With everything that is in it. Returns when Android has taken it off the list, false if it does not. */
    suspend fun remove(user: Long): Boolean

    /** On a further account: ties this Guppy to the one of the shared account. Comes before everything else. */
    fun join()

    /** On a further account that has no password yet. */
    fun setOwnPassword(password: String): Boolean

    /** On a further account: what the shared account hands out. Null if it does not answer. */
    suspend fun fetch(): Handout?

    /** On a further account: an app that is on the tablet already. */
    fun takeOver(packageName: String)

    /** On a further account: signs out, the shared account comes to the front. False if Android does not. */
    suspend fun leave(): Boolean

    /** On the shared account: comes to the front instead of [user]. False if Android does not switch. */
    suspend fun bringBack(user: Long): Boolean

    /** On the shared account: closes the files of a user that has been in front, only the password opens them again. */
    suspend fun close(user: Long)
}

sealed interface Added {
    data class User(val serial: Long) : Added
    data class Refused(val why: AccountProblem) : Added
}

enum class AccountProblem {
    /** The maker of the tablet allows none, or no more. */
    TOO_MANY,
    NO_SPACE,

    /** Android did not take the password, for example because it is too short. */
    PASSWORD,
    REFUSED,
}
