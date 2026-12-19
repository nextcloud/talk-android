/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.utils

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.conversationlist.ShareActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InternalEntryPointTest {

    // the activity-aliases declared in the manifest

    @Test
    fun nameOfConversationsListActivity() {
        assertEquals(
            "com.nextcloud.talk.conversationlist.InternalConversationsListActivity",
            InternalEntryPoint.nameOf(ConversationsListActivity::class.java)
        )
    }

    @Test
    fun forwardIntentCanBeStartedWithHtmlTextButNoPlainText() {
        val shared = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_HTML_TEXT, "<b>x</b>")

        val forward = InternalEntryPoint.createForwardIntent(
            ApplicationProvider.getApplicationContext(),
            shared,
            ShareActivity::class.java
        )

        assertFalse(forward.hasExtra(Intent.EXTRA_HTML_TEXT))
        // what the system does with the intent when it is started, which throws for an HTML text without a plain one
        Intent::class.java.getMethod("migrateExtraStreamToClipData", Context::class.java)
            .invoke(forward, ApplicationProvider.getApplicationContext())
    }

    @Test
    fun forwardIntentKeepsPlainText() {
        val shared = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "x")
            .putExtra(Intent.EXTRA_HTML_TEXT, "<b>x</b>")

        val forward = InternalEntryPoint.createForwardIntent(
            ApplicationProvider.getApplicationContext(),
            shared,
            ShareActivity::class.java
        )

        assertEquals("x", forward.getStringExtra(Intent.EXTRA_TEXT))
    }
}
