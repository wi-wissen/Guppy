// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import io.github.wi_wissen.goldfish.config.ProblemCode.DUPLICATE
import io.github.wi_wissen.goldfish.config.ProblemCode.EMPTY
import io.github.wi_wissen.goldfish.config.ProblemCode.EXAMPLE
import io.github.wi_wissen.goldfish.config.ProblemCode.MISSING_KEY
import io.github.wi_wissen.goldfish.config.ProblemCode.TYPE
import io.github.wi_wissen.goldfish.config.ProblemCode.VALUE

// android.json, the one file Goldfish OS does not have. The rules are listed in android/config/API.md.

private const val OWN_PACKAGE = "io.github.wi_wissen.goldfish"
private const val MAX_PACKAGE_NAME = 223
private const val MAX_SETTINGS = 100
private const val MAX_SETTING_NAME = 200
private const val MAX_SETTING_TEXT = 10000
private const val MAX_SETTING_LIST = 1000
private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
private val FINGERPRINT = Regex("[0-9A-Fa-f]{64}|([0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}")
private const val MAX_HOST = 253
private val WEBSITE = Regex("([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\\.)+[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?")
private val WHOLE_NUMBER = Regex("-?[0-9]+")
private val HOST = Regex("[a-z0-9]([a-z0-9.-]*[a-z0-9])?")

// Google's IDs have 21 digits today. The documentation only says "integer string", so leave room.
private val ACCOUNT_ID = Regex("[0-9]{10,30}")

internal fun checkAndroid(c: Checker, root: Node.Obj): AndroidConfig {
    c.keys(root, listOf("version", "apps", "add", "remove", "extra", "kiosk", "factory_reset_accounts", "web_apps", "home", "app_sets", "themed_icons"))
    val packages = HashSet<String>()
    val apps = c.list(root, "apps")?.items.orEmpty().mapIndexedNotNull { index, item ->
        checkApp(c, index, item, packages)
    }
    val added = HashSet<String>()
    val add = c.list(root, "add")?.items.orEmpty().mapIndexedNotNull { index, item -> checkApp(c, index, item, added) }
    val remove = c.list(root, "remove")?.let {
        checkNames(c, it, onRequest = false, "is not in the standard list", "steht nicht in der Standardliste")
    }.orEmpty()
    val extra = c.list(root, "extra")?.let {
        checkNames(c, it, onRequest = true, "is not an app that Guppy brings only on request", "ist keine App, die Guppy nur auf Wunsch mitbringt")
    }.orEmpty()
    if ("apps" in root.entries) {
        for (key in listOf("add", "remove", "extra")) {
            val node = root.entries[key] ?: continue
            c.add(
                node, VALUE,
                "\"$key\" changes the standard list, \"apps\" replaces it: use one or the other.",
                "\"$key\" ändert die Standardliste, \"apps\" ersetzt sie: Nur eines von beiden geht.",
            )
        }
    }
    val addresses = HashSet<String>()
    val webApps = c.list(root, "web_apps")?.items.orEmpty().mapIndexedNotNull { index, item -> checkWebApp(c, index, item, addresses) }
    val kiosk = c.obj(root, "kiosk")?.let { checkKiosk(c, it) } ?: Kiosk()
    val seen = HashSet<String>()
    val accounts = c.list(root, "factory_reset_accounts")?.items.orEmpty().mapIndexedNotNull { index, item ->
        c.asText(index.toString(), item)?.also { checkAccount(c, item, it, seen) }
    }
    val home = c.obj(root, "home")?.let { checkHome(c, it) }
    val appSets = c.list(root, "app_sets")?.let { checkAppSets(c, it) }.orEmpty()
    return AndroidConfig(
        apps = apps,
        kiosk = kiosk,
        factoryResetAccounts = accounts,
        webApps = webApps,
        home = home,
        themedIcons = c.bool(root, "themed_icons") ?: false,
        appSets = appSets,
        wholeList = "apps" in root.entries,
        add = add,
        remove = remove,
        extra = extra,
    )
}

/** Apps by what they are for: those of the standard list, or those [onRequest]. */
private fun checkNames(c: Checker, node: Node.Arr, onRequest: Boolean, unknown: String, unknownDe: String): Set<StandardApp> {
    val known = StandardApp.entries.filter { it.onRequest == onRequest }.associateBy(StandardApp::id)
    val named = HashSet<StandardApp>()
    node.items.forEachIndexed { index, item ->
        val id = c.asText(index.toString(), item) ?: return@forEachIndexed
        val app = known[id]
        val list = known.keys.joinToString(", ")
        if (app == null) {
            c.add(
                item, VALUE,
                "\"${echo(id)}\" $unknown (there are: $list).",
                "\"${echo(id)}\" $unknownDe (es gibt: $list).",
            )
        } else if (!named.add(app)) {
            c.add(item, DUPLICATE, "\"$id\" is listed twice.", "\"$id\" steht doppelt in der Liste.")
        }
    }
    return named
}

private fun checkApp(c: Checker, index: Int, item: Node, packages: MutableSet<String>): AndroidApp? {
    val app = c.asObject(index.toString(), item) ?: return null
    c.keys(app, listOf("package", "source", "signer", "settings", "notifications"), required = listOf("package", "source"))
    val name = c.text(app, "package")
    if (name != null) {
        val node = app.entries.getValue("package")
        if (checkPackageName(c, node, name, packages) && name == OWN_PACKAGE) {
            c.add(
                node, VALUE,
                "Guppy updates itself; leave it out of the list.",
                "Guppy aktualisiert sich selbst und gehört nicht in die Liste.",
            )
        }
    }
    val source = c.text(app, "source")?.let { checkSource(c, app.entries.getValue("source"), it) }
    val signer = c.text(app, "signer")
    if (signer != null && !FINGERPRINT.matches(signer)) {
        c.add(
            app.entries.getValue("signer"), VALUE,
            "\"signer\" is the SHA-256 fingerprint of the signing certificate: 64 digits 0-9 and a-f, " +
                "with or without colons.",
            "\"signer\" ist der SHA-256-Fingerabdruck des Signaturzertifikats: 64 Zeichen 0-9 und a-f, " +
                "mit oder ohne Doppelpunkte.",
        )
    }
    if ("signer" !in app.entries && source != null && source != AppSource.FDroid) {
        c.add(
            app, MISSING_KEY,
            "\"signer\" is missing (only apps from \"fdroid\" do without it).",
            "\"signer\" fehlt (nur Apps von \"fdroid\" brauchen es nicht).",
        )
    }
    val settings = c.obj(app, "settings")?.let { checkSettings(c, it, name.orEmpty()) }.orEmpty()
    return AndroidApp(name.orEmpty(), source ?: AppSource.FDroid, signer?.replace(":", "")?.lowercase(), settings, c.bool(app, "notifications") ?: false)
}

/** The kinds of values Android can hand to an app. Which names an app knows is up to the app. */
private fun checkSettings(c: Checker, node: Node.Obj, packageName: String): Map<String, Any> {
    if (packageName.startsWith("com.android.") && packageName != "com.android.chrome") {
        c.add(
            node, VALUE,
            "\"settings\" are for apps of the school, not for parts of Android.",
            "\"settings\" sind für Apps der Schule, nicht für Teile von Android.",
        )
    }
    if (node.entries.size > MAX_SETTINGS) {
        c.add(
            node, VALUE,
            "an app can have at most $MAX_SETTINGS settings.", "eine App kann höchstens $MAX_SETTINGS Einstellungen haben.",
        )
    }
    return buildMap { for ((key, value) in node.entries) checkSetting(c, key, value)?.let { put(key, it) } }
}

private fun checkSetting(c: Checker, key: String, node: Node): Any? {
    val value: Any? = when (node) {
        is Node.Bool -> node.value
        is Node.Str -> node.value
        is Node.Num -> node.raw.takeIf(WHOLE_NUMBER::matches)?.toIntOrNull()
        is Node.Arr -> node.items.mapIndexedNotNull { index, item -> c.asText(index.toString(), item) }
        else -> null
    }
    val name = echo(key)
    if (value == null) {
        c.add(
            node, TYPE,
            "\"$name\" must be true, false, a whole number, a text or a list of texts.",
            "\"$name\" muss true, false, eine ganze Zahl, ein Text oder eine Liste von Texten sein.",
        )
    }
    val texts = (value as? List<*>)?.filterIsInstance<String>() ?: listOfNotNull(value as? String)
    if (key.length !in 1..MAX_SETTING_NAME || texts.size > MAX_SETTING_LIST || texts.any { it.length > MAX_SETTING_TEXT }) {
        c.add(
            node, VALUE,
            "\"$name\" is too long: at most $MAX_SETTING_NAME characters for the name, $MAX_SETTING_TEXT for a text " +
                "and $MAX_SETTING_LIST entries in a list.",
            "\"$name\" ist zu lang: höchstens $MAX_SETTING_NAME Zeichen für den Namen, $MAX_SETTING_TEXT für einen Text " +
                "und $MAX_SETTING_LIST Einträge in einer Liste.",
        )
    }
    return value
}

/** Whether [name] is a package name that was not listed before. */
internal fun checkPackageName(c: Checker, node: Node, name: String, seen: MutableSet<String>): Boolean {
    if (name.length > MAX_PACKAGE_NAME || !PACKAGE_NAME.matches(name)) {
        c.add(
            node, VALUE,
            "\"${echo(name)}\" is not the package name of an Android app (for example org.example.app).",
            "\"${echo(name)}\" ist kein Paketname einer Android-App (zum Beispiel org.example.app).",
        )
        return false
    }
    if (!seen.add(name)) {
        c.add(
            node, DUPLICATE,
            "the app \"${echo(name)}\" is listed twice.", "die App \"${echo(name)}\" steht doppelt in der Liste.",
        )
        return false
    }
    return true
}

private fun checkSource(c: Checker, node: Node, source: String): AppSource? {
    if (source == "fdroid") return AppSource.FDroid
    if (source == "server") return AppSource.SchoolServer
    val address = if (source.any(::isPythonSpace)) null else Address.split(source)
    val host = address?.host
    val ok = address != null && host != null && address.scheme == "https" && address.portOk &&
        '#' !in source && '@' !in address.authority && (':' in host || HOST.matches(host))
    if (ok) return AppSource.Https(source)
    val shown = echo(redactAddress(source))
    c.add(
        node, VALUE,
        "\"$shown\" is not \"fdroid\", \"server\" or an https:// address without a user name and without #.",
        "\"$shown\" ist nicht \"fdroid\", \"server\" oder eine https://-Adresse ohne Benutzernamen und ohne #.",
    )
    return null
}

private fun checkWebApp(c: Checker, index: Int, item: Node, addresses: MutableSet<String>): WebApp? {
    val app = c.asObject(index.toString(), item) ?: return null
    c.keys(app, listOf("url", "name", "hosts", "open"), required = listOf("url"))
    val url = c.text(app, "url")
    if (url != null) checkWebsite(c, app.entries.getValue("url"), url, addresses)
    val name = c.text(app, "name")
    val hosts = c.list(app, "hosts")?.items.orEmpty().mapIndexedNotNull { at, node ->
        val host = c.asText(at.toString(), node) ?: return@mapIndexedNotNull null
        if (host.length > MAX_HOST || !WEBSITE.matches(host)) {
            val shown = echo(redactAddress(host))
            c.add(
                node, VALUE,
                "\"$shown\" is not the name of a website (for example login.example.org, without https:// and " +
                    "without a path).",
                "\"$shown\" ist kein Name einer Website (zum Beispiel login.example.org, ohne https:// und ohne Pfad).",
            )
        }
        host.lowercase()
    }
    val open = when (c.oneOfTwo(app, "open", "window", "browser")) {
        "window" -> OpenIn.WINDOW
        "browser" -> OpenIn.BROWSER
        else -> null
    }
    return WebApp(url.orEmpty(), name, hosts, open)
}

private fun checkWebsite(c: Checker, node: Node, url: String, seen: MutableSet<String>) {
    val address = if (isWebAddress(url)) Address.split(url) else null
    val shown = echo(redactAddress(url))
    if (address?.host == null || !address.portOk || '@' in address.authority) {
        c.add(
            node, VALUE,
            "\"$shown\" is not an http:// or https:// address without a user name.",
            "\"$shown\" ist keine http://- oder https://-Adresse ohne Benutzernamen.",
        )
    } else if (!seen.add(WebAddress.key(url))) {
        c.add(node, DUPLICATE, "\"$shown\" is listed twice.", "\"$shown\" steht doppelt in der Liste.")
    }
}

private fun checkKiosk(c: Checker, node: Node.Obj): Kiosk {
    c.keys(node, listOf("enabled", "packages", "web_apps"), required = listOf("enabled"))
    val enabled = c.bool(node, "enabled") ?: false
    val seen = HashSet<String>()
    val list = c.list(node, "packages")
    val packages = list?.items.orEmpty().mapIndexedNotNull { index, item ->
        c.asText(index.toString(), item)?.also { checkPackageName(c, item, it, seen) }
    }
    val addresses = HashSet<String>()
    val websites = c.list(node, "web_apps")
    val webApps = websites?.items.orEmpty().mapIndexedNotNull { index, item ->
        val url = c.asText(index.toString(), item) ?: return@mapIndexedNotNull null
        checkWebsite(c, item, url, addresses)
        url
    }
    val missing = "packages" !in node.entries
    if (enabled && websites?.items.isNullOrEmpty() && (missing || list?.items?.isEmpty() == true)) {
        c.add(
            list ?: node, EMPTY,
            "the kiosk is enabled, but \"packages\" names no app.",
            "der Kiosk ist eingeschaltet, aber \"packages\" nennt keine App.",
        )
    }
    return Kiosk(enabled, packages, webApps)
}

private fun checkAccount(c: Checker, node: Node, account: String, seen: MutableSet<String>) {
    when {
        '@' in account -> c.add(
            node, VALUE,
            "Android needs the numeric Google account ID here, not the e-mail address. The account's owner " +
                "finds it with \"people.get\" for people/me in Google's People API: the digits after \"people/\".",
            "Android braucht hier die Nummer des Google-Kontos (Google-Konto-ID), nicht die E-Mail-Adresse. " +
                "Wer das Konto besitzt, findet sie mit \"people.get\" für people/me in Googles People API: die " +
                "Ziffern hinter \"people/\".",
        )
        !ACCOUNT_ID.matches(account) -> c.add(
            node, VALUE,
            "a Google account ID has only digits (usually 21), without \"people/\".",
            "eine Google-Konto-ID besteht nur aus Ziffern (meist 21), ohne \"people/\".",
        )
        account.all { it == '0' } -> c.add(
            node, EXAMPLE,
            "the Google account ID is still an example value.",
            "die Google-Konto-ID ist noch ein Beispielwert.",
        )
        !seen.add(account) -> c.add(
            node, DUPLICATE,
            "this Google account ID is listed twice.",
            "diese Google-Konto-ID steht doppelt in der Liste.",
        )
    }
}
