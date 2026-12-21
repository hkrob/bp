package com.robcloud.bloodpressure.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundInstallTest {
    private fun decide(allowed: Boolean = true, appOnScreen: Boolean = false, downloaded: Boolean = false, metered: Boolean = false) =
        shouldInstallInBackground(allowed, appOnScreen, downloaded, metered)

    @Test
    fun `goes ahead when the app is closed and on Wi-Fi`() = assertTrue(decide())

    @Test
    fun `never replaces the app while it is on screen`() = assertFalse(decide(appOnScreen = true, downloaded = true))

    @Test
    fun `respects the setting`() = assertFalse(decide(allowed = false, downloaded = true))

    @Test
    fun `mobile data only installs what is already here`() {
        assertFalse(decide(metered = true))
        assertTrue(decide(metered = true, downloaded = true))
    }

    @Test
    fun `only a file of exactly the released size counts as downloaded`() {
        assertTrue(UpdateManager.isCompleteDownload(20, 20))
        assertFalse(UpdateManager.isCompleteDownload(19, 20))
        assertFalse(UpdateManager.isCompleteDownload(0, 0))
    }

    @Test
    fun `a downloaded APK is stale once this build has caught up`() {
        assertTrue(UpdateManager.isStaleDownload("BPTracker-2.13.0.apk", "2.13.0"))
        assertTrue(UpdateManager.isStaleDownload("BPTracker-2.9.0.apk", "2.13.0-debug"))
        assertFalse(UpdateManager.isStaleDownload("BPTracker-2.14.0.apk", "2.13.0"))
    }
}
