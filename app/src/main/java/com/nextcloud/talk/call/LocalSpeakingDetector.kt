/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.call

import android.media.AudioFormat
import android.os.SystemClock
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.math.sqrt

/**
 * Detects whether the local participant is speaking from the samples that WebRTC itself captures.
 *
 * Opening a second AudioRecord next to the one of WebRTC makes the WebRTC capture fail to start on some devices, so
 * the speaking state has to be derived from the WebRTC capture instead. The samples are delivered whether the local
 * audio track is enabled or not, so speaking while muted is detected too.
 *
 * Speaking starts as soon as a loud enough chunk is captured, and stops once no loud enough chunk was captured for
 * [holdTimeMs], so short pauses between words do not toggle the state.
 *
 * The listener is called on the WebRTC audio capture thread, and only when the state changes.
 */
class LocalSpeakingDetector(
    private val rmsThreshold: Double = DEFAULT_RMS_THRESHOLD,
    private val holdTimeMs: Long = DEFAULT_HOLD_TIME_MS,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) : JavaAudioDeviceModule.SamplesReadyCallback {

    @Volatile
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    private var isSpeaking = false
    private var lastLoudChunkTime = 0L

    override fun onWebRtcAudioRecordSamplesReady(samples: JavaAudioDeviceModule.AudioSamples) {
        if (samples.audioFormat != AudioFormat.ENCODING_PCM_16BIT) {
            return
        }

        val now = clock()
        if (rms(samples.data) > rmsThreshold) {
            lastLoudChunkTime = now
            setSpeaking(true)
        } else if (isSpeaking && now - lastLoudChunkTime > holdTimeMs) {
            setSpeaking(false)
        }
    }

    /**
     * Forgets the current state, for example when the capture stopped, so that the next detected speech is reported
     * again.
     */
    fun reset() {
        setSpeaking(false)
    }

    private fun setSpeaking(speaking: Boolean) {
        if (isSpeaking == speaking) {
            return
        }
        isSpeaking = speaking
        onSpeakingChanged?.invoke(speaking)
    }

    companion object {
        // About -40 dBFS for 16 bit samples
        const val DEFAULT_RMS_THRESHOLD = 330.0
        const val DEFAULT_HOLD_TIME_MS = 1000L

        private const val BYTES_PER_SAMPLE = 2
        private const val BYTE_MASK = 0xFF
        private const val BITS_PER_BYTE = 8

        /** Root mean square of little endian 16 bit PCM samples. */
        fun rms(data: ByteArray): Double {
            val sampleCount = data.size / BYTES_PER_SAMPLE
            if (sampleCount == 0) {
                return 0.0
            }
            var sumOfSquares = 0.0
            for (i in 0 until sampleCount) {
                val low = data[i * BYTES_PER_SAMPLE].toInt() and BYTE_MASK
                val high = data[i * BYTES_PER_SAMPLE + 1].toInt()
                val sample = (high shl BITS_PER_BYTE) or low
                sumOfSquares += sample.toDouble() * sample
            }
            return sqrt(sumOfSquares / sampleCount)
        }
    }
}
