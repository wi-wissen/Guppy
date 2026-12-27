package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.classroom.ChromePolicy
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.Bookmark
import io.github.wi_wissen.goldfish.config.OpenIn
import io.github.wi_wissen.goldfish.config.WebApp
import io.github.wi_wissen.goldfish.webapp.SiteRules
import io.github.wi_wissen.goldfish.webapp.StartPage
import io.github.wi_wissen.goldfish.webapp.StartPages
import io.github.wi_wissen.goldfish.webapp.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteRulesTest {
    private val rules = SiteRules("https://www.school.example/start", listOf("login.example.org"), emptyList(), emptyList())

    private fun SiteRules.expect(verdict: Verdict, vararg urls: String) = urls.forEach { assertEquals(it, verdict, page(it)) }

    @Test
    fun `only the listed websites open as a page`() {
        rules.expect(
            Verdict.OPEN,
            "https://www.school.example/", "https://school.example", "http://school.example:8080/a?b#c", "https://plan.school.example/",
            "https://login.example.org/x", "https://a.login.example.org/", "https://SCHOOL.example./", "about:blank",
            "blob:https://school.example/6a1f",
        )
        rules.expect(
            Verdict.FOREIGN,
            "https://example.org/", "https://school.example.evil.org/", "https://notschool.example/", "https://evil.org/school.example",
            "https://evil.org/?https://school.example/", "https://evil.org#school.example", "https://school.example@evil.org/",
            "https://school.example:pw@evil.org/", "blob:https://evil.org/6a1f",
        )
        rules.expect(
            Verdict.NO_PAGE,
            "file:///sdcard/a.html", "content://a/b", "intent://school.example/#Intent;scheme=https;end", "javascript:alert(1)", "data:text/html,a",
            "tel:110", "mailto:a@school.example", "market://details?id=a", "ftp://school.example/", "https:///", "", "https://evil.org\\@school.example/",
            "about:config", "file://school.example/",
        )
    }

    @Test
    fun `www alone does not open a whole country`() {
        val short = SiteRules("https://www.de/", emptyList(), emptyList(), emptyList())
        short.expect(Verdict.OPEN, "https://www.de/")
        short.expect(Verdict.FOREIGN, "https://example.de/")
        val address = SiteRules("http://10.1.2.3:8080/", emptyList(), emptyList(), emptyList())
        address.expect(Verdict.OPEN, "http://10.1.2.3/")
        address.expect(Verdict.FOREIGN, "http://10.1.2.30/", "http://110.1.2.3/")
    }

    @Test
    fun `a page may use frames, a tap in a foreign one leads nowhere`() {
        val video = "https://video.example.net/embed"
        assertEquals("put there by the page", Verdict.OPEN, rules.frame(video, false, "https://school.example/"))
        assertEquals("after a tap on the page", Verdict.OPEN, rules.frame(video, true, "https://school.example/"))
        assertEquals("goes on by itself", Verdict.OPEN, rules.frame(video, false, "https://other.example.net/"))
        assertEquals("a tap inside", Verdict.FOREIGN, rules.frame(video, true, "https://video.example.net/"))
        assertEquals("a tap, sender unknown", Verdict.FOREIGN, rules.frame(video, true, null))
        assertEquals("back to the page", Verdict.OPEN, rules.frame("https://school.example/a", true, video))
        assertEquals(Verdict.OPEN, rules.frame("about:srcdoc", true, null))
        assertEquals(Verdict.NO_PAGE, rules.frame("intent://a#Intent;end", false, "https://school.example/"))
        assertTrue(rules.isOwn("plan.school.example"))
        assertFalse(rules.isOwn("video.example.net"))
    }

    private fun filtered(settings: WebfilterSettings) = ChromePolicy.of(settings).let { SiteRules("https://school.example/", listOf("duckduckgo.com"), it.urlBlocklist, it.urlAllowlist) }

    @Test
    fun `the web filter counts as in Chrome`() {
        val block = filtered(WebfilterSettings(WebfilterSettings.Mode.BLOCK, setOf(WebfilterSettings.Category.AI), listOf("school.example/games", "video.example.net"), emptyList()))
        block.expect(Verdict.OPEN, "https://school.example/", "https://noai.duckduckgo.com/")
        block.expect(Verdict.FILTERED, "https://school.example/games/1", "https://plan.school.example/games", "https://duckduckgo.com/?q=a")
        assertEquals(Verdict.FILTERED, block.frame("https://video.example.net/a", false, "https://school.example/"))
        val allow = filtered(WebfilterSettings(WebfilterSettings.Mode.ALLOW, emptySet(), emptyList(), listOf("school.example/learn")))
        allow.expect(Verdict.OPEN, "https://school.example/learn/1")
        allow.expect(Verdict.FILTERED, "https://school.example/", "https://duckduckgo.com/")
    }

    @Test
    fun `bookmarks and android json together`() {
        val bookmarks = listOf(Bookmark("School", "https://school.example"), Bookmark("Meet", "https://meet.example/"), Bookmark("Odd", "http://?"))
        val android = AndroidConfig(
            webApps = listOf(
                WebApp("https://anton.app/", hosts = listOf("a.example")), WebApp("https://School.example/", hosts = listOf("login.example.org")),
                WebApp("https://meet.example", "Conference", open = OpenIn.BROWSER),
            ),
        )
        val pages = StartPages.of(bookmarks, android, teacher = false)
        assertEquals(
            listOf(
                StartPage("https://school.example", "School", listOf("login.example.org")),
                StartPage("https://meet.example/", "Conference", inBrowser = true),
                StartPage("http://?", "Odd", inBrowser = true),
                StartPage("https://anton.app/", "anton.app", listOf("a.example")),
            ),
            pages,
        )
        val kiosk = StartPages.inKiosk(pages, linkedSetOf("org.example.app", "https://anton.app", "https://new.example/a", "https://meet.example/"))
        assertEquals(listOf(pages[3], StartPage("https://new.example/a", "new.example"), pages[1].copy(inBrowser = false)), kiosk)
        val teacher = StartPages.of(bookmarks, AndroidConfig(webApps = listOf(WebApp("https://school.example", open = OpenIn.WINDOW), WebApp("https://anton.app/"))), teacher = true)
        assertEquals("a teacher's tablet opens the browser unless told otherwise", listOf(false, true, true, true), teacher.map { it.inBrowser })
    }
}
