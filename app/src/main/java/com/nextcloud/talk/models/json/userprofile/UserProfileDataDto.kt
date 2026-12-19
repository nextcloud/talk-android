/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2017 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.userprofile

import android.os.Parcelable
import com.nextcloud.talk.profile.ProfileActivity
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class UserProfileDataDto(
    @SerialName("display-name")
    var displayName: String? = null,
    @SerialName("displaynameScope")
    var displayNameScope: Scope? = null,

    @SerialName("displayname")
    var displayNameAlt: String? = null,

    @SerialName("id")
    var userId: String? = null,

    var phone: String? = null,
    var phoneScope: Scope? = null,

    var email: String? = null,
    var emailScope: Scope? = null,

    var address: String? = null,
    var addressScope: Scope? = null,

    var twitter: String? = null,
    var twitterScope: Scope? = null,

    var website: String? = null,
    var websiteScope: Scope? = null,

    var biography: String? = null,
    var biographyScope: Scope? = null,

    var fediverse: String? = null,
    var fediverseScope: Scope? = null,

    var headline: String? = null,
    var headlineScope: Scope? = null,

    var organisation: String? = null,
    var organisationScope: Scope? = null,

    @SerialName("profile_enabled")
    var profileEnabled: String? = null,
    @SerialName("profile_enabledScope")
    var profileEnabledScope: Scope? = null,

    var pronouns: String? = null,
    var pronounsScope: Scope? = null,

    var role: String? = null,
    var roleScope: Scope? = null,

    var bluesky: String? = null,
    var blueskyScope: Scope? = null
) : Parcelable {
    fun getValueByField(field: ProfileActivity.Field?): String? =
        when (field) {
            ProfileActivity.Field.EMAIL -> email
            ProfileActivity.Field.DISPLAYNAME -> displayName
            ProfileActivity.Field.PHONE -> phone
            ProfileActivity.Field.ADDRESS -> address
            ProfileActivity.Field.WEBSITE -> website
            ProfileActivity.Field.TWITTER -> twitter
            ProfileActivity.Field.BIOGRAPHY -> biography
            ProfileActivity.Field.FEDIVERSE -> fediverse
            ProfileActivity.Field.HEADLINE -> headline
            ProfileActivity.Field.ORGANISATION -> organisation
            ProfileActivity.Field.PROFILE_ENABLED -> profileEnabled
            ProfileActivity.Field.PRONOUNS -> pronouns
            ProfileActivity.Field.ROLE -> role
            ProfileActivity.Field.BLUESKY -> bluesky
            else -> ""
        }

    fun getScopeByField(field: ProfileActivity.Field?): Scope? =
        when (field) {
            ProfileActivity.Field.EMAIL -> emailScope
            ProfileActivity.Field.DISPLAYNAME -> displayNameScope
            ProfileActivity.Field.PHONE -> phoneScope
            ProfileActivity.Field.ADDRESS -> addressScope
            ProfileActivity.Field.WEBSITE -> websiteScope
            ProfileActivity.Field.TWITTER -> twitterScope
            ProfileActivity.Field.BIOGRAPHY -> biographyScope
            ProfileActivity.Field.FEDIVERSE -> fediverseScope
            ProfileActivity.Field.HEADLINE -> headlineScope
            ProfileActivity.Field.ORGANISATION -> organisationScope
            ProfileActivity.Field.PROFILE_ENABLED -> profileEnabledScope
            ProfileActivity.Field.PRONOUNS -> pronounsScope
            ProfileActivity.Field.ROLE -> roleScope
            ProfileActivity.Field.BLUESKY -> blueskyScope
            else -> null
        }
}
