package io.github.wi_wissen.goldfish.accounts

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import io.github.wi_wissen.goldfish.admin.AdminReceiver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.security.SecureRandom

/**
 * Users of Android as a device owner may add them (Android 9 and later). Guppy is the admin of each: device owner on
 * the shared account, profile owner on the others. Both carry the same mark, which lets them talk to each other.
 */
class AndroidAccounts(private val context: Context) : AccountControl {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val manager = context.getSystemService(UserManager::class.java)
    private val admin = ComponentName(context, AdminReceiver::class.java)

    // Android calls it so before the first process of a new user starts, and it never changes.
    override val isAccount: Boolean by lazy { dpm.isProfileOwnerApp(context.packageName) && !dpm.isDeviceOwnerApp(context.packageName) }

    private fun handle(user: Long): UserHandle? = manager.getUserForSerialNumber(user)

    override fun users(): Set<Long> = dpm.getSecondaryUsers(admin).map(manager::getSerialNumberForUser).toSet()

    override fun join() = dpm.setAffiliationIds(admin, MARK)

    override fun add(name: String): Added = try {
        join()
        // All apps of the tablet, as on an ordinary one: the rules for pupils do not hold there.
        val flags = DevicePolicyManager.SKIP_SETUP_WIZARD or DevicePolicyManager.LEAVE_ALL_SYSTEM_APPS_ENABLED
        val user = dpm.createAndManageUser(admin, name, admin, null, flags)
        if (user == null) Added.Refused(AccountProblem.REFUSED) else Added.User(manager.getSerialNumberForUser(user))
    } catch (e: UserManager.UserOperationException) {
        Log.w(TAG, "user refused: ${e.userOperationResult}")
        Added.Refused(
            when (e.userOperationResult) {
                UserManager.USER_OPERATION_ERROR_MAX_USERS -> AccountProblem.TOO_MANY
                UserManager.USER_OPERATION_ERROR_LOW_STORAGE -> AccountProblem.NO_SPACE
                else -> AccountProblem.REFUSED
            },
        )
    }

    override suspend fun setPassword(user: Long, password: String): Boolean = withContext(Dispatchers.IO) {
        val handle = handle(user) ?: return@withContext false
        val started = dpm.startUserInBackground(admin, handle)
        if (started != UserManager.USER_OPERATION_SUCCESS) {
            Log.w(TAG, "user not started: $started")
            return@withContext false
        }
        try {
            ask(handle, AccountService.PASSWORD, { writeString(password) }) { readInt() == 1 } ?: false
        } finally {
            // Closes the files of the user, which only the password opens again.
            dpm.stopUser(admin, handle)
        }
    }

    override fun switchTo(user: Long): Boolean = handle(user)?.let { dpm.switchUser(admin, it) } ?: false

    override suspend fun remove(user: Long): Boolean = withContext(Dispatchers.IO) {
        for (pause in REMOVE_MS) {
            val handle = handle(user) ?: return@withContext true
            if (dpm.removeUser(admin, handle)) return@withContext withTimeoutOrNull(GONE_MS) { while (user in users()) delay(200) } != null || user !in users()
            Log.w(TAG, "user not removed yet")
            delay(pause)
        }
        user !in users()
    }

    override fun setOwnPassword(password: String): Boolean {
        // Good for this one time: while there is no password Android takes the token at once.
        val token = ByteArray(32).also(SecureRandom()::nextBytes)
        return try {
            dpm.setResetPasswordToken(admin, token) && dpm.isResetPasswordTokenActive(admin) && dpm.resetPasswordWithToken(admin, password, token, 0)
        } finally {
            dpm.clearResetPasswordToken(admin)
        }
    }

    /** On a further account: the shared one, as soon as Android lets them talk. */
    private suspend fun home(): UserHandle? = withTimeoutOrNull(ASK_MS) {
        while (true) dpm.getBindDeviceAdminTargetUsers(admin).firstOrNull()?.let { return@withTimeoutOrNull it } ?: delay(200)
        @Suppress("UNREACHABLE_CODE") null
    }

    private fun ownNumber() = manager.getSerialNumberForUser(Process.myUserHandle())

    override suspend fun fetch(): Handout? = withContext(Dispatchers.IO) {
        val home = home() ?: return@withContext null
        val pipe = ask(home, AccountService.HANDOUT, { writeLong(ownNumber()) }) { readFileDescriptor() }
        try {
            pipe?.let { ParcelFileDescriptor.AutoCloseInputStream(it).use(Handout::read) }
        } catch (e: IOException) {
            Log.w(TAG, "settings not taken over: ${e.javaClass.simpleName}")
            null
        }
    }

    override fun takeOver(packageName: String) {
        try {
            dpm.installExistingPackage(admin, packageName) // false: it is not on the tablet
        } catch (e: RuntimeException) {
            Log.w(TAG, "app not taken over: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Android 16 goes back to the user that was in front when the device owner switched. If somebody else has switched it
     * knows none and refuses, every time, and nobody would get out. The shared account can always come to the front itself.
     */
    override suspend fun leave(): Boolean = withContext(Dispatchers.IO) {
        val answer = dpm.logoutUser(admin)
        if (answer == UserManager.USER_OPERATION_SUCCESS) return@withContext true
        Log.w(TAG, "not signed out: $answer, the shared account is asked")
        home()?.let { home -> ask(home, AccountService.BRING_BACK, { writeLong(ownNumber()) }) { readInt() == 1 } } ?: false
    }

    override suspend fun bringBack(user: Long): Boolean = withContext(Dispatchers.IO) {
        dpm.switchUser(admin, null) // null: the first user of the tablet
    }

    override suspend fun close(user: Long): Unit = withContext(Dispatchers.IO) {
        val handle = handle(user) ?: return@withContext
        // Refused as long as it is still in front.
        withTimeoutOrNull(GONE_MS) { while (dpm.stopUser(admin, handle) != UserManager.USER_OPERATION_SUCCESS) delay(300) } ?: Log.w(TAG, "user not closed")
        Unit
    }

    /** One question to the Guppy of another user. A user that has only just started needs a moment. */
    private suspend fun <T : Any> ask(user: UserHandle, what: Int, question: Parcel.() -> Unit, answer: Parcel.() -> T?): T? = withTimeoutOrNull(ASK_MS) {
        val heard = CompletableDeferred<IBinder>()
        val line = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                heard.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        var bound = false
        try {
            while (!bound) {
                // Refused until the other one carries the mark.
                bound = user in dpm.getBindDeviceAdminTargetUsers(admin) && try {
                    dpm.bindDeviceAdminServiceAsUser(admin, Intent(context, AccountService::class.java), line, Context.BIND_AUTO_CREATE, user)
                } catch (e: SecurityException) {
                    false
                }
                if (!bound) delay(300)
            }
            val service = heard.await()
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.question()
                service.transact(what, data, reply, 0)
                reply.readException()
                reply.answer()
            } finally {
                data.recycle()
                reply.recycle()
            }
        } catch (e: RemoteException) {
            Log.w(TAG, "the other account does not answer: ${e.javaClass.simpleName}")
            null
        } catch (e: RuntimeException) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "the other account refuses: ${e.javaClass.simpleName}")
            null
        } finally {
            if (bound) runCatching { context.unbindService(line) }
        }
    }

    private companion object {
        const val TAG = "Guppy"
        val MARK = setOf("io.github.wi_wissen.goldfish")

        /** The first start of a user takes its time on a slow tablet. */
        const val ASK_MS = 90_000L
        const val GONE_MS = 30_000L

        /** Right after a user was stopped Android may refuse for a while. */
        val REMOVE_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L)
    }
}
