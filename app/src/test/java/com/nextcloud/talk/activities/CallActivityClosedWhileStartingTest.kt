/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.activities

import android.app.Application
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.capabilities.CapabilitiesOverall
import com.nextcloud.talk.services.CallUiState
import io.reactivex.android.plugins.RxAndroidPlugins
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.Schedulers
import io.reactivex.subjects.PublishSubject
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The capabilities are requested while the call starts. When they arrive after the call screen was closed, it must not
 * listen to the signaling messages anymore: nothing would remove its listeners from the signaling connection, which is
 * shared with the following calls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class CallActivityClosedWhileStartingTest {

    private val capabilities = PublishSubject.create<CapabilitiesOverall>()
    private val ncApi: NcApi = mock { on { getCapabilities(any(), any()) } doReturn capabilities }

    private lateinit var callActivity: CallActivity

    @Before
    fun setUp() {
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        RxAndroidPlugins.setInitMainThreadSchedulerHandler { Schedulers.trampoline() }
        RxAndroidPlugins.setMainThreadSchedulerHandler { Schedulers.trampoline() }

        // onCreate is not called, as it needs native WebRTC and the dependency injection of the app
        callActivity = spy(Robolectric.buildActivity(CallActivity::class.java).get())
        callActivity.ncApi = ncApi
        callActivity.conversationUser = User(id = 1L, userId = "user", baseUrl = BASE_URL)
        setField("lastUiState", CallUiState(baseUrl = BASE_URL, credentials = "credentials", roomToken = "token"))
    }

    @After
    fun tearDown() {
        RxJavaPlugins.reset()
        RxAndroidPlugins.reset()
    }

    @Test
    fun `capabilities arriving while the call screen is open set up the signaling`() {
        requestCapabilities()

        answerCapabilities()

        assertNotNull(getField("signalingMessageReceiver"))
    }

    @Test
    fun `capabilities arriving after the call screen was closed are ignored`() {
        requestCapabilities()
        doReturn(true).whenever(callActivity).isDestroyed

        answerCapabilities()

        assertNull(getField("signalingMessageReceiver"))
    }

    private fun requestCapabilities() {
        CallActivity::class.java.getDeclaredMethod("checkCapabilities")
            .apply { isAccessible = true }
            .invoke(callActivity)
    }

    private fun answerCapabilities() {
        // Joining the call, which follows the setup of the signaling, needs what onCreate would have set up
        runCatching { capabilities.onNext(CapabilitiesOverall()) }
    }

    private fun getField(name: String): Any? =
        CallActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(callActivity)

    private fun setField(name: String, value: Any?) =
        CallActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.set(callActivity, value)

    companion object {
        private const val BASE_URL = "https://cloud.example.com"
    }
}
