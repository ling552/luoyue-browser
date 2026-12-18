package com.seleneling.browser

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BrowserRoleCandidateTest {
    @Suppress("DEPRECATION")
    private fun matches(intent: Intent): List<String> = RuntimeEnvironment.getApplication()
        .packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .mapNotNull { it.activityInfo?.let { info -> "${info.packageName}/${info.name}" } }

    @Test fun mainActivityMatchesUnrestrictedHttpAndHttpsBrowserRoleIntents() {
        val context = RuntimeEnvironment.getApplication()
        val genericIntents = listOf("http", "https").map { scheme ->
            Intent(Intent.ACTION_VIEW, Uri.fromParts(scheme, "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val ordinaryIntents = listOf("http", "https").map { scheme ->
            Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://role-candidate.example/path?q=1"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val expectedActivity = "${context.packageName}/com.seleneling.browser.MainActivity"
        genericIntents.forEach { intent ->
            val candidates = matches(intent)
            assertTrue("MainActivity must handle generic ${intent.data?.scheme}: URI: $candidates", expectedActivity in candidates)
        }
        ordinaryIntents.forEach { intent ->
            assertTrue("MainActivity must handle ordinary ${intent.data?.scheme}: URI", expectedActivity in matches(intent))
        }
    }
}
