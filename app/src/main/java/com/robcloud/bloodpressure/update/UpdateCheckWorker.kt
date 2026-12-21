package com.robcloud.bloodpressure.update

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.robcloud.bloodpressure.BuildConfig
import kotlinx.coroutines.CancellationException

private const val MAX_ATTEMPTS = 3

internal enum class BackgroundInstall { GO, WAIT, SKIP }

/**
 * Whether a background check should go on to download and install what it found. A fresh download
 * is left for an unmetered network at a later check. While the app is in use the install waits
 * (see [ApkInstaller.inUse]), since it would close the app in the middle of whatever is being typed.
 */
internal fun backgroundInstall(allowed: Boolean, inUse: Boolean, downloaded: Boolean, metered: Boolean) = when {
    !allowed || (metered && !downloaded) -> BackgroundInstall.SKIP
    inUse -> BackgroundInstall.WAIT
    else -> BackgroundInstall.GO
}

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
                val decision = backgroundInstall(
                    allowed = store.autoInstall && ApkInstaller.canInstall(applicationContext),
                    inUse = ApkInstaller.inUse(),
                    downloaded = UpdateManager.isDownloaded(applicationContext, latest),
                    metered = connectivity.isActiveNetworkMetered
                )
                when (decision) {
                    BackgroundInstall.SKIP -> Unit
                    // Try again shortly (WorkManager backs off by itself), as the next scheduled
                    // check can be a month away.
                    BackgroundInstall.WAIT -> return Result.retry()
                    BackgroundInstall.GO -> {
                        val file = UpdateManager.download(applicationContext, latest) {}
                        // Asked again: the download leaves time to open the app.
                        if (ApkInstaller.inUse()) return Result.retry()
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
