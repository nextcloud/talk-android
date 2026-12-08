/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.filebrowser.webdav

import com.nextcloud.talk.filebrowser.webdav.ReadFolderListingOperation.Companion.buildDavBaseUrl
import com.nextcloud.talk.filebrowser.webdav.ReadFolderListingOperation.Companion.buildDavUrl
import com.nextcloud.talk.filebrowser.webdav.ReadFolderListingOperation.Companion.getRelativePath
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadFolderListingOperationTest {

    private val baseUrl = buildDavBaseUrl("https://cloud.example.com", "Jane Doe")

    @Test
    fun `user id with space is encoded in base url`() {
        assertEquals("https://cloud.example.com/remote.php/dav/files/Jane%20Doe", baseUrl.toString())
    }

    @Test
    fun `base url with sub directory and trailing slash`() {
        assertEquals(
            "https://example.com/nextcloud/remote.php/dav/files/jane",
            buildDavBaseUrl("https://example.com/nextcloud/", "jane").toString()
        )
    }

    @Test
    fun `dav urls are built from decoded paths`() {
        assertEquals("https://cloud.example.com/remote.php/dav/files/Jane%20Doe/", buildDavUrl(baseUrl, "/").toString())
        assertEquals(
            "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/Projects/",
            buildDavUrl(baseUrl, "/Projects/").toString()
        )
        assertEquals(
            "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/My%20Folder/a%23b%3F/",
            buildDavUrl(baseUrl, "/My Folder/a#b?/").toString()
        )
    }

    @Test
    fun `relative path is extracted from encoded href when user id contains a space`() {
        val href = "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/Projects/".toHttpUrl()
        assertEquals("/Projects/", getRelativePath(baseUrl, href))
    }

    @Test
    fun `relative path is decoded`() {
        val href = "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/My%20Folder/100%25%20done.txt".toHttpUrl()
        assertEquals("/My Folder/100% done.txt", getRelativePath(baseUrl, href))
    }

    @Test
    fun `server encoding of the user id differing from client encoding is handled`() {
        val base = buildDavBaseUrl("https://cloud.example.com", "jane@example.com")
        val href = "https://cloud.example.com/remote.php/dav/files/jane%40example.com/Docs/".toHttpUrl()
        assertEquals("/Docs/", getRelativePath(base, href))
    }

    @Test
    fun `root href resolves to slash`() {
        val href = "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/".toHttpUrl()
        assertEquals("/", getRelativePath(baseUrl, href))
    }

    @Test
    fun `href outside of the user root returns null`() {
        val href = "https://cloud.example.com/remote.php/dav/files/John/Projects/".toHttpUrl()
        assertNull(getRelativePath(baseUrl, href))
    }
}
