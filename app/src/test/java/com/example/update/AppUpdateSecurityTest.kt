package com.example.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateSecurityTest {
    @Test fun downloadProgressIsBoundedAndSupportsUnknownLength() {
        assertEquals(0.0f, UpdateDownloadProgress(0, 100).fraction!!, 0.001f)
        assertEquals(0.5f, UpdateDownloadProgress(50, 100).fraction!!, 0.001f)
        assertEquals(1.0f, UpdateDownloadProgress(200, 100).fraction!!, 0.001f)
        assertNull(UpdateDownloadProgress(50, null).fraction)
        assertNull(UpdateDownloadProgress(0, 0).fraction)
        assertTrue(UpdateDownloadProgress(100, 100, verifying = true).verifying)
    }

    @Test fun exactReleaseChannels() {
        val root = "https://github.com/patelw401-dot/sk-mobile-shoppy-electronics/releases/download/"
        val staging = root + "staging-20/staging.apk"
        val production = root + "v1.0.20/sk-mobile-release.apk"
        assertTrue(AppUpdateChecker.trustedApkUrl(true, 20, staging))
        assertTrue(AppUpdateChecker.trustedApkUrl(false, 20, production))
        assertFalse(AppUpdateChecker.trustedApkUrl(false, 20, staging))
        assertFalse(AppUpdateChecker.trustedApkUrl(true, 20, production))
        assertFalse(AppUpdateChecker.trustedApkUrl(true, 21, staging))
        assertFalse(AppUpdateChecker.trustedApkUrl(false, 21, production))
        assertFalse(AppUpdateChecker.trustedApkUrl(true, 20, staging + "?extra=1"))
        assertFalse(AppUpdateChecker.trustedApkUrl(false, 20, production.replace("github.com", "github.com.example.org")))
        assertFalse(AppUpdateChecker.trustedApkUrl(true, 20, staging.replace("https:", "http:")))
        assertFalse(AppUpdateChecker.trustedApkUrl(false, 0, root + "v1.0.0/sk-mobile-release.apk"))
    }
}