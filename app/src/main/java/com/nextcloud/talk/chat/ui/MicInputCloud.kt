/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R

/**
 * Animated cloud around the button that stops or restarts a voice recording. While [isRecording], the ovals rotate
 * with [rotationSpeed] and reach out by [radius], both following the loudness of the microphone input.
 *
 * Sizes are given in pixels of a screen with [REFERENCE_DENSITY] and scaled to the density of the screen.
 */
@Composable
fun MicInputCloud(
    isRecording: Boolean,
    rotationSpeed: Float,
    radius: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val color = MaterialTheme.colorScheme.primary
    val currentSpeed by rememberUpdatedState(rotationSpeed)
    var elapsedMillis by remember { mutableFloatStateOf(0f) }
    var rotationOne by remember { mutableFloatStateOf(ovalOne.defaultRotation) }
    var rotationTwo by remember { mutableFloatStateOf(ovalTwo.defaultRotation) }
    var rotationThree by remember { mutableFloatStateOf(ovalThree.defaultRotation) }

    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect
        var lastFrame = withFrameMillis { it }
        while (true) {
            withFrameMillis { frame ->
                val delta = (frame - lastFrame).toFloat()
                lastFrame = frame
                val frames = delta / FRAME_MILLIS
                elapsedMillis += delta
                rotationOne += ovalOne.rotationSpeed * currentSpeed * frames
                rotationTwo -= ovalTwo.rotationSpeed * currentSpeed * frames
                rotationThree += ovalThree.rotationSpeed * currentSpeed * frames
            }
        }
    }

    Box(
        modifier = modifier
            .size(MicInputCloudSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val unit = density / REFERENCE_DENSITY
            val ovalRadius = radius * unit
            val cutOut = Path().apply {
                addOval(Rect(center, DEFAULT_RADIUS * unit))
            }
            val cloudColor = color.copy(alpha = CLOUD_ALPHA)
            drawOval(ovalOne, rotationOne, elapsedMillis, ovalRadius, unit, cutOut, cloudColor)
            drawOval(ovalTwo, rotationTwo, elapsedMillis, ovalRadius, unit, cutOut, cloudColor)
            drawOval(ovalThree, rotationThree, elapsedMillis, ovalRadius, unit, cutOut, cloudColor)
        }
        Icon(
            painter = painterResource(if (isRecording) R.drawable.baseline_stop_24 else R.drawable.ic_refresh),
            contentDescription = stringResource(
                if (isRecording) R.string.nc_voice_message_stop_recording else R.string.nc_voice_message_record_again
            ),
            tint = color,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawOval(
    oval: CloudOval,
    rotation: Float,
    elapsedMillis: Float,
    radius: Float,
    unit: Float,
    cutOut: Path,
    color: Color
) {
    val halfWidth = radius + oval.width * unit
    val halfHeight = oval.heightAt(elapsedMillis) * unit
    val ovalPath = Path().apply {
        addOval(
            Rect(
                Offset(center.x - halfWidth, center.y - halfHeight),
                Offset(center.x + halfWidth, center.y + halfHeight)
            )
        )
    }
    val path = Path().apply { op(ovalPath, cutOut, PathOperation.Difference) }
    rotate(rotation, center) {
        drawPath(path, color)
    }
}

/** An oval of the cloud, which grows by [ANIMATION_CAP] and shrinks back within [animationMillis]. */
private class CloudOval(
    val defaultRotation: Float,
    val height: Float,
    val width: Float,
    val animationMillis: Float,
    val rotationSpeed: Float
) {
    fun heightAt(elapsedMillis: Float): Float {
        val progress = (elapsedMillis % animationMillis) / animationMillis
        val growth = if (progress < HALF) progress * 2 else (1 - progress) * 2
        return height + ANIMATION_CAP * growth
    }
}

private val ovalOne = CloudOval(
    defaultRotation = 105f,
    height = 85f,
    width = 30f,
    animationMillis = 2000f,
    rotationSpeed = 2.3f
)
private val ovalTwo = CloudOval(
    defaultRotation = 138f,
    height = 70f,
    width = 25f,
    animationMillis = 1000f,
    rotationSpeed = 1.75f
)
private val ovalThree = CloudOval(
    defaultRotation = 63f,
    height = 80f,
    width = 40f,
    animationMillis = 1500f,
    rotationSpeed = 1f
)

const val MIC_INPUT_CLOUD_DEFAULT_RADIUS = 70f
const val MIC_INPUT_CLOUD_EXTENDED_RADIUS = 75f
const val MIC_INPUT_CLOUD_MAXIMUM_RADIUS = 80f
private const val DEFAULT_RADIUS = MIC_INPUT_CLOUD_DEFAULT_RADIUS
private const val REFERENCE_DENSITY = 3f
private const val ANIMATION_CAP = 15f
private const val CLOUD_ALPHA = 108f / 255f
private const val FRAME_MILLIS = 1000f / 60f
private const val HALF = 0.5f
/** The size of the microphone cloud: a video recording reserves the same space without showing it. */
val MicInputCloudSize = 110.dp
private val iconSize = 28.dp
