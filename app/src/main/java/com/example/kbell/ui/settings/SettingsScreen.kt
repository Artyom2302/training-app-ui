package com.example.kbell.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.core.model.Ru
import com.example.kbell.data.ScreenOrientation
import com.example.kbell.device.PoseLandmarkerSource
import com.example.kbell.ui.Labelled
import com.example.kbell.ui.appGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val graph = appGraph()
    val context = LocalContext.current
    val vm: SettingsViewModel = viewModel(factory = graph.viewModelFactory)
    val settings by vm.settings.collectAsStateWithLifecycle()
    val kettlebells by vm.kettlebells.collectAsStateWithLifecycle()
    val check by vm.check.collectAsStateWithLifecycle()
    val packing by vm.packing.collectAsStateWithLifecycle()
    val hasRecord by produceState(initialValue = false) {
        value = withContext(Dispatchers.IO) { graph.debug.latest() != null }
    }
    var newWeight by remember { mutableStateOf("12") }

    // The archive is packed out of the way; once it exists, the system share sheet takes over.
    LaunchedEffect(Unit) { vm.archive.collect { graph.debug.share(context, it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Подходы", style = MaterialTheme.typography.titleMedium)
            SecondsSlider(
                title = "Пауза до конца подхода",
                detail = "Нет повторений дольше этого времени — подход завершён.",
                seconds = settings.pauseSeconds,
                range = SettingsViewModel.PAUSE_MIN..SettingsViewModel.PAUSE_MAX,
                onChange = vm::setPauseSeconds,
            )
            SecondsSlider(
                title = "Отдых после подхода",
                detail = "Столько секунд таймер отдыха отсчитывает вслух.",
                seconds = settings.restSeconds,
                range = SettingsViewModel.REST_MIN..SettingsViewModel.REST_MAX,
                onChange = vm::setRestSeconds,
            )
            SwitchRow(
                title = "Переходы без касания",
                detail = "Упражнение заканчивается само через минуту после отдыха, следующее начинается по отсчёту " +
                    "с голосовым объявлением, тренировка сохраняется после последнего упражнения набора.",
                checked = settings.autoAdvance,
                onChange = vm::setAutoAdvance,
            )

            Text("Гири", style = MaterialTheme.typography.titleMedium)
            Text(
                "Гири, которые есть у вас. Нажмите на вес, чтобы убрать.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                kettlebells.forEach { weightKg ->
                    AssistChip(onClick = { vm.removeKettlebell(weightKg) }, label = { Text("$weightKg кг ✕") })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newWeight,
                    onValueChange = { text -> newWeight = text.filter { it.isDigit() }.take(3) },
                    label = { Text("Вес, кг") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    vm.addKettlebell(newWeight.toIntOrNull() ?: 0)
                    newWeight = ""
                }) {
                    Text("Добавить")
                }
            }

            Text("Камера и распознавание", style = MaterialTheme.typography.titleMedium)
            ModelChooser(settings.model, onChoose = vm::setModel)
            SwitchRow(
                title = "Показывать скелет",
                detail = "Точки тела поверх изображения с камеры.",
                checked = settings.showSkeleton,
                onChange = vm::setShowSkeleton,
            )
            SwitchRow(
                title = "Фронтальная камера",
                detail = "Включите, если снимает экранная камера.",
                checked = settings.frontCamera,
                onChange = vm::setFrontCamera,
            )
            SwitchRow(
                title = "Альбомный экран",
                detail = "Телефон лежит на боку: превью и кнопки располагаются вширь.",
                checked = settings.screenOrientation == ScreenOrientation.LANDSCAPE,
                onChange = vm::setLandscape,
            )
            SwitchRow(
                title = "Показывать сигналы",
                detail = "Отладка: на экране тренировки видны значения сигналов и пороги счёта.",
                checked = settings.debugSignals,
                onChange = vm::setDebugSignals,
            )
            SwitchRow(
                title = "Режим отладки",
                detail = "После каждого упражнения на телефон сохраняется запись для разбора ошибок: точки " +
                    "скелета, значения сигналов и решения счёта, по одному кадру камеры в секунду, а для " +
                    "показанного упражнения и составленной тренировки — запрос и ответ нейросети. " +
                    "Хранятся последние шесть записей каждого вида.",
                checked = settings.debugRecording,
                onChange = vm::setDebugRecording,
            )
            if (settings.debugRecording || hasRecord) {
                Text(
                    "Запись лежит только на телефоне, пока вы её не отправите. " +
                        "Упражнение с ошибкой: запишите, впишите на экране итогов, сколько повторений вышло на самом деле, " +
                        "и отправьте запись.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = vm::shareLatestRecord,
                    enabled = hasRecord && !packing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (packing) "Собираю запись…" else "Отправить последнюю запись")
                }
            }

            Text("Нейросеть", style = MaterialTheme.typography.titleMedium)
            Text(
                "Разбирает упражнения, которые вы показываете на камеру. Подходит любой провайдер " +
                    "с OpenAI-совместимым API: например DeepSeek. Ключ выдаёт сам провайдер.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = settings.providerBaseUrl,
                onValueChange = vm::setProviderBaseUrl,
                label = { Text("Адрес API") },
                placeholder = { Text("https://api.deepseek.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = settings.providerModel,
                onValueChange = vm::setProviderModel,
                label = { Text("Модель") },
                placeholder = { Text("deepseek-flash") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            var keyVisible by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = settings.providerKey,
                onValueChange = vm::setProviderKey,
                label = { Text("Ключ API") },
                singleLine = true,
                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { keyVisible = !keyVisible }) {
                        Text(if (keyVisible) "Скрыть" else "Показать")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                title = "Провайдер принимает картинки",
                detail = "Выключите, если модель не работает с изображениями: тогда уйдёт только описание движения по скелету.",
                checked = settings.providerSupportsImages,
                onChange = vm::setProviderImages,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = vm::testProvider,
                    enabled = settings.providerConfigured && !check.running,
                ) {
                    Text("Проверить связь")
                }
                check.message?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (check.ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SecondsSlider(
    title: String,
    detail: String,
    seconds: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(Ru.seconds(seconds), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = seconds.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ModelChooser(current: PoseLandmarkerSource.Model, onChoose: (PoseLandmarkerSource.Model) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Labelled(
            title = "Модель распознавания позы",
            detail = "«Быстрая» помогает, если телефон нагревается или скелет запаздывает. «Тяжёлая» точнее, но медленнее.",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PoseLandmarkerSource.Model.entries.forEach { model ->
                AssistChip(onClick = { onChoose(model) }, label = { Text(if (model == current) "● ${model.label}" else model.label) })
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) { Labelled(title = title, detail = detail) }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
