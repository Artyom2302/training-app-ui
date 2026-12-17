package com.example.kbell.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.kbell.core.model.Ru
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateTimeFormat = SimpleDateFormat("d MMMM y, HH:mm", Locale("ru"))

/** Repetition targets offered wherever a per-set goal is chosen. */
val TARGET_REP_CHOICES = listOf(5, 8, 10, 12, 15, 20)

fun formatDateTime(milliseconds: Long): String = dateTimeFormat.format(Date(milliseconds))

fun formatDuration(milliseconds: Long): String = Ru.minutesSeconds((milliseconds / 1000).toInt())

/** "12 повторений" for a workout with repetitions; "по времени" when it had only timed sets. */
fun repsOrTime(totalReps: Int): String = if (totalReps > 0) Ru.reps(totalReps) else "по времени"

/** Text over the camera preview, on a translucent panel so it stays readable on any background. */
@Composable
fun Caption(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.55f),
        contentColor = Color.White,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = align,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** A bold line with an explanation under it. */
@Composable
fun Labelled(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A value with "−" and "+" buttons on its right, stepping within [range]. */
@Composable
fun Stepper(
    label: String,
    value: Int,
    step: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    zeroLabel: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                if (value == 0 && zeroLabel != null) zeroLabel else "$value",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OutlinedButton(
            onClick = { onChange((value - step).coerceAtLeast(range.first)) },
            enabled = value > range.first,
        ) { Text("−") }
        OutlinedButton(
            onClick = { onChange((value + step).coerceAtMost(range.last)) },
            enabled = value < range.last,
        ) { Text("+") }
    }
}

/** Chips for a small fixed set of numbers, one of which may be selected. */
@Composable
fun NumberChosen(
    choices: List<Int>,
    selected: Int?,
    onPick: (Int?) -> Unit,
    noneLabel: String = "Нет",
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = selected == null,
            onClick = { onPick(null) },
            label = { Text(noneLabel) },
        )
        choices.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { onPick(value) },
                label = { Text("$value") },
            )
        }
    }
}
