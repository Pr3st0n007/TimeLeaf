package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Event

@Composable
internal fun CalendarSpanBars(
    spans: List<CalendarEventSpan<Event>>,
    laneCount: Int,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onClick: (Event, Int) -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = 19.5.dp,
    metrics: MonthChipMetrics = MonthChipMetrics(11f, 16f, 1f, 1.5f),
    compact: Boolean = false,
) {
    Layout(
        modifier = modifier.fillMaxWidth().height(rowHeight * laneCount),
        content = {
            spans.forEach { span ->
                val event = span.item
                val calendar = calendarsById[event.calendarId]?.takeUnless { it.isDeleted }
                val calendarColor = parseHexColor(calendar?.color, fallbackColor)
                val labelColor = event.labelColor.takeIf { event.visibility == "full" }
                val hasLabelColor = labelColor != null
                val color = parseHexColor(labelColor, calendarColor)
                val shape = RoundedCornerShape(
                    topStart = if (span.continuesBefore) 0.dp else 4.dp,
                    bottomStart = if (span.continuesBefore) 0.dp else 4.dp,
                    topEnd = if (span.continuesAfter) 0.dp else 4.dp,
                    bottomEnd = if (span.continuesAfter) 0.dp else 4.dp,
                )
                val textColor = if (color.compositeOver(MaterialTheme.colorScheme.surface).luminance() > 0.55f)
                    Color(0xFF111827) else Color.White
                Box(
                    modifier = Modifier
                        .padding(horizontal = 1.5.dp)
                        .padding(bottom = metrics.gap.dp)
                        .clip(shape)
                        .background(color)
                        .testTag("span-event-${event.id}")
                        .then(if (hasLabelColor) Modifier.border(1.dp, calendarColor, shape) else Modifier)
                        .pointerInput(span, onClick) {
                            detectTapGestures { position ->
                                val day = span.startDay + (position.x / size.width * (span.endDayExclusive - span.startDay))
                                    .toInt().coerceIn(0, span.endDayExclusive - span.startDay - 1)
                                onClick(event, day)
                            }
                        }
                        .semantics {
                            contentDescription = listOfNotNull(
                                event.title,
                                calendar?.name?.takeIf(String::isNotBlank),
                                "${event.startAt} - ${event.endAt}",
                            ).joinToString(", ")
                            onClick { onClick(event, span.startDay); true }
                        }
                        .padding(horizontal = 4.dp, vertical = metrics.verticalPadding.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (hasLabelColor) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .width(3.dp)
                                .fillMaxHeight()
                                .testTag("span-calendar-marker-${event.id}")
                                .background(calendarColor),
                        )
                    }
                    Text(
                        text = (if (event.isDirty) "\u21BB " else "") +
                            (if (event.pinned) "📌 " else "") + event.title,
                        color = textColor,
                        modifier = Modifier.fillMaxWidth().padding(
                            start = if (compact) 5.dp else if (hasLabelColor) 10.dp else 8.dp,
                            end = if (compact) 2.dp else 8.dp,
                        ),
                        textAlign = if (compact) TextAlign.Start else TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = metrics.fontSize.sp, lineHeight = metrics.lineHeight.sp),
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip,
                    )
                    if (span.continuesBefore) {
                        Text("\u2039", modifier = Modifier.align(Alignment.CenterStart),
                            color = textColor,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.fontSize.sp))
                    }
                    if (span.continuesAfter) {
                        Text("\u203a", modifier = Modifier.align(Alignment.CenterEnd),
                            color = textColor,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.fontSize.sp))
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val rowPixels = rowHeight.roundToPx()
        val placeables = measurables.mapIndexed { index, measurable ->
            val span = spans[index]
            val left = constraints.maxWidth * span.startDay / 7
            val right = constraints.maxWidth * span.endDayExclusive / 7
            measurable.measure(Constraints.fixed(right - left, rowPixels))
        }
        layout(constraints.maxWidth, rowPixels * laneCount) {
            placeables.forEachIndexed { index, placeable ->
                val span = spans[index]
                placeable.placeRelative(constraints.maxWidth * span.startDay / 7, rowPixels * span.lane)
            }
        }
    }
}