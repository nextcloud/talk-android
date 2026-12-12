/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2017 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.events

import android.webkit.SslErrorHandler
import com.nextcloud.talk.utils.ssl.TrustManager
import java.security.cert.X509Certificate

class CertificateEvent(
    val x509Certificate: X509Certificate,
    val host: String,
    val trustManager: TrustManager,
    val sslErrorHandler: SslErrorHandler?
)
