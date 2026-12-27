package io.github.handsomevictor.weather.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import io.github.handsomevictor.weather.domain.update.ApkIdentity
import java.io.File
import java.security.MessageDigest

interface ApkReader {
    /** This app, as it is installed now. */
    fun installed(): ApkIdentity

    /** Null when the file is no complete app, or when it was changed after it was signed. */
    fun read(file: File): ApkIdentity?
}

/** Android itself reads the file and checks its signature. */
class SystemApkReader(private val context: Context) : ApkReader {
    override fun installed(): ApkIdentity = context.packageManager.getPackageInfo(context.packageName, FLAGS).identity()

    override fun read(file: File): ApkIdentity? = context.packageManager.getPackageArchiveInfo(file.path, FLAGS)?.identity()

    private fun PackageInfo.identity() = ApkIdentity(
        packageName, versionName, longVersionCode,
        certificates = signingInfo?.apkContentsSigners.orEmpty().map { it.toByteArray().sha256() }.toSet(),
    )

    private fun ByteArray.sha256() = MessageDigest.getInstance("SHA-256").digest(this).toHexString()

    private companion object {
        /** Android 13 only reads the certificates of a file when the old flag is there, too. The old answer itself is not used. */
        @SuppressLint("PackageManagerGetSignatures")
        @Suppress("DEPRECATION")
        val FLAGS: PackageManager.PackageInfoFlags =
            PackageManager.PackageInfoFlags.of((PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong())
    }
}
