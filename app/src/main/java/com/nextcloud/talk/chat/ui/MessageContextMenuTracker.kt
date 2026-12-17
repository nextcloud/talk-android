/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize

/**
 * Follows the finger that opened the message context menu with a long press, so that lifting it over an emoji or an
 * entry of the menu picks that one. The menu is composed after the gesture started, so it never receives the
 * gesture itself: [messageContextMenuTracking] watches all pointer events of the screen instead and hands them on.
 *
 * While the menu is shown, a finger put down again outside the menu entries starts another drag once it moves, so
 * an emoji can still be picked by sliding onto it. A finger put down on the entries scrolls them instead.
 *
 * All positions are in root coordinates.
 */
@Stable
class MessageContextMenuTracker {

    private class Target(val key: Any) {
        var coordinates: LayoutCoordinates? = null
        var onRelease: () -> Unit = {}
    }

    private val targets = mutableListOf<Target>()
    internal var screenCoordinates: LayoutCoordinates? = null
    private var pressedPosition: Offset? = null
    private var downPosition: Offset? = null
    private var downUptimeMillis = 0L
    private var movedUptimeMillis: Long? = null
    private var longPressTimeoutMillis = 0L
    private var dragStart: Offset? = null
    private var isDragging = false
    private var isPastTouchSlop = false

    /** Set by the menu while it is shown, so that a finger put down again can start another drag. */
    internal var isMenuShown = false

    /** Where the menu entries are, so that a finger put down on them scrolls them rather than starting a drag. */
    internal var entriesCoordinates: LayoutCoordinates? = null

    /** Key of the target under the finger while the opening gesture goes on. */
    var hoveredKey by mutableStateOf<Any?>(null)
        private set

    /** True while the finger of the opening gesture has moved over the menu and picks what is under it. */
    var isDraggingOverMenu by mutableStateOf(false)
        private set

    /** Where the finger is while [isDraggingOverMenu], otherwise null. */
    internal val dragPosition: Offset?
        get() = pressedPosition.takeIf { isDraggingOverMenu }

    /**
     * Continues the gesture that is still pressed as a drag over the menu, if it is the long press that opened it. A
     * finger put down after the menu was opened by a tap, or one that moved before the long press, is left alone.
     */
    fun startDrag() {
        val position = pressedPosition ?: return
        val stillUntil = movedUptimeMillis ?: SystemClock.uptimeMillis()
        if (stillUntil - downUptimeMillis < longPressTimeoutMillis) return
        isDragging = true
        isPastTouchSlop = false
        dragStart = position
    }

    fun cancelDrag() {
        isDragging = false
        isDraggingOverMenu = false
        hoveredKey = null
    }

    /** Picks the target under the resting finger again, after the targets moved below it. */
    internal fun refreshHover() {
        val position = dragPosition ?: return
        hoveredKey = targetAt(position)?.key
    }

    internal fun canRestartDrag(position: Offset): Boolean =
        isMenuShown &&
            !isDragging &&
            entriesCoordinates?.takeIf { it.isAttached }?.boundsInRoot()?.contains(position) != true

    /** Starts a drag for the finger moved while the menu is shown, picking what is under it right away. */
    internal fun restartDrag() {
        val position = pressedPosition ?: return
        isDragging = true
        isPastTouchSlop = true
        dragStart = position
        isDraggingOverMenu = true
        hoveredKey = targetAt(position)?.key
    }

    internal fun toRoot(position: Offset): Offset =
        screenCoordinates?.takeIf { it.isAttached }?.localToRoot(position) ?: position

    internal fun onPointerDown(position: Offset, uptimeMillis: Long, longPressTimeoutMillis: Long) {
        pressedPosition = position
        downPosition = position
        downUptimeMillis = uptimeMillis
        movedUptimeMillis = null
        this.longPressTimeoutMillis = longPressTimeoutMillis
    }

    internal fun onPointerPosition(position: Offset) {
        pressedPosition = position
    }

    /** @return true while the gesture drags over the menu: the event must not reach the content below then. */
    internal fun onPointerMove(position: Offset, uptimeMillis: Long, touchSlop: Float): Boolean {
        pressedPosition = position
        val down = downPosition
        if (movedUptimeMillis == null && down != null && (position - down).getDistance() > touchSlop) {
            movedUptimeMillis = uptimeMillis
        }
        if (!isDragging) return false
        val start = dragStart ?: position
        // Targets moved under the resting finger by the opening menu must not be picked without a move.
        if (!isPastTouchSlop && (position - start).getDistance() > touchSlop) {
            isPastTouchSlop = true
        }
        if (isPastTouchSlop) {
            isDraggingOverMenu = true
            hoveredKey = targetAt(position)?.key
        }
        return true
    }

    /** @return true if the lifted finger ended a drag over the menu. */
    internal fun onPointerUp(): Boolean {
        pressedPosition = null
        if (!isDragging) return false
        val target = hoveredKey?.let { key -> targets.lastOrNull { it.key == key } }
        cancelDrag()
        target?.onRelease?.invoke()
        return true
    }

    internal fun onGestureEnd() {
        pressedPosition = null
        cancelDrag()
    }

    private fun targetAt(position: Offset): Target? =
        targets.lastOrNull { target ->
            target.coordinates?.takeIf { it.isAttached }?.boundsInRoot()?.contains(position) == true
        }

    @Composable
    internal fun Modifier.dragTarget(key: Any, onRelease: () -> Unit): Modifier {
        val currentOnRelease by rememberUpdatedState(onRelease)
        val target = remember(key) { Target(key) }
        target.onRelease = { currentOnRelease() }
        DisposableEffect(target) {
            targets.add(target)
            onDispose {
                targets.remove(target)
                if (hoveredKey == key) hoveredKey = null
            }
        }
        return onPlaced { target.coordinates = it }
    }
}

/**
 * Hands every pointer event of the screen to [tracker], before the content below sees it. While a drag over the
 * menu goes on, the events are consumed, so the chat neither scrolls nor swipes a message to reply.
 */
fun Modifier.messageContextMenuTracking(tracker: MessageContextMenuTracker): Modifier =
    onPlaced { tracker.screenCoordinates = it }
        .pointerInput(tracker) {
            awaitEachGesture {
                try {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val downPosition = tracker.toRoot(down.position)
                    tracker.onPointerDown(downPosition, down.uptimeMillis, viewConfiguration.longPressTimeoutMillis)
                    if (tracker.canRestartDrag(downPosition)) {
                        // A tap stays a tap, a moving finger drags over the menu.
                        val isReleased = awaitReleaseOrMove(down.id, downPosition, tracker, viewConfiguration.touchSlop)
                        if (isReleased) return@awaitEachGesture
                        tracker.restartDrag()
                    }
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) {
                            val position = tracker.toRoot(change.position)
                            if (tracker.onPointerMove(position, change.uptimeMillis, viewConfiguration.touchSlop)) {
                                event.changes.forEach { it.consume() }
                            }
                        } else {
                            // A cancelled touch arrives as a lift that is consumed already: it picks nothing.
                            if (!change.isConsumed && tracker.onPointerUp()) change.consume()
                            break
                        }
                    }
                } finally {
                    tracker.onGestureEnd()
                }
            }
        }

/** @return true if the finger [id] put down at [start] was lifted, false once it moved past [touchSlop]. */
private suspend fun AwaitPointerEventScope.awaitReleaseOrMove(
    id: PointerId,
    start: Offset,
    tracker: MessageContextMenuTracker,
    touchSlop: Float
): Boolean {
    var isReleased = false
    var position = start
    while (!isReleased && (position - start).getDistance() <= touchSlop) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == id }
        if (change == null || !change.pressed) {
            isReleased = true
        } else {
            position = tracker.toRoot(change.position)
            tracker.onPointerPosition(position)
        }
    }
    return isReleased
}

/** Where the chat rows are on the screen, so the context menu can start from the row it was opened for. */
class MessageBoundsRegistry {
    private class Placed {
        var coordinates: LayoutCoordinates? = null
    }

    private val coordinates = mutableMapOf<Int, LayoutCoordinates>()

    /** The message whose row the context menu covers with its copy: the chat hides that row meanwhile. */
    var coveredMessageId by mutableStateOf<Int?>(null)

    /** Unclipped bounds of the row showing [messageId] in root coordinates, or null if it is not laid out. */
    fun boundsInRoot(messageId: Int): Rect? =
        coordinates[messageId]
            ?.takeIf { it.isAttached }
            ?.let { Rect(it.positionInRoot(), it.size.toSize()) }

    @Composable
    internal fun Modifier.messageBounds(messageIds: List<Int>): Modifier {
        val placed = remember { Placed() }
        DisposableEffect(messageIds) {
            onDispose {
                messageIds.forEach { id -> if (coordinates[id] === placed.coordinates) coordinates.remove(id) }
            }
        }
        return onPlaced { layoutCoordinates ->
            placed.coordinates = layoutCoordinates
            messageIds.forEach { id -> coordinates[id] = layoutCoordinates }
        }
    }
}
