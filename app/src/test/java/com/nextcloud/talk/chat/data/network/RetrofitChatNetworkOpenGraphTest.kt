/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.chat.data.network

import com.nextcloud.talk.api.NcApiCoroutines
import com.nextcloud.talk.models.json.opengraph.OpenGraphOCS
import com.nextcloud.talk.models.json.opengraph.OpenGraphOverall
import com.nextcloud.talk.models.json.opengraph.OpenGraphResponseDto
import com.nextcloud.talk.models.json.opengraph.ReferenceDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class RetrofitChatNetworkOpenGraphTest {

    private val api = mock<NcApiCoroutines>()
    private val network = RetrofitChatNetwork(api)

    private suspend fun respondWith(references: HashMap<String, ReferenceDto?>?) {
        whenever(api.getOpenGraph(any(), any(), any()))
            .thenReturn(OpenGraphOverall(OpenGraphOCS(data = OpenGraphResponseDto(references))))
    }

    @Test
    fun returnsTheResolvedReference() =
        runTest {
            val reference = ReferenceDto(richObjectType = "open-graph", accessible = true)
            respondWith(hashMapOf("https://nextcloud.com" to reference))

            assertSame(reference, network.getOpenGraph("credentials", "https://cloud", "https://nextcloud.com"))
        }

    @Test
    fun returnsTheReferenceOfTheRequestedLink() =
        runTest {
            val requested = ReferenceDto(richObjectType = "open-graph", accessible = true)
            val other = ReferenceDto(richObjectType = "open-graph", accessible = false)
            respondWith(hashMapOf("https://other.com" to other, "https://nextcloud.com" to requested))

            assertSame(requested, network.getOpenGraph("credentials", "https://cloud", "https://nextcloud.com"))
        }

    @Test
    fun returnsNullWhenNoReferenceWasResolved() =
        runTest {
            respondWith(HashMap())

            assertNull(network.getOpenGraph("credentials", "https://cloud", "https://nextcloud.com"))
        }
}
