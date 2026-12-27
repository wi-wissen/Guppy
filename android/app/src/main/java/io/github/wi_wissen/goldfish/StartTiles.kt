package io.github.wi_wissen.goldfish

import android.content.Context
import android.os.SystemClock
import androidx.core.graphics.drawable.toDrawable
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.look.AppIcon
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.notices.Notices
import io.github.wi_wissen.goldfish.store.DeviceSettings
import io.github.wi_wissen.goldfish.ui.ProjectorState
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.clockTime
import io.github.wi_wissen.goldfish.ui.longDate
import io.github.wi_wissen.goldfish.webapp.SiteRules
import io.github.wi_wissen.goldfish.webapp.StartPages

/** What stands on the start screen now. Takes a moment: not on the main thread. */
class StartTiles(private val context: Context) {
    private val maker = AppIcons(context.applicationContext)
    private val icons = mutableMapOf<String, AppIcon>()

    /** [all]: for whoever arranges it, also what is not allowed at the moment. */
    fun state(settings: DeviceSettings, all: Boolean = false): StartState {
        val graph = context.graph
        val rule = if (all) ScreenRule() else graph.kiosk.screen.value
        val kiosk = rule.kiosk
        val shortcuts = if (kiosk == null) graph.shortcuts.all() else emptyMap()
        val apps = graph.catalog.startApps(
            first = kiosk?.toList() ?: settings.android.apps.map { it.packageName },
            only = kiosk != null,
        )
        val teacher = settings.device.role == DeviceRole.TEACHER
        // The start page itself may be what a kiosk allows. It keeps its folders then.
        val home = settings.android.home?.takeIf { kiosk == null || kiosk == it.items.toSet() }
        val allApps = all || home?.allApps != false || teacher
        val named = home?.items?.mapTo(HashSet(), WebAddress::key).orEmpty()
        return StartState(
            deviceName = settings.device.name,
            teacher = teacher,
            time = clockTime(context),
            date = longDate(),
            apps = apps.filter { allApps || it.packageName in named }.map { app ->
                val icon = icons.getOrPut(app.packageName) { maker.of(app.packageName, app.icon) }
                StartTile(app.packageName, app.label, icon, shortcuts[app.packageName].orEmpty())
            },
            bookmarks = (if (all) StartPages.of(settings) else graph.startPages()).filter { allApps || WebAddress.key(it.url) in named }.map { page ->
                val icon = icons.getOrPut("${page.url} ${page.name} ${graph.icons.version.value}") {
                    maker.of(SiteRules.hostOf(page.url).orEmpty(), graph.icons.picture(page).toDrawable(context.resources))
                }
                StartTile(page.url, page.name, icon)
            },
            kiosk = kiosk != null,
            home = home,
            allApps = allApps,
            kioskUntil = rule.kioskUntil?.let { clockTime(context, inMs = it - SystemClock.elapsedRealtime()) },
            lockMissing = teacher && !graph.control.isScreenLockSet,
            helpMissing = !graph.control.isAccessibilityEnabled(),
            noticesMissing = Notices.allowedApps(settings).isNotEmpty() && !NoticeListener.isAccessGranted(context),
            classroom = graph.teacher.isAvailable,
            files = graph.files.services.isNotEmpty() && graph.kiosk.filesAllowed,
            user = graph.files.session.value?.user ?: graph.server.teacherPass.value?.user,
            pinned = if (kiosk != null) apps.size else settings.android.apps.size.coerceIn(3, 8),
            blocks = graph.blocks.active.value,
            settings = kiosk == null,
            canBeDark = graph.control.canSetNight,
            projector = graph.projector.connected.value.let { if (it != null || graph.projector.isAvailable) ProjectorState(it) else null },
            browser = graph.catalog.browsers().firstOrNull(),
            first = settings.android.apps.count { own -> apps.any { it.packageName == own.packageName } },
        )
    }
}
