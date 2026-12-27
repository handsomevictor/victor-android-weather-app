package io.github.handsomevictor.weather.domain.update

/** Why there is no new version to install. Every one has its own sentence on the update page. */
enum class UpdateProblem {
    NoConnection,

    /** There is a network, but no answer from GitHub. */
    Unreachable,

    /** The connection broke while the file was loaded. The part that is there stays. */
    Interrupted,

    /** Too many requests came from this address, which a phone shares with many others. */
    Paused,
    NotFound,
    SourceError,
    UnreadableAnswer,
    NoSpace,
    WrongChecksum,
    WrongApp,
    WrongSignature,
}

/**
 * What an installed app or an APK file says about itself.
 *
 * @param certificates the SHA-256 of the certificates that it is signed with.
 */
data class ApkIdentity(val packageName: String, val versionName: String?, val versionCode: Long, val certificates: Set<String>)

/**
 * What is wrong with a file that should be installed over this app, or null when nothing is.
 *
 * Android makes the same comparison when it installs. This one comes earlier, before anybody is asked a question, and it can say what it
 * has found.
 *
 * @param file null when Android could not read it as an app.
 */
fun problemWithUpdate(file: ApkIdentity?, installed: ApkIdentity, version: AppVersion): UpdateProblem? = when {
    file == null || file.packageName != installed.packageName -> UpdateProblem.WrongApp
    file.certificates.isEmpty() || file.certificates != installed.certificates -> UpdateProblem.WrongSignature
    // An older version under a new name. Android refuses to go back, too.
    file.versionName != version.toString() || file.versionCode < installed.versionCode -> UpdateProblem.WrongApp
    else -> null
}
