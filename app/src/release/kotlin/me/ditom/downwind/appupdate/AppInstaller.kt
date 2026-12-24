package me.ditom.downwind.appupdate

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.security.MessageDigest

/*
 * The install session. Android's installer asks the user before anything is installed; Downwind never requests an
 * install without that question.
 */

private fun installer(context: Context) = context.packageManager.packageInstaller

internal fun createSession(context: Context, release: AppRelease): Int {
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
    params.setAppPackageName(context.packageName)
    params.setSize(release.apkBytes)
    if (Build.VERSION.SDK_INT >= 31) {
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
    }
    return installer(context).createSession(params)
}

/** Copies the verified file into the session, hashing the bytes actually written. False when they are not the release. */
internal fun writeSession(context: Context, id: Int, apk: File, sha256: String): Boolean =
    installer(context).openSession(id).use { session ->
        val digest = MessageDigest.getInstance("SHA-256")
        session.openWrite("base.apk", 0, apk.length()).use { output ->
            apk.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
            session.fsync(output)
        }
        digest.digest().joinToString("") { "%02x".format(it) } == sha256
    }

internal fun commitSession(context: Context, id: Int) {
    // Explicit, to this app's own receiver. Mutable, because Android adds the result to it.
    val result = Intent(context, InstallStatusReceiver::class.java)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    val status = PendingIntent.getBroadcast(context, id, result, flags)
    installer(context).openSession(id).use { it.commit(status.intentSender) }
}

/** Sessions this app made and no longer records: left over from a process that ended before recording them. */
internal fun abandonStraySessions(context: Context, keep: Int?) {
    installer(context).mySessions.filter { it.sessionId != keep }.forEach { abandonSession(context, it.sessionId) }
}

/** Not exported: only the pending intent this app handed to Android reaches it. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdates.get(context).onInstallStatus(intent)
}
