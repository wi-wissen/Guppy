package io.github.wi_wissen.goldfish.apps

import io.github.wi_wissen.goldfish.config.AppSource
import java.net.HttpURLConnection

/**
 * Finds the newest release of a project at GitHub whose files carry the version in their name. GitHub's API allows few
 * questions without an account, and all tablets of a school share one address. So this asks for the page
 * "releases/latest", which leads to the page of the newest release. GitHub leaves out drafts and what the project has
 * marked as a prerelease.
 */
class GitHubReleases(private val downloads: Downloads, private val base: String = "https://github.com") {
    /** The address of the file. Throws [HttpStatusException] with 404 if there is no proper release. */
    suspend fun find(source: AppSource.GitHubRelease): String {
        var page = "$base/${source.repository}/releases/latest"
        repeat(MAX_HOPS) {
            val next = downloads.redirect(page) ?: throw none()
            // A project that was renamed leads to its new name first. Nothing else is followed.
            if (!next.startsWith("$base/")) throw none()
            val parts = next.removePrefix("$base/").split('/')
            when {
                parts.size == 5 && parts[2] == "releases" && parts[3] == "tag" -> {
                    val tag = parts[4]
                    if (!TAG.matches(tag) || NIGHTLY in tag.lowercase()) throw none()
                    return "$base/${parts[0]}/${parts[1]}/releases/download/$tag/${source.file.replace("{version}", tag.removePrefix("v"))}"
                }
                parts.size == 4 && parts[2] == "releases" && parts[3] == "latest" -> page = next
                else -> throw none() // the empty list of releases
            }
        }
        throw none()
    }

    private fun none() = HttpStatusException(HttpURLConnection.HTTP_NOT_FOUND)

    private companion object {
        const val MAX_HOPS = 3
        const val NIGHTLY = "nightly"

        /** It becomes a part of a file name. */
        val TAG = Regex("[0-9A-Za-z][0-9A-Za-z._-]{0,63}")
    }
}
