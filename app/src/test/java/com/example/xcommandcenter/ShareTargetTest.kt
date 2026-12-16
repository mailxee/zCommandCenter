package com.example.xcommandcenter

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app is offered in the share menu for a Word document or PDF (§2.96), and not for text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareTargetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun offered(type: String) = context.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, Uri.parse("content://x/1")), 0,
    ).any { it.activityInfo.name == MainActivity::class.java.name }

    @Test
    fun wordAndPdfAreTakenButNotText() {
        listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/pdf", "application/octet-stream")
            .forEach { assertTrue(it, offered(it)) }
        assertEquals(false, offered("text/plain"))
    }
}
