package com.robcloud.bloodpressure.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundInstallTest {
    private fun decide(allowed: Boolean = true, inUse: Boolean = false, downloaded: Boolean = false, metered: Boolean = false) =
        backgroundInstall(allowed, inUse, downloaded, metered)

    @Test
    fun `goes ahead when the app is closed and on Wi-Fi`() = assertEquals(BackgroundInstall.GO, decide())

    @Test
    fun `waits while the app is in use`() = assertEquals(BackgroundInstall.WAIT, decide(inUse = true, downloaded = true))

    @Test
    fun `respects the setting`() = assertEquals(BackgroundInstall.SKIP, decide(allowed = false, downloaded = true))

    @Test
    fun `mobile data only installs what is already here`() {
        assertEquals(BackgroundInstall.SKIP, decide(metered = true))
        assertEquals(BackgroundInstall.SKIP, decide(metered = true, inUse = true))
        assertEquals(BackgroundInstall.GO, decide(metered = true, downloaded = true))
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
