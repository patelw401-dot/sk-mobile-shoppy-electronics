package com.example.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateSecurityTest {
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
