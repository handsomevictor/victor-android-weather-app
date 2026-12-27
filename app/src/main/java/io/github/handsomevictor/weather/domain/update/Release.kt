package io.github.handsomevictor.weather.domain.update

import kotlinx.serialization.Serializable

/** A release as the source describes it. Not every one of them is a version of the app. */
data class PublishedRelease(val tag: String, val isDraft: Boolean, val notes: String, val files: List<ReleaseFile>)

/** @param size in bytes. */
@Serializable
data class ReleaseFile(val name: String, val url: String, val size: Long)

/** A release that this app can load, check and install. */
@Serializable
data class Release(val version: AppVersion, val notes: String, val apk: ReleaseFile, val checksumUrl: String)

/**
 * The highest version of all releases, whatever their order and also when it is marked as a pre-release: before
 * version 1.0.0 every release is one. Tags that are no versions, drafts, and releases without both files do not count.
 */
fun List<PublishedRelease>.newest(): Release? = mapNotNull { it.asRelease() }.maxByOrNull { it.version }

private fun PublishedRelease.asRelease(): Release? {
    val version = if (isDraft) null else AppVersion.ofTag(tag)
    val name = "weather-$tag.apk"
    val apk = files.find { it.name == name }
    val checksum = files.find { it.name == "$name.sha256" }
    return if (version == null || apk == null || apk.size <= 0 || checksum == null) null else Release(version, notes, apk, checksum.url)
}

/**
 * The SHA-256 in a checksum file: 64 hexadecimal digits, and usually the name of the file after them.
 * Null when the text is something else, for example an error page.
 */
fun checksumIn(text: String): String? = text.trim().split(' ', '\t', '\n', '\r').first().takeIf(SHA_256::matches)?.lowercase()

private val SHA_256 = Regex("[0-9a-fA-F]{64}")
