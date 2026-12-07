/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Julius Linus <juliuslinus1@gmail.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.ui.dialog

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextcloud.talk.R
import com.nextcloud.talk.ui.theme.ViewThemeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.roundToInt

const val VAL_24 = 24L
const val VAL_7 = 7L
const val VAL_30 = 30L

private val minPickerWidth = 360.dp
private const val MIN_PIN_LEAD_MINUTES = 1L

@Composable
fun GetPinnedOptionsDialog(
    shouldDismiss: MutableState<Boolean>,
    context: Context,
    viewThemeUtils: ViewThemeUtils,
    onPin: (zonedDateTime: ZonedDateTime?) -> Unit
) {
    if (shouldDismiss.value) {
        return
    }

    val colorScheme = viewThemeUtils.getColorScheme(context)
    val isCollapsed = remember { mutableStateOf(true) }

    MaterialTheme(colorScheme = colorScheme) {
        Dialog(
            onDismissRequest = {
                shouldDismiss.value = true
            },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                usePlatformDefaultWidth = isCollapsed.value
            )
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    PinMessageOptions(shouldDismiss, isCollapsed, onPin)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinMessageOptions(
    shouldDismiss: MutableState<Boolean>,
    isCollapsed: MutableState<Boolean>,
    onPin: (zonedDateTime: ZonedDateTime?) -> Unit,
    modifier: Modifier = Modifier
) {
    // Kept outside the collapsible section so the selection survives collapsing and expanding it
    val initialDateTime = remember { ZonedDateTime.now().plusHours(1) }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialDateTime.toLocalDate()
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli(),
        selectableDates = remember { FutureSelectableDates() }
    )
    val timePickerState = rememberTimePickerState(
        initialHour = initialDateTime.hour,
        initialMinute = initialDateTime.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    )

    Column(modifier = modifier) {
        TextButton(
            onClick = { onPin(ZonedDateTime.now().plusHours(VAL_24)) },
            content = { Text(stringResource(R.string.pin_24hr)) }
        )

        TextButton(
            onClick = { onPin(ZonedDateTime.now().plusDays(VAL_7)) },
            content = { Text(stringResource(R.string.pin_7_days)) }
        )

        TextButton(
            onClick = { onPin(ZonedDateTime.now().plusDays(VAL_30)) },
            content = { Text(stringResource(R.string.pin_30_days)) }
        )

        TextButton(
            onClick = { onPin(null) },
            content = { Text(stringResource(R.string.until_unpin)) }
        )

        HorizontalDivider()

        TextButton(
            onClick = { isCollapsed.value = !isCollapsed.value }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_date_range_24px),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.custom))
            }
        }

        if (!isCollapsed.value) {
            CustomPinDateTime(datePickerState, timePickerState, shouldDismiss, onPin)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private class FutureSelectableDates : SelectableDates {
    private val todayUtcMillis = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val currentYear = LocalDate.now().year

    // DatePicker passes the start of the day as UTC midnight
    override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtcMillis
    override fun isSelectableYear(year: Int): Boolean = year >= currentYear
}

/**
 * Returns the selected local date and time, or null if no valid date is selected or the result is not far enough
 * in the future to be used as pin expiry.
 */
@OptIn(ExperimentalMaterial3Api::class)
private fun selectedPinUntil(datePickerState: DatePickerState, timePickerState: TimePickerState): ZonedDateTime? {
    val millis = datePickerState.selectedDateMillis ?: return null
    // DatePicker reports the selected day as UTC midnight, so convert using UTC to get the local date
    val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
    val dateTime = ZonedDateTime.of(
        date,
        LocalTime.of(timePickerState.hour, timePickerState.minute),
        ZoneId.systemDefault()
    )
    return dateTime.takeIf { it.isAfter(ZonedDateTime.now().plusMinutes(MIN_PIN_LEAD_MINUTES)) }
}

/**
 * Lays out the content at [width] and scales it down by [scale], reporting the scaled size so no empty space
 * remains around it.
 */
private fun Modifier.scaledToWidth(width: Dp, scale: Float): Modifier =
    layout { measurable, constraints ->
        val widthPx = width.roundToPx()
        val placeable = measurable.measure(constraints.copy(minWidth = widthPx, maxWidth = widthPx))
        layout((placeable.width * scale).roundToInt(), (placeable.height * scale).roundToInt()) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomPinDateTime(
    datePickerState: DatePickerState,
    timePickerState: TimePickerState,
    shouldDismiss: MutableState<Boolean>,
    onPin: (zonedDateTime: ZonedDateTime?) -> Unit
) {
    val isValid = selectedPinUntil(datePickerState, timePickerState) != null

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val scale = if (maxWidth < minPickerWidth) maxWidth / minPickerWidth else 1f
            DatePicker(
                state = datePickerState,
                modifier = Modifier.scaledToWidth(minPickerWidth, scale),
                colors = DatePickerDefaults.colors(
                    containerColor = colorResource(R.color.bg_default)
                )
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        TimePicker(state = timePickerState)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { shouldDismiss.value = true }) {
                Text(stringResource(R.string.close))
            }
            TextButton(
                enabled = isValid,
                onClick = {
                    // Checked again here because time has passed since the last recomposition
                    selectedPinUntil(datePickerState, timePickerState)?.let(onPin)
                }
            ) {
                Text(stringResource(R.string.pin_message))
            }
        }
    }
}
