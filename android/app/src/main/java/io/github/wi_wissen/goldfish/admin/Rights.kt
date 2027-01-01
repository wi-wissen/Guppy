package io.github.wi_wissen.goldfish.admin

import io.github.wi_wissen.goldfish.classroom.TeacherPermission
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.SchoolPublicKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Who is a teacher. Everybody has the same tablet in front of them; a teacher only has more rights on it. Two
 * questions that must not be mixed up:
 *
 * - [isTeachersDevice]: what the tablet is. It says whether colleagues see and lock it, whether it needs a screen lock,
 *   and never depends on who is signed in. A teacher at a pupils' tablet does not free it from the lock of a colleague.
 * - [teacher]: whether the person here has a teacher's rights, by the tablet or by their sign-in.
 */
class Rights(
    private val role: () -> DeviceRole?,
    private val isScreenLockSet: () -> Boolean,
    private val school: () -> ClassroomConfig?,
    /** The permission of the person who is signed in, null without one that is valid at this moment. */
    private val signedIn: (SchoolPublicKey) -> TeacherPermission?,
) {
    val isTeachersDevice: Boolean get() = role() == DeviceRole.TEACHER

    private val seen = MutableStateFlow(false)

    /** Changes at once with the sign-in, the sign-out, the reset and at midnight. */
    val teacher: StateFlow<Boolean> = seen.asStateFlow()

    /** After every change of the configuration, of the screen lock and of the person. */
    @Synchronized
    fun refresh() {
        seen.value = if (isTeachersDevice) isScreenLockSet() else permission() != null
    }

    /** What the devices of a room are shown. Asked anew each time, so one that has ended opens nothing. */
    fun permission(): TeacherPermission? {
        val school = school() ?: return null
        if (!isTeachersDevice) return signedIn(school.publicKey)
        // Whoever finds a teacher's tablet without a screen lock would lead the room.
        return school.privateKey?.takeIf { isScreenLockSet() }?.let(TeacherPermission::WithSchoolKey)
    }
}
