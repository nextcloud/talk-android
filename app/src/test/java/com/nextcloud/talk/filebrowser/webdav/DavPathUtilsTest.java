/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.filebrowser.webdav;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DavPathUtilsTest {
    @Test
    public void relativePathIgnoresEncodingOfUserId() {
        String href = "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/Projects/";

        assertEquals("/Projects/", DavPathUtils.relativePath(href));
    }

    @Test
    public void relativePathSupportsServerSubpathAndEncodedResourceNames() {
        String href = "https://cloud.example.com/nextcloud/remote.php/dav/files/Jane%20Doe/My%20Folder/report.pdf";

        assertEquals("/My%20Folder/report.pdf", DavPathUtils.relativePath(href));
    }

    @Test
    public void relativePathAtUserRootIsASlash() {
        String href = "https://cloud.example.com/remote.php/dav/files/Jane%20Doe/";

        assertEquals("/", DavPathUtils.relativePath(href));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsHrefWithoutFilesPath() {
        DavPathUtils.relativePath("https://cloud.example.com/remote.php/dav/other/Jane%20Doe/");
    }
}
