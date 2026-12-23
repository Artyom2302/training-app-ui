package com.example.kbell.ui.pick

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.kbell.core.model.Ru
import com.example.kbell.data.Program

/**
 * The programs saved from this screen: a button that keeps the set as one, the programs
 * themselves, and what the last step with a program left to say.
 */
@Composable
fun ProgramsSection(
    programs: List<Program>,
    storageProblem: String?,
    note: String?,
    set: List<PickViewModel.Selection>,
    vm: PickViewModel,
    onSave: () -> Unit,
    onLoad: (Program) -> Unit,
    onDelete: (Program) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Программы",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f).padding(top = 8.dp),
            )
            TextButton(onClick = onSave, enabled = set.isNotEmpty() && storageProblem == null) { Text("Сохранить набор") }
        }
        if (storageProblem != null) {
            Text(storageProblem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        note?.let { ProgramNote(it, vm::clearProgramNote) }
        if (programs.isEmpty()) {
            Text(
                "Собранный набор можно сохранить под названием, чтобы в следующий раз не выбирать упражнения заново.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        programs.forEach { program -> ProgramRow(program, onLoad, onDelete) }
    }
}

/** One saved program by its name and what it is made of: it goes into the set, or goes away after a question. */
@Composable
private fun ProgramRow(program: Program, onLoad: (Program) -> Unit, onDelete: (Program) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(program.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    summaryOf(program),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = { onLoad(program) }) { Text("Загрузить") }
            IconButton(
                onClick = { onDelete(program) },
                modifier = Modifier.size(36.dp).semantics { contentDescription = "Удалить программу «${program.name}»" },
            ) {
                Text("✕", textAlign = TextAlign.Center)
            }
        }
    }
}

/** What the last step with a program left to say: a change since it was saved, or a failure. It stays until it is closed. */
@Composable
private fun ProgramNote(text: String, onClose: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.Top) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(top = 12.dp, bottom = 12.dp),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Text("✕", textAlign = TextAlign.Center)
            }
        }
    }
}

/** Asks under what name to keep the set; a name another program goes by is refused on the spot. */
@Composable
fun SaveProgramDialog(vm: PickViewModel, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    // An empty name is only not typed yet; a taken one is a mistake, and the field says so.
    val problem = if (name.isBlank()) null else vm.programNameProblem(name)
    val ready = name.isNotBlank() && problem == null
    val supporting: (@Composable () -> Unit)? = problem?.let { message -> { Text(message) } }

    fun save() {
        if (vm.saveProgram(name)) onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сохранить набор как программу") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Program.MAX_NAME) },
                label = { Text("Название") },
                singleLine = true,
                isError = problem != null,
                supportingText = supporting,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ready) save() }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = ready) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** A question with one answer that goes on and one that steps back. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** The program in one line: «3 упражнения: Махи двумя руками (16 кг), Планка на предплечьях, Рывок (24 кг)». */
private fun summaryOf(program: Program): String =
    Ru.exercises(program.exercises.size) + ": " +
        program.exercises.joinToString(", ") { item ->
            item.weightKg.takeIf { it > 0 }?.let { "${item.exerciseName} ($it кг)" } ?: item.exerciseName
        }
