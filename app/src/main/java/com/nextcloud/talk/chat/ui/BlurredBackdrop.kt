/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.chat.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val TINT_ALPHA = 0.4f

/** The content drawn by a [backdropSource], to be drawn again blurred behind an overlay by [BlurredBackdrop]. */
@Stable
class BackdropState internal constructor(internal val layer: GraphicsLayer) {
    internal var sourcePosition by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdropState(): BackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropState(layer) }
}

/** Records what this element draws into [state], so overlays can show it blurred with [BlurredBackdrop]. */
fun Modifier.backdropSource(state: BackdropState): Modifier =
    this
        .onGloballyPositioned { state.sourcePosition = it.positionInRoot() }
        .drawWithContent {
            state.layer.record { this@drawWithContent.drawContent() }
            drawLayer(state.layer)
        }

/**
 * Draws the part of the [state]'s source that lies behind it blurred, on [background], the color behind the source:
 * it hides the source drawn below, so nothing of it shows sharp. The blur is lightly tinted with [background]. Below
 * API level 31, where content can't be blurred, only [background] is drawn.
 */
@Composable
fun BlurredBackdrop(state: BackdropState, background: Color, modifier: Modifier = Modifier, blurRadius: Dp = 2.dp) {
    val isBlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurLayer = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .onGloballyPositioned { position = it.positionInRoot() }
            .drawBehind {
                drawRect(background)
                if (!isBlurSupported) return@drawBehind
                val offset = position - state.sourcePosition
                val radiusPx = blurRadius.toPx()
                blurLayer.clip = true
                blurLayer.renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
                blurLayer.record {
                    translate(left = -offset.x, top = -offset.y) { drawLayer(state.layer) }
                }
                drawLayer(blurLayer)
                drawRect(background.copy(alpha = TINT_ALPHA))
            }
    )
}
