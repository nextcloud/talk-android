/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.webrtc

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import com.nextcloud.talk.webrtc.WebRtcAudioManager.AudioDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Startup audio-routing behavior of [WebRtcAudioManager] for direct default selection and
 * initial Telecom external-route ownership.
 */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class WebRtcAudioManagerStartupTest {

    @Test
    fun `start with SPEAKER_PHONE default routes directly to speaker without switching to earpiece first`() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
        val systemAudioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val reportedDevices = mutableListOf<AudioDevice>()

        val manager = WebRtcAudioManager.create(app, false, null)
        manager.start(
            { selected, _ -> reportedDevices.add(selected) },
            AudioDevice.SPEAKER_PHONE,
            null,
            AudioDevice.NONE,
            emptySet()
        )

        assertEquals(AudioDevice.SPEAKER_PHONE, manager.currentAudioDevice)
        assertEquals(listOf(AudioDevice.SPEAKER_PHONE), reportedDevices)
        assertTrue(systemAudioManager.isSpeakerphoneOn)

        manager.stop()
    }

    @Test
    fun `start with external route skips internal routing and marks external route ready immediately`() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
        val systemAudioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        systemAudioManager.isSpeakerphoneOn = false
        val requestedExternalDevices = mutableListOf<AudioDevice>()
        val reportedDevices = mutableListOf<AudioDevice>()

        val manager = WebRtcAudioManager.create(app, false, null)
        manager.start(
            { selected, _ -> reportedDevices.add(selected) },
            AudioDevice.SPEAKER_PHONE,
            { device -> requestedExternalDevices.add(device) },
            AudioDevice.SPEAKER_PHONE,
            setOf(AudioDevice.EARPIECE, AudioDevice.SPEAKER_PHONE)
        )

        assertEquals(AudioDevice.SPEAKER_PHONE, manager.currentAudioDevice)
        assertEquals(AudioDevice.SPEAKER_PHONE, manager.audioDeviceForUi)
        assertEquals(setOf(AudioDevice.EARPIECE, AudioDevice.SPEAKER_PHONE), manager.audioDevices)
        assertTrue(manager.isAudioRouteReady)
        assertEquals(listOf(AudioDevice.SPEAKER_PHONE), reportedDevices)
        assertTrue(requestedExternalDevices.isEmpty())
        assertFalse(systemAudioManager.isSpeakerphoneOn)

        manager.stop()
    }
}
