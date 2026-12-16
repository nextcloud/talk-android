/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.extensions

import android.content.Intent
import android.os.Parcelable
import androidx.core.content.IntentCompat

/*
 * IntentCompat only uses the typed getParcelable*Extra(String, Class) overloads from API 34 on. On API 33
 * they are broken in the framework (e.g. NPE in Parcel.readParcelableCreatorInternal while reading a
 * Parcelable ArrayList), so they must not be called directly there.
 */

inline fun <reified T : Parcelable> Intent.getParcelableExtraProvider(identifierParameter: String): T? =
    IntentCompat.getParcelableExtra(this, identifierParameter, T::class.java)

inline fun <reified T : Parcelable> Intent.getParcelableArrayListExtraProvider(
    identifierParameter: String
): java.util.ArrayList<T>? = IntentCompat.getParcelableArrayListExtra(this, identifierParameter, T::class.java)
