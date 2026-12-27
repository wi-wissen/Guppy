package io.github.wi_wissen.goldfish

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.setup.HomeProvider
import io.github.wi_wissen.goldfish.store.Arranged
import java.io.FileNotFoundException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class HomeProviderTest {
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph get() = app.graph
    private val provider by lazy { Robolectric.setupContentProvider(HomeProvider::class.java) }

    @Before
    fun setUp() {
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        graph.state.finished = true
        val start = ComponentName("org.example.here", "org.example.here.Start")
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(start)
            addIntentFilterForActivity(start, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
        ShadowBinder.setCallingUid(Process.SHELL_UID)
    }

    /** Robolectric's pipe is a file, which is empty until something was written. */
    private fun read(path: String = "layout", mode: String = "r"): String {
        val uri = Uri.parse("content://io.github.wi_wissen.goldfish.home/$path")
        return provider.openFile(uri, mode).use { pipe ->
            Thread.sleep(500)
            ParcelFileDescriptor.AutoCloseInputStream(pipe).readBytes().decodeToString()
        }
    }

    @Test
    fun `only the shell reads it, and only while USB debugging is open`() {
        assertThrows(FileNotFoundException::class.java) { read() }
        graph.policies.openUsb()
        assertEquals("{ \"version\": 1 }\n", read())
        assertThrows(FileNotFoundException::class.java) { read("android.json") }
        assertThrows(FileNotFoundException::class.java) { read(mode = "w") }
        ShadowBinder.setCallingUid(10_123)
        assertThrows(SecurityException::class.java) { read() }
    }

    @Test
    fun `an app that is not here is named beside it`() {
        graph.policies.openUsb()
        val page = "https://moodle.example.org/"
        graph.config.arrange(Arranged.IN_FORCE, HomeLayout(listOf("org.example.gone"), listOf(listOf(HomeEntry.Folder("A", listOf("org.example.here", "org.example.other")), HomeEntry.Item(page), HomeEntry.Item(app.packageName)))))
        val file = JSONObject(read())
        assertEquals("[]", file.getJSONObject("home").getJSONArray("dock").toString())
        assertEquals("""[[{"folder":"A","items":["org.example.here"]},"$page"]]""", file.getJSONObject("home").getJSONArray("pages").toString().replace("\\/", "/"))
        assertEquals(listOf("org.example.here"), file.getJSONObject("names").keys().asSequence().toList())
        assertEquals("""["org.example.gone","org.example.other"]""", file.getJSONArray("not_installed").toString())
    }
}
