/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R

/** A voice message recorded hands-free after the record button was locked. */
data class VoiceRecordingBarState(
    /** Whether the recording is stopped and can be listened to before it's sent. */
    val isPreview: Boolean = false,
    /** Whether the recording is a video message: the microphone cloud is hidden, but its space is kept. */
    val isVideo: Boolean = false,
    /** [android.os.SystemClock.elapsedRealtime] when the running recording started. */
    val recordingStartedAt: Long = 0L,
    val isPlaying: Boolean = false,
    /** Playback position of the preview, from 0 to [VOICE_PREVIEW_MAX_PROGRESS]. */
    val progress: Float = 0f,
    val cloudRotationSpeed: Float = 0f,
    val cloudRadius: Float = MIC_INPUT_CLOUD_DEFAULT_RADIUS
)

data class VoiceRecordingBarCallbacks(
    val onDelete: () -> Unit = {},
    val onSend: () -> Unit = {},
    val onToggleRecording: () -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onSeek: (Float) -> Unit = {},
    val onSeekFinished: () -> Unit = {}
)

const val VOICE_PREVIEW_MAX_PROGRESS = 100f

@Composable
fun VoiceRecordingBar(
    state: VoiceRecordingBarState,
    callbacks: VoiceRecordingBarCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state.isPreview) {
            VoicePreview(state, callbacks)
        } else {
            RecordingDuration(
                startedAt = state.recordingStartedAt,
                color = colorResource(R.color.low_emphasis_text)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = callbacks.onDelete, modifier = Modifier.size(buttonSize)) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.delete_voice_recording),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            if (state.isVideo) {
                Spacer(modifier = Modifier.size(MicInputCloudSize))
            } else {
                MicInputCloud(
                    isRecording = !state.isPreview,
                    rotationSpeed = state.cloudRotationSpeed,
                    radius = state.cloudRadius,
                    onClick = callbacks.onToggleRecording
                )
            }
            IconButton(onClick = callbacks.onSend, modifier = Modifier.size(buttonSize)) {
                Icon(
                    painter = painterResource(R.drawable.ic_send_24px),
                    contentDescription = stringResource(R.string.nc_send_voice_recording),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun VoicePreview(state: VoiceRecordingBarState, callbacks: VoiceRecordingBarCallbacks) {
    Surface(
        shape = RoundedCornerShape(previewCornerRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = margin, top = margin, end = margin)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = callbacks.onPlayPause,
                modifier = Modifier
                    .padding(start = margin)
                    .size(buttonSize)
            ) {
                Icon(
                    painter = painterResource(
                        if (state.isPlaying) {
                            R.drawable.ic_baseline_pause_voice_message_24
                        } else {
                            R.drawable.ic_baseline_play_arrow_voice_message_24
                        }
                    ),
                    contentDescription = stringResource(R.string.play_pause_voice_message),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(playIconSize)
                )
            }
            Slider(
                value = state.progress,
                onValueChange = callbacks.onSeek,
                onValueChangeFinished = callbacks.onSeekFinished,
                valueRange = 0f..VOICE_PREVIEW_MAX_PROGRESS,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = margin)
            )
        }
    }
}

private val buttonSize = 48.dp
private val playIconSize = 30.dp
private val margin = 16.dp
private val previewCornerRadius = 16.dp
