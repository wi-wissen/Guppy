// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import io.github.wi_wissen.goldfish.config.ProblemCode.DUPLICATE
import io.github.wi_wissen.goldfish.config.ProblemCode.EMPTY
import io.github.wi_wissen.goldfish.config.ProblemCode.EXAMPLE
import io.github.wi_wissen.goldfish.config.ProblemCode.MISSING_KEY
import io.github.wi_wissen.goldfish.config.ProblemCode.VALUE

// android.json, the one file Goldfish OS does not have. The rules are listed in android/config/API.md.

private const val OWN_PACKAGE = "io.github.wi_wissen.goldfish"
private const val MAX_PACKAGE_NAME = 223
private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
private val FINGERPRINT = Regex("[0-9A-Fa-f]{64}|([0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}")
private val HOST = Regex("[a-z0-9]([a-z0-9.-]*[a-z0-9])?")

// Google's IDs have 21 digits today. The documentation only says "integer string", so leave room.
private val ACCOUNT_ID = Regex("[0-9]{10,30}")

internal fun checkAndroid(c: Checker, root: Node.Obj): AndroidConfig {
    c.keys(root, listOf("version", "apps", "kiosk", "factory_reset_accounts", "desktop_mode", "home", "app_sets"))
    val packages = HashSet<String>()
    val apps = c.list(root, "apps")?.items.orEmpty().mapIndexedNotNull { index, item ->
        checkApp(c, index, item, packages)
    }
    val kiosk = c.obj(root, "kiosk")?.let { checkKiosk(c, it) } ?: Kiosk()
    val seen = HashSet<String>()
    val accounts = c.list(root, "factory_reset_accounts")?.items.orEmpty().mapIndexedNotNull { index, item ->
        c.asText(index.toString(), item)?.also { checkAccount(c, item, it, seen) }
    }
    val desktopMode = c.bool(root, "desktop_mode") ?: true
    val home = c.obj(root, "home")?.let { checkHome(c, it) }
    val appSets = c.list(root, "app_sets")?.let { checkAppSets(c, it) }.orEmpty()
    return AndroidConfig(apps, kiosk, accounts, desktopMode, home, appSets, "apps" in root.entries)
}

private fun checkApp(c: Checker, index: Int, item: Node, packages: MutableSet<String>): AndroidApp? {
    val app = c.asObject(index.toString(), item) ?: return null
    c.keys(app, listOf("package", "source", "signer", "notifications"), required = listOf("package", "source"))
    val name = c.text(app, "package")
    if (name != null) {
        val node = app.entries.getValue("package")
        if (checkPackageName(c, node, name, packages) && name == OWN_PACKAGE) {
            c.add(
                node, VALUE,
                "Guppy updates itself; leave it out of \"apps\".",
                "Guppy aktualisiert sich selbst und gehört nicht in \"apps\".",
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
    return AndroidApp(name.orEmpty(), source ?: AppSource.FDroid, signer?.replace(":", "")?.lowercase(), c.bool(app, "notifications") ?: false)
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

private fun checkKiosk(c: Checker, node: Node.Obj): Kiosk {
    c.keys(node, listOf("enabled", "packages"), required = listOf("enabled"))
    val enabled = c.bool(node, "enabled") ?: false
    val seen = HashSet<String>()
    val list = c.list(node, "packages")
    val packages = list?.items.orEmpty().mapIndexedNotNull { index, item ->
        c.asText(index.toString(), item)?.also { checkPackageName(c, item, it, seen) }
    }
    val missing = "packages" !in node.entries
    if (enabled && (missing || list?.items?.isEmpty() == true)) {
        c.add(
            list ?: node, EMPTY,
            "the kiosk is enabled, but \"packages\" names no app.",
            "der Kiosk ist eingeschaltet, aber \"packages\" nennt keine App.",
        )
    }
    return Kiosk(enabled, packages)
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
