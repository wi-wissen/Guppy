package io.github.wi_wissen.goldfish.capture

/**
 * Which apps came to the front last, as Android reports them. In memory only, and nothing but their names. Android does
 * not say which app is in front in the moment when one has just opened; the reports arrive all the same, some a little
 * later.
 */
class LastPages(private val own: String, private val now: () -> Long) {
    private class Page(val app: String, val at: Long)

    private val pages = ArrayDeque<Page>()

    /** Notes and covers of this app lie above the other apps. Only its pages count, and those have names of their own. */
    @Synchronized
    fun came(app: String, page: String) {
        if (app == own && !page.startsWith(own)) return
        pages.addLast(Page(app, now()))
        if (pages.size > MOST) pages.removeFirst()
    }

    /**
     * The app that was in front at [at]. [isApp] knows keyboards, bars and dialogs of Android, which report themselves
     * too. This app itself, if its own page was; null if nobody knows.
     */
    @Synchronized
    fun inFrontAt(at: Long, isApp: (String) -> Boolean): String? {
        val home = pages.lastOrNull { it.app == own && it.at <= at }
        val since = home?.at ?: 0
        return pages.lastOrNull { it.app != own && it.at in since..at + LATE_MS && isApp(it.app) }?.app ?: home?.app
    }

    @Synchronized
    fun forget() = pages.clear()

    private companion object {
        const val MOST = 30
        const val LATE_MS = 1_500L
    }
}
