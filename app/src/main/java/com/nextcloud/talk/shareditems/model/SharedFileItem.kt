/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.shareditems.model

data class SharedFileItem(
    override val id: String,
    override val name: String,
    override val actorId: String,
    override val actorName: String,
    override val dateTime: String,
    val fileSize: Long,
    val path: String,
    val link: String,
    val mimeType: String,
    val previewAvailable: Boolean = false,
    val previewLink: String,
    override val messageId: Long,
    val referenceId: String?,
    override val timestamp: Long,
    /** The size of an image or video in pixels, when the server knows it. */
    val width: Int? = null,
    val height: Int? = null
) : SharedItem
