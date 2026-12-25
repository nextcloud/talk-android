/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ValidLinkRegexTest {

    private fun firstLink(text: String): String? = validLinkRegex.find(text)?.value

    @Test
    fun `link without port is matched completely`() {
        assertEquals(
            "https://example.com/index.php/f/12345",
            firstLink("see https://example.com/index.php/f/12345 please")
        )
    }

    @Test
    fun `link with non-standard port keeps the port`() {
        assertEquals(
            "https://example.com:4446/index.php/f/12345",
            firstLink("see https://example.com:4446/index.php/f/12345 please")
        )
    }

    @Test
    fun `link with port and without path keeps the port`() {
        assertEquals("http://cloud.example.com:8080", firstLink("http://cloud.example.com:8080 is up"))
    }

    @Test
    fun `link with umlaut domain is matched completely`() {
        assertEquals("https://müller.example/öffnen", firstLink("see https://müller.example/öffnen please"))
    }

    @Test
    fun `link with non-latin domain is matched completely`() {
        assertEquals("https://пример.рф/путь", firstLink("see https://пример.рф/путь please"))
    }

    @Test
    fun `link with umlauts in path and query is matched completely`() {
        assertEquals(
            "https://de.wikipedia.org/wiki/Größe?q=äöü&x=1#Übersicht",
            firstLink("see https://de.wikipedia.org/wiki/Größe?q=äöü&x=1#Übersicht please")
        )
    }

    @Test
    fun `link with parentheses in path keeps them`() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Bracket_(disambiguation)",
            firstLink("see https://en.wikipedia.org/wiki/Bracket_(disambiguation) please")
        )
    }

    @Test
    fun `link inside parentheses does not include the closing parenthesis`() {
        assertEquals("https://example.com/page", firstLink("(see https://example.com/page)"))
    }

    @Test
    fun `link with query directly after domain keeps the query`() {
        assertEquals("https://example.com?q=ü", firstLink("see https://example.com?q=ü please"))
    }
}
