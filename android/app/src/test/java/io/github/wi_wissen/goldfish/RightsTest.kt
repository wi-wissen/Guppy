package io.github.wi_wissen.goldfish

import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.admin.Rights
import io.github.wi_wissen.goldfish.classroom.TeacherPermission
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.SchoolKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class RightsTest {
    private val graph = ApplicationProvider.getApplicationContext<TestApp>().graph
    private val key: SchoolKey by lazy {
        graph.config.fill(ConfigFile.CLASSROOM to File("../../shared/config-fixtures/valid/classroom-test-only-key.json").readText())
        (graph.config.model(ConfigFile.CLASSROOM) as ClassroomConfig).privateKey!!
    }
    private var role: DeviceRole? = DeviceRole.PUPIL
    private var locked = false
    private var school: ClassroomConfig? = null
    private var pass: TeacherPermission? = null
    private val rights = Rights({ role }, { locked }, { school }) { pass }

    private fun isTeacher(): Boolean {
        rights.refresh()
        return rights.teacher.value
    }

    @Test
    fun `a guest and a pupil have no rights, a signed-in teacher has them until the permit ends`() {
        school = ClassroomConfig(key.public, key)
        assertFalse(isTeacher())
        locked = true
        assertFalse("a screen lock makes nobody a teacher", isTeacher())
        pass = TeacherPermission.WithSchoolKey(key) // any one that is valid
        assertTrue(isTeacher())
        assertFalse("the tablet stays one of the pupils, colleagues can lock it", rights.isTeachersDevice)
        pass = null
        assertFalse(isTeacher())
        assertNull(rights.permission())
    }

    @Test
    fun `without the key of the school nobody can prove to be a teacher`() {
        pass = TeacherPermission.WithSchoolKey(key)
        assertFalse(isTeacher())
        role = null
        assertFalse("not set up", isTeacher())
    }

    @Test
    fun `a teacher's tablet gives them to whoever opens its screen lock`() {
        role = DeviceRole.TEACHER
        school = ClassroomConfig(key.public, key)
        assertFalse(isTeacher())
        assertNull(rights.permission())
        locked = true
        assertTrue(isTeacher())
        assertNotNull(rights.permission())
        school = ClassroomConfig(key.public)
        assertNull("the public half leads no room", rights.permission())
        school = null
        assertTrue("without a classroom too", isTeacher())
        assertEquals(null, rights.permission())
    }
}
