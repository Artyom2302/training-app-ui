package com.example.kbell.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.kbell.core.progress.ChartDates
import com.example.kbell.core.progress.ProgressText
import com.example.kbell.core.progress.SeriesKey

/**
 * The block over the list of workouts: one exercise, with one kettlebell when it took more than
 * one and counted one way when it was counted two, and what each workout added up to — as a
 * chart by dates and as text.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProgressBlock(state: HistoryViewModel.Ui, onSelect: (SeriesKey) -> Unit) {
    val selection = state.selection
    val series = state.series
    val exercise = state.exercises.firstOrNull { it.id == selection?.exerciseId }
    if (selection == null || series == null || exercise == null) return

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Прогресс", style = MaterialTheme.typography.titleMedium)

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.exercises.forEach { item ->
                    FilterChip(
                        selected = item.id == exercise.id,
                        // The kettlebell stays when the exercise took it too, opened on the way it was last done with it.
                        onClick = { onSelect(item.keyWith(selection.weightKg)) },
                        label = { Text(item.label) },
                    )
                }
            }

            // The weight is chosen only where there is a choice. A plank is done without a kettlebell, and none is put in its place.
            if (exercise.withChoiceOfWeight) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    exercise.weights.forEach { weightKg ->
                        FilterChip(
                            selected = weightKg == selection.weightKg,
                            // Each kettlebell opens on the way it was last done with it.
                            onClick = { onSelect(exercise.keyWith(weightKg)) },
                            label = { Text(ProgressText.weight(weightKg)) },
                        )
                    }
                }
            }

            // The way of counting is chosen only where the exercise was done both ways with this kettlebell:
            // repetitions that stayed repetitions next to the time it came to be counted by.
            val ways = exercise.measures(selection.weightKg)
            if (ways.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ways.forEach { measure ->
                        FilterChip(
                            selected = measure == selection.measure,
                            onClick = { onSelect(SeriesKey(exercise.id, selection.weightKg, measure)) },
                            label = { Text(ProgressText.way(measure)) },
                        )
                    }
                }
            }

            Text(series.heading, style = MaterialTheme.typography.bodyMedium)

            ProgressChart(series.points, series.axisMax, series.axisLabel, series.description)

            // The same results as text, the latest first: the chart is not the only way to read them.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                maxItemsInEachRow = 2,
            ) {
                series.points.asReversed().forEach { point ->
                    Text("${point.date} · ${point.text}", style = MaterialTheme.typography.bodySmall)
                }
            }
            ProgressText.window(series.points.size, series.workouts)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The line of one series by dates: a point per workout, the oldest on the left. */
@Composable
private fun ProgressChart(
    points: List<HistoryViewModel.PointUi>,
    axisMax: Long,
    axisLabel: String,
    description: String,
) {
    val textMeasurer = rememberTextMeasurer()
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outline
    // The points are drawn as rings over the card of the block: the card's own colour fills them.
    val cardColor = CardDefaults.cardColors().containerColor
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(136.dp)
            .semantics { contentDescription = description },
    ) {
        if (points.isEmpty()) return@Canvas
        val pad = 12.dp.toPx()
        val gap = 4.dp.toPx()
        val dotRadius = 5.dp.toPx()
        val left = pad
        val right = size.width - pad

        // One workout stands in the middle; the first and the last of several sit at the edges.
        fun x(index: Int): Float =
            if (points.size == 1) (left + right) / 2f else left + (right - left) * index / (points.size - 1).toFloat()

        val centres = points.indices.map { index -> x(index) }
        val dateLayouts = points.map { point -> textMeasurer.measure(point.date, labelStyle) }
        val axisLabelLayout = textMeasurer.measure(axisLabel, labelStyle)

        // Room over the top line for its label and under the baseline for the dates, as tall as the text is.
        val top = axisLabelLayout.size.height + dotRadius + 2.dp.toPx()
        val bottom = size.height - (dateLayouts.maxOfOrNull { it.size.height } ?: 0) - gap - dotRadius

        fun y(amount: Long): Float = bottom - (bottom - top) * (amount.toFloat() / axisMax)

        val hairline = 1.dp.toPx()
        drawLine(
            gridColor.copy(alpha = 0.5f),
            Offset(left, top),
            Offset(right, top),
            strokeWidth = hairline,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
        drawLine(gridColor, Offset(left, bottom), Offset(right, bottom), strokeWidth = hairline)
        drawText(axisLabelLayout, topLeft = Offset(left, 0f))

        val drawn = points.mapIndexed { index, point -> Offset(centres[index], y(point.amount)) }
        if (drawn.size > 1) {
            val path = Path()
            path.moveTo(drawn.first().x, drawn.first().y)
            for (index in 1 until drawn.size) path.lineTo(drawn[index].x, drawn[index].y)
            drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawn.forEach { centre ->
            drawCircle(lineColor, dotRadius, centre)
            drawCircle(cardColor, 2.dp.toPx(), centre)
        }

        // The dates go under their points where they fit without touching, measured: the most that fit, the ends always.
        val widths = dateLayouts.map { layout -> layout.size.width.toFloat() }
        ChartDates.fitting(widths, centres, size.width, gap).forEach { index ->
            val layout = dateLayouts[index]
            val room = (size.width - layout.size.width).coerceAtLeast(0f)
            val textX = (centres[index] - layout.size.width / 2f).coerceIn(0f, room)
            drawText(layout, topLeft = Offset(textX, bottom + gap + dotRadius))
        }
    }
}
