/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.utils.message

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Color
import android.text.Spanned
import io.noties.markwon.core.spans.LinkSpan
import io.noties.markwon.core.spans.StrongEmphasisSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HtmlAsTextPluginTest {

    // App resources are not available in unit tests, so color lookups return a fixed color.
    private val context: Context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        private val base = baseContext.resources

        @Suppress("DEPRECATION")
        private val fixedColorResources = object : Resources(base.assets, base.displayMetrics, base.configuration) {
            override fun getColor(id: Int, theme: Theme?): Int = Color.WHITE
        }

        override fun getResources(): Resources = fixedColorResources
    }

    private fun render(markdown: String): Spanned = MessageUtils.buildMarkwon(context, Color.BLACK).toMarkdown(markdown)

    @Test
    fun `placeholders in angle brackets are kept`() {
        val path = "<datadirectory>/appdata_<instanceid>/mail/"

        assertEquals(path, render(path).toString())
    }

    @Test
    fun `lines starting with an html block tag are kept`() {
        val markdown = "<div>\nsome text\n</div>\n\nmore text"

        assertEquals(markdown, render(markdown).toString())
    }

    @Test
    fun `markdown between tags is still rendered`() {
        val rendered = render("<div>\n**bold**\n</div>")

        assertEquals("<div>\nbold\n</div>", rendered.toString())
        assertEquals(1, rendered.getSpans(0, rendered.length, StrongEmphasisSpan::class.java).size)
    }

    @Test
    fun `autolinks in angle brackets are still links`() {
        val rendered = render("<https://nextcloud.com>")

        assertEquals("https://nextcloud.com", rendered.toString())
        assertEquals(1, rendered.getSpans(0, rendered.length, LinkSpan::class.java).size)
    }
}
