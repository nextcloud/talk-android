/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.call

import android.media.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.webrtc.audio.JavaAudioDeviceModule

class LocalSpeakingDetectorTest {

    private var now = 0L
    private val changes = mutableListOf<Boolean>()
    private lateinit var detector: LocalSpeakingDetector

    @Before
    fun setUp() {
        now = 0L
        changes.clear()
        detector = LocalSpeakingDetector(rmsThreshold = THRESHOLD, holdTimeMs = HOLD_TIME_MS, clock = { now })
        detector.onSpeakingChanged = { changes.add(it) }
    }

    @Test
    fun `rms of constant samples is their amplitude`() {
        assertEquals(1000.0, LocalSpeakingDetector.rms(pcm(1000)), DELTA)
        assertEquals(1000.0, LocalSpeakingDetector.rms(pcm(-1000)), DELTA)
        assertEquals(0.0, LocalSpeakingDetector.rms(ByteArray(0)), DELTA)
    }

    @Test
    fun `silence is not reported as speaking`() {
        feed(QUIET)
        now += CHUNK_MS
        feed(QUIET)

        assertEquals(emptyList<Boolean>(), changes)
    }

    @Test
    fun `speaking is reported once and stops after the hold time`() {
        feed(LOUD)
        now += CHUNK_MS
        feed(LOUD)
        assertEquals(listOf(true), changes)

        now += HOLD_TIME_MS
        feed(QUIET)
        assertEquals(listOf(true), changes)

        now += CHUNK_MS
        feed(QUIET)
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun `short pauses keep the speaking state`() {
        feed(LOUD)
        now += HOLD_TIME_MS / 2
        feed(QUIET)
        now += HOLD_TIME_MS / 2
        feed(LOUD)
        now += HOLD_TIME_MS
        feed(QUIET)

        assertEquals(listOf(true), changes)
    }

    @Test
    fun `reset stops speaking`() {
        feed(LOUD)
        detector.reset()
        detector.reset()

        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun `samples in other formats are ignored`() {
        detector.onWebRtcAudioRecordSamplesReady(
            JavaAudioDeviceModule.AudioSamples(AudioFormat.ENCODING_PCM_FLOAT, 1, SAMPLE_RATE, pcm(LOUD))
        )

        assertEquals(emptyList<Boolean>(), changes)
    }

    private fun feed(amplitude: Int) {
        detector.onWebRtcAudioRecordSamplesReady(
            JavaAudioDeviceModule.AudioSamples(AudioFormat.ENCODING_PCM_16BIT, 1, SAMPLE_RATE, pcm(amplitude))
        )
    }

    private fun pcm(amplitude: Int): ByteArray {
        val data = ByteArray(SAMPLES_PER_CHUNK * 2)
        for (i in 0 until SAMPLES_PER_CHUNK) {
            data[i * 2] = (amplitude and 0xFF).toByte()
            data[i * 2 + 1] = (amplitude shr 8).toByte()
        }
        return data
    }

    companion object {
        private const val THRESHOLD = 500.0
        private const val HOLD_TIME_MS = 1000L
        private const val CHUNK_MS = 10L
        private const val SAMPLE_RATE = 48000
        private const val SAMPLES_PER_CHUNK = 480
        private const val LOUD = 3000
        private const val QUIET = 50
        private const val DELTA = 0.001
    }
}
