/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.filebrowser.webdav;

final class DavPathUtils {
    static final String DAV_PATH = "/remote.php/dav/files/";

    private DavPathUtils() {
    }

    static String relativePath(String href) {
        int davPathStart = href.indexOf(DAV_PATH);
        if (davPathStart == -1) {
            throw new IllegalArgumentException("WebDAV href does not contain the files path");
        }

        int userIdStart = davPathStart + DAV_PATH.length();
        int relativePathStart = href.indexOf('/', userIdStart);
        if (relativePathStart == -1) {
            return "";
        }
        return href.substring(relativePathStart);
    }
}
