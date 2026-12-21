package com.robcloud.bloodpressure.update

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.robcloud.bloodpressure.BuildConfig
import kotlinx.coroutines.CancellationException

private const val MAX_ATTEMPTS = 3

/**
 * Whether a background check should go on to download and install what it found. Not while the app
 * is on screen: installing closes it without warning, in the middle of whatever is being typed (the
 * Reading tab's banner offers the update instead). And a fresh download waits for an unmetered network.
 */
internal fun shouldInstallInBackground(
    allowed: Boolean,
    appOnScreen: Boolean,
    downloaded: Boolean,
    metered: Boolean
): Boolean = allowed && !appOnScreen && (downloaded || !metered)

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val store = UpdatePrefsStore(applicationContext)
            val latest = UpdateManager.checkLatest() ?: return Result.success()
            if (UpdateManager.isNewer(latest.versionName, BuildConfig.VERSION_NAME)) {
                store.saveLatestRelease(latest)
                // Download and install it too, when allowed: from Android 12 that usually completes
                // without the user doing anything (see ApkInstaller).
                val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)
                val proceed = shouldInstallInBackground(
                    allowed = store.autoInstall && ApkInstaller.canInstall(applicationContext),
                    appOnScreen = ApkInstaller.isForeground(),
                    downloaded = UpdateManager.isDownloaded(applicationContext, latest),
                    metered = connectivity.isActiveNetworkMetered
                )
                if (proceed) {
                    val file = UpdateManager.download(applicationContext, latest) {}
                    // Asked again: the app may have been opened during the download.
                    if (!ApkInstaller.isForeground()) {
                        UpdateManager.install(applicationContext, file, latest.versionName)
                    }
                }
            } else {
                store.clearLatestRelease()
            }
            Result.success()
        } catch (e: UpdateCheckException) {
            // GitHub answered with an error (usually its rate limit): retrying soon only spends
            // more of the shared limit, so wait for the next scheduled check.
            Result.success()
        } catch (e: CancellationException) {
            throw e // WorkManager cancelled this run (constraints changed, rescheduled) — not a failure
        } catch (e: Exception) {
            // A persistent, unexpected failure (e.g. GitHub changing its response shape) shouldn't
            // retry forever via WorkManager's backoff; give up and wait for the next scheduled
            // check instead, same as the branch above.
            if (runAttemptCount + 1 >= MAX_ATTEMPTS) Result.success() else Result.retry()
        }
    }
}
