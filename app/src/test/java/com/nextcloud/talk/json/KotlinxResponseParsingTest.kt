/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.json

import com.nextcloud.talk.models.json.autocomplete.AutocompleteOverall
import com.nextcloud.talk.models.json.chatpostattachment.ChatPostAttachmentOverall
import com.nextcloud.talk.models.json.chatpostattachment.PostConversationAttachmentRequestDto
import com.nextcloud.talk.models.json.chatprobeattachmentfolder.ChatProbeAttachmentFolderOverall
import com.nextcloud.talk.models.json.chatprobeattachmentfolder.ProbeConversationAttachmentRequestDto
import com.nextcloud.talk.models.json.conversations.ConversationPresetsOverall
import com.nextcloud.talk.models.json.hovercard.HoverCardActionDto
import com.nextcloud.talk.models.json.hovercard.HoverCardOverall
import com.nextcloud.talk.models.json.invitation.InvitationOverall
import com.nextcloud.talk.models.json.mention.MentionOverall
import com.nextcloud.talk.models.json.opengraph.OpenGraphOverall
import com.nextcloud.talk.models.json.participants.TalkBanOverall
import com.nextcloud.talk.models.json.passwordResult.PasswordResultOverall
import com.nextcloud.talk.models.json.profile.ProfileOverall
import com.nextcloud.talk.models.json.push.PushRegistrationOverall
import com.nextcloud.talk.models.json.push.VapidOverall
import com.nextcloud.talk.models.json.reminder.ReminderOverall
import com.nextcloud.talk.models.json.search.ContactsByNumberOverall
import com.nextcloud.talk.models.json.status.StatusOverall
import com.nextcloud.talk.models.json.status.predefined.PredefinedStatusOverall
import com.nextcloud.talk.models.json.testNotification.TestNotificationOverall
import com.nextcloud.talk.models.json.unifiedsearch.UnifiedSearchOverall
import com.nextcloud.talk.models.json.upcomingEvents.UpcomingEventsOverall
import com.nextcloud.talk.models.json.userAbsence.UserAbsenceOverall
import com.nextcloud.talk.models.json.userprofile.Scope
import com.nextcloud.talk.models.json.userprofile.UserProfileFieldsOverall
import com.nextcloud.talk.models.json.userprofile.UserProfileOverall
import com.nextcloud.talk.models.json.wipe.WipeCheckResponseDto
import com.nextcloud.talk.translate.repositories.model.LanguageDto
import com.nextcloud.talk.translate.repositories.model.LanguagesOverall
import com.nextcloud.talk.translate.repositories.model.TranslationsOverall
import com.nextcloud.talk.utils.serialization.KotlinxSerializationConverterFactory
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.RequestBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Converter
import retrofit2.Retrofit
import java.io.IOException

@Suppress("TooManyFunctions")
class KotlinxResponseParsingTest {

    private val factory = KotlinxSerializationConverterFactory.create()

    // See ConversationTagsParsingTest: a throwing call factory keeps Retrofit from initialising OkHttp's
    // Android platform, which would break later MockWebServer tests in the same JVM.
    private val retrofit = Retrofit.Builder()
        .callFactory { throw UnsupportedOperationException("No calls in converter tests") }
        .baseUrl("https://nextcloud.com")
        .addConverterFactory(factory)
        .build()

    private inline fun <reified T> parse(json: String): T {
        val converter = factory.responseBodyConverter(T::class.java, emptyArray(), retrofit)
        assertNotNull("${T::class.java.simpleName} is not handled by kotlinx serialization", converter)
        return converter!!.convert(json.trimIndent().toResponseBody()) as T
    }

    @Test
    fun parsesTranslation() {
        val overall = parse<TranslationsOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"text":"Hallo","from":"en"}}}"""
        )

        assertEquals("Hallo", overall.ocs!!.data!!.text)
        assertEquals("en", overall.ocs!!.data!!.fromLanguage)
    }

    @Test
    fun parsesLanguages() {
        val overall = parse<LanguagesOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"languageDetection":true,"languages":[
              {"from":"en","fromLabel":"English","to":"de","toLabel":"German","extra":1}
            ]}}}
            """
        )

        assertEquals(true, overall.ocs!!.data!!.languageDetection)
        assertEquals(listOf(LanguageDto("en", "English", "de", "German")), overall.ocs!!.data!!.languages)
    }

    @Test
    fun parsesTestNotification() {
        val overall = parse<TestNotificationOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"message":"sent"}}}"""
        )

        assertEquals("sent", overall.ocs!!.data!!.message)
    }

    @Test
    fun parsesPasswordResult() {
        val overall = parse<PasswordResultOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"passed":false,"reason":"too short"}}}"""
        )

        assertEquals(false, overall.ocs!!.data!!.passed)
        assertEquals("too short", overall.ocs!!.data!!.reason)
        assertNull(overall.ocs!!.data!!.password)
    }

    @Test
    fun parsesInvitations() {
        val overall = parse<InvitationOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":3,"state":0,"localCloudId":"alice@local","localToken":"abc","remoteAttendeeId":7,
               "remoteServerUrl":"https://remote","remoteToken":"xyz","roomName":"Room","userId":"alice",
               "inviterCloudId":"bob@remote","inviterDisplayName":"Bob"}
            ]}}
            """
        )

        val invitation = overall.ocs!!.data!!.single()
        assertEquals(3, invitation.id)
        assertEquals(7, invitation.remoteAttendeeId)
        assertEquals("Room", invitation.roomName)
        assertEquals("Bob", invitation.inviterDisplayName)
    }

    @Test
    fun parsesHoverCard() {
        val overall = parse<HoverCardOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"userId":"alice","displayName":"Alice",
              "actions":[{"title":"Talk to Alice","icon":"https://icon","hyperlink":"https://link","appId":"spreed"}]}}}
            """
        )

        assertEquals("Alice", overall.ocs!!.data!!.displayName)
        assertEquals(
            listOf(HoverCardActionDto("Talk to Alice", "https://icon", "https://link", "spreed")),
            overall.ocs!!.data!!.actions
        )
    }

    @Test
    fun parsesProfile() {
        val overall = parse<ProfileOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"userId":"alice","address":"Berlin",
              "biography":"Hello","displayname":"Alice","headline":null,"organisation":"Nextcloud",
              "pronouns":"she/her","role":"Developer","isUserAvatarVisible":true,"timezone":"Europe/Berlin",
              "timezoneOffset":3600,"actions":[{"id":"spreed","icon":"https://icon","title":"Talk","target":"https://t"}]}}}
            """
        )

        val profile = overall.ocs!!.data!!
        assertEquals("Hello", profile.biography)
        assertEquals("Alice", profile.displayName)
        assertEquals("Nextcloud", profile.company)
        assertNull(profile.headline)
        assertEquals(3600, profile.timezoneOffset)
        assertEquals("spreed", profile.actions!!.single().id)
    }

    @Test
    fun parsesWipeCheck() {
        assertTrue(parse<WipeCheckResponseDto>("""{"wipe":true}""").wipe)
        assertFalse(parse<WipeCheckResponseDto>("""{}""").wipe)
    }

    @Test
    fun parsesReminder() {
        val overall = parse<ReminderOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":201},
              "data":{"userId":"alice","token":"abc","messageId":42,"timestamp":1700000000}}}
            """
        )

        assertEquals("abc", overall.ocs!!.data!!.token)
        assertEquals(42, overall.ocs!!.data!!.messageId)
        assertEquals(1700000000, overall.ocs!!.data!!.timestamp)
    }

    @Test
    fun parsesUserAbsence() {
        val overall = parse<UserAbsenceOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"id":"5","userId":"alice","startDate":1700000000,
              "endDate":1700086400,"shortMessage":"Vacation","message":"Back soon","replacementUserId":null}}}
            """
        )

        val absence = overall.ocs!!.data!!
        assertEquals("Vacation", absence.shortMessage)
        assertEquals(1700086400, absence.endDate)
        assertNull(absence.replacementUserId)
        assertNull(absence.replacementUserDisplayName)
    }

    @Test
    fun parsesUpcomingEvents() {
        val overall = parse<UpcomingEventsOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"events":[
              {"uri":"event.ics","recurrenceId":null,"calendarUri":"personal","start":1700000000,
               "summary":"Standup","location":null,"calendarAppUrl":"https://cal"}
            ]}}}
            """
        )

        val event = overall.ocs!!.data!!.events!!.single()
        assertEquals("event.ics", event.uri)
        assertEquals(1700000000L, event.start)
        assertNull(event.recurrenceId)
        assertEquals("Standup", event.summary)
    }

    @Test
    fun parsesPredefinedStatusesWithNumericAndKeywordClearAt() {
        val overall = parse<PredefinedStatusOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":"meeting","icon":"📅","message":"In a meeting","clearAt":{"type":"period","time":3600}},
              {"id":"sick","icon":"🤒","message":"Out sick","clearAt":{"type":"end-of","time":"day"}},
              {"id":"vacationing","icon":"🌴","message":"Vacationing","clearAt":null}
            ]}}
            """
        )

        val statuses = overall.ocs!!.data!!
        assertEquals("3600", statuses[0].clearAt!!.time)
        assertEquals("day", statuses[1].clearAt!!.time)
        assertNull(statuses[2].clearAt)
    }

    @Test
    fun parsesMentionsWithNumericId() {
        val overall = parse<MentionOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":123,"mentionId":123,"label":"Bob","source":"users","status":"online"},
              {"id":"all","mentionId":"all","label":"Room","source":"calls","details":"5 participants"}
            ]}}
            """
        )

        val mentions = overall.ocs!!.data!!
        assertEquals("123", mentions[0].id)
        assertEquals("123", mentions[0].mentionId)
        assertNull(mentions[0].roomToken)
        assertEquals("5 participants", mentions[1].details)
    }

    @Test
    fun parsesBansWithNumericId() {
        val overall = parse<TalkBanOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":7,"moderatorActorType":"users","moderatorActorId":"admin","moderatorDisplayName":"Admin",
               "bannedActorType":"guests","bannedActorId":"abc","bannedDisplayName":"Guest","bannedTime":1700000000,
               "internalNote":"spam"}
            ]}}
            """
        )

        val ban = overall.ocs!!.data!!.single()
        assertEquals("7", ban.id)
        assertEquals(1700000000, ban.bannedTime)
        assertEquals("spam", ban.internalNote)
    }

    @Test
    fun parsesPushModels() {
        val vapid = parse<VapidOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"vapid":"BKey"}}}"""
        )
        val registration = parse<PushRegistrationOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":201},
              "data":{"publicKey":"pk","deviceIdentifier":"dev","signature":"sig"}}}
            """
        )

        assertEquals("BKey", vapid.ocs!!.data!!.vapid)
        assertEquals("dev", registration.ocs!!.data!!.deviceIdentifier)
        assertEquals("sig", registration.ocs!!.data!!.signature)
    }

    @Test
    fun parsesConversationPresetsWithEmptyParameters() {
        val overall = parse<ConversationPresetsOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"identifier":"webinar","name":"Webinar","description":"Large audience",
               "parameters":{"lobbyState":1,"listable":2}},
              {"identifier":"forced","name":"forced","description":"forced","parameters":[]}
            ]}}
            """
        )

        val presets = overall.ocs!!.data!!
        assertEquals("webinar", presets[0].identifier)
        assertEquals(hashMapOf("lobbyState" to 1, "listable" to 2), presets[0].parameters)
        assertEquals(hashMapOf<String, Int>(), presets[1].parameters)
    }

    @Test
    fun parsesUserProfile() {
        val overall = parse<UserProfileOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"id":"alice","display-name":"Alice",
              "displayname":"Alice A.","displaynameScope":"v2-federated","email":null,"emailScope":"v2-local",
              "phoneScope":"unknown","profile_enabled":"1","profile_enabledScope":"v2-published",
              "quota":{"used":1},"groups":["admin"]}}}
            """
        )

        val profile = overall.ocs!!.data!!
        assertEquals("alice", profile.userId)
        assertEquals("Alice", profile.displayName)
        assertEquals("Alice A.", profile.displayNameAlt)
        assertEquals(Scope.FEDERATED, profile.displayNameScope)
        assertNull(profile.email)
        assertEquals(Scope.LOCAL, profile.emailScope)
        assertEquals(Scope.PRIVATE, profile.phoneScope)
        assertEquals("1", profile.profileEnabled)
        assertEquals(Scope.PUBLISHED, profile.profileEnabledScope)
    }

    @Test
    fun parsesUserProfileFields() {
        val overall = parse<UserProfileFieldsOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":["displayname","email"]}}"""
        )

        assertEquals(listOf("displayname", "email"), overall.ocs!!.data)
    }

    private inline fun <reified T> encode(body: T): String {
        val converter = factory.requestBodyConverter(T::class.java, emptyArray(), emptyArray(), retrofit)
        assertNotNull("${T::class.java.simpleName} is not handled by kotlinx serialization", converter)
        @Suppress("UNCHECKED_CAST")
        val requestBody = (converter as Converter<T, RequestBody>).convert(body)!!
        return Buffer().also { requestBody.writeTo(it) }.readUtf8()
    }

    @Test
    fun parsesAutocomplete() {
        val overall = parse<AutocompleteOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":[
              {"id":"alice","label":"Alice","icon":"icon-user","source":"users","status":[],"subline":"",
               "shareWithDisplayNameUnique":"alice@example.com"},
              {"id":"admin","label":"Administrators","source":"groups"},
              {"id":12345,"label":12345,"source":"users","shareWithDisplayNameUnique":12345}
            ]}}
            """
        )

        val users = overall.ocs!!.data!!
        assertEquals("alice", users[0].id)
        assertEquals("alice@example.com", users[0].shareWithDisplayNameUnique)
        assertEquals("groups", users[1].source)
        assertNull(users[1].shareWithDisplayNameUnique)
        assertEquals("12345", users[2].id)
        assertEquals("12345", users[2].label)
        assertEquals("12345", users[2].shareWithDisplayNameUnique)
    }

    @Test
    fun parsesAttachmentFolderProbeWithAndWithoutRenames() {
        val renamed = parse<ChatProbeAttachmentFolderOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},
              "data":{"folder":"/Talk/Room","renames":[{"a.jpg":"a (1).jpg"},{"b.jpg":"b.jpg"},["0 (1)"]]}}}
            """
        )
        val notRenamed = parse<ChatProbeAttachmentFolderOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"folder":"/Talk/Room","renames":[]}}}"""
        )

        assertEquals("/Talk/Room", renamed.ocs!!.data!!.folder)
        assertEquals(
            listOf(mapOf("a.jpg" to "a (1).jpg"), mapOf("b.jpg" to "b.jpg"), mapOf("0" to "0 (1)")),
            renamed.ocs!!.data!!.renames
        )
        assertEquals(emptyList<Map<String, String>>(), notRenamed.ocs!!.data!!.renames)
    }

    @Test
    fun parsesPostedAttachment() {
        val overall = parse<ChatPostAttachmentOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":201},"data":{"renames":[{"uuid-a.jpg":"a (1).jpg"}]}}}"""
        )

        assertEquals(listOf(mapOf("uuid-a.jpg" to "a (1).jpg")), overall.ocs!!.data!!.renames)
    }

    @Test
    fun encodesAttachmentFolderProbeRequestWithAllowUpdate() {
        val json = encode(ProbeConversationAttachmentRequestDto().apply { fileNames = listOf("a.jpg") })

        assertEquals("""{"fileNames":["a.jpg"],"allowUpdate":false}""", json)
    }

    @Test
    fun encodesPostAttachmentRequestWithAllowUpdate() {
        val json = encode(
            PostConversationAttachmentRequestDto().apply {
                filePath = "/Talk/Room/a.jpg"
                referenceId = "ref"
            }
        )

        assertEquals("""{"filePath":"/Talk/Room/a.jpg","referenceId":"ref","allowUpdate":false}""", json)
    }

    @Test
    fun parsesOpenGraphReference() {
        val overall = parse<OpenGraphOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"references":{"https://nextcloud.com":{
              "richObjectType":"open-graph",
              "richObject":{"id":"https://nextcloud.com","name":"Nextcloud","description":null},
              "openGraphObject":{"id":"https://nextcloud.com","name":"Nextcloud","description":null,
                "thumb":"https://nextcloud.com/thumb.png","link":"https://nextcloud.com"},
              "accessible":true
            }}}}}
            """
        )

        val reference = overall.ocs!!.data!!.references!!["https://nextcloud.com"]!!
        assertTrue(reference.accessible)
        assertEquals("open-graph", reference.richObjectType)
        assertEquals("Nextcloud", reference.openGraphObject!!.name)
        assertEquals("https://nextcloud.com/thumb.png", reference.openGraphObject!!.thumb)
    }

    @Test
    fun parsesOpenGraphReferenceWithProviderSpecificRichObject() {
        val overall = parse<OpenGraphOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"references":{"https://cloud/f/42":{
              "richObjectType":"file","richObject":{"id":42,"name":"a.txt","description":{"format":"markdown"}},
              "openGraphObject":{"id":42,"name":"a.txt"},"accessible":true
            }}}}}
            """
        )

        assertEquals("42", overall.ocs!!.data!!.references!!["https://cloud/f/42"]!!.openGraphObject!!.id)
    }

    @Test
    fun parsesOpenGraphWithoutResolvedReference() {
        val unresolved = parse<OpenGraphOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"references":{"https://example.com":null}}}}"""
        )
        val none = parse<OpenGraphOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"references":[]}}}"""
        )

        assertTrue(unresolved.ocs!!.data!!.references!!.containsKey("https://example.com"))
        assertNull(unresolved.ocs!!.data!!.references!!["https://example.com"])
        assertTrue(none.ocs!!.data!!.references!!.isEmpty())
    }

    @Test
    fun parsesContactsByNumberWithAndWithoutMatches() {
        val matches = parse<ContactsByNumberOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"+49123":"cloud.example.com/alice"}}}"""
        )
        val noMatches = parse<ContactsByNumberOverall>(
            """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":[]}}"""
        )

        assertEquals(mapOf("+49123" to "cloud.example.com/alice"), matches.ocs!!.map)
        assertEquals(emptyMap<String, String>(), noMatches.ocs!!.map)
    }

    @Test
    fun parsesUnifiedSearch() {
        val overall = parse<UnifiedSearchOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"name":"Messages","isPaginated":true,
              "entries":[{"thumbnailUrl":"","title":"Alice","subline":"Hello","resourceUrl":"/call/abc#message_7",
                "icon":"","rounded":true,"attributes":{"conversation":"abc","messageId":7,"threadId":null}},
                {"title":"Bob","attributes":[]}],
              "cursor":7}}}
            """
        )

        val data = overall.ocs!!.data!!
        assertTrue(data.paginated!!)
        assertEquals(7, data.cursor)
        assertEquals(mapOf("conversation" to "abc", "messageId" to "7"), data.entries!![0].attributes)
        assertEquals(emptyMap<String, String>(), data.entries!![1].attributes)
    }

    @Test
    fun dropsNestedUnifiedSearchAttributes() {
        val overall = parse<UnifiedSearchOverall>(
            """
            {"ocs":{"data":{"entries":[{"title":"Alice",
              "attributes":{"conversation":"abc","nested":{"a":1},"list":[1]}}]}}}
            """
        )

        assertEquals(mapOf("conversation" to "abc"), overall.ocs!!.data!!.entries!![0].attributes)
    }

    @Test
    fun parsesStatusWithoutClearAt() {
        val overall = parse<StatusOverall>(
            """
            {"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"userId":"alice","message":null,
              "messageId":null,"messageIsPredefined":false,"icon":null,"clearAt":null,"status":"dnd",
              "statusIsUserDefined":true}}}
            """
        )

        val status = overall.ocs!!.data!!
        assertEquals("dnd", status.status)
        assertEquals(0L, status.clearAt)
        assertTrue(status.statusIsUserDefined)
        assertNull(status.message)
    }

    @Test
    fun reportsMismatchingResponseAsIOException() {
        val exception = assertThrows(IOException::class.java) {
            parse<MentionOverall>("""{"ocs":{"data":{"unexpected":"object"}}}""")
        }

        assertTrue(exception.message!!.contains("MentionOverall"))
    }
}
