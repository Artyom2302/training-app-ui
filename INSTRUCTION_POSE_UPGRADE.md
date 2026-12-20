# Инструкция для агента: улучшение распознавания позы и пост-обработки сигнала

## Контекст проекта
Android-приложение «Тренер с гирей» (Kotlin, Jetpack Compose, пакет `com.example.kbell`).
Конвейер распознавания движений:

```
CameraX → PoseLandmarkerSource (MediaPipe Pose) → PoseFrame (33+33 точки)
→ core/pose (BodySignals, SignalComputer, FrameProjection, FramingCheck)
→ core/counting (Filters — сглаживание; RepCounter — подсчёт повторов;
   RepSetTracker, SessionEngine, TimedRoundTracker)
→ WorkoutSessionManager / ui/workout
```

Ключевые файлы:
- `app/src/main/java/com/example/kbell/device/PoseLandmarkerSource.kt` — обёртка MediaPipe.
  Модель выбирается enum `Model { FULL("pose_landmarker_full.task"), LITE("pose_landmarker_lite.task") }`.
  Асинхронный режим через `OutputHandler.ResultListener`, кадры троттлятся через `lastSentMs`.
- `app/src/main/assets/` — лежат `pose_landmarker_full.task` и `pose_landmarker_lite.task`.
- `app/src/main/java/com/example/kbell/core/counting/Filters.kt` — сглаживание: экспоненциальный
  фильтр с `alpha = 1 - exp(-dt / timeConstantMs)` (EMA с постоянной времени).
- `app/src/main/java/com/example/kbell/core/counting/RepCounter.kt` — детекция повторов
  (переходы пик→впадина с гистерезисом).
- `app/src/main/java/com/example/kbell/core/pose/BodySignals.kt` — вычисление сигналов
  (углы локтя, высота запястья и т.п.) из landmark'ов.
- Тесты: `app/src/test/java/com/example/kbell/core/...` (RepCounterTest, SignalComputerTest,
  Filters используются через них). Есть `PoseStream.externalSource` / `frameSink` — готовые
  точки подмены источника кадров (используй их для синтетических тестов).

ВАЖНО: количество точек в MediaPipe Pose увеличить нельзя — фиксированные 33 landmark +
33 world landmark. Вопрос качества решается моделью, фильтрацией и пост-обработкой.

## Задача 1. Модель heavy (полный цикл)
1. Скачай `pose_landmarker_heavy.task` с
   https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/latest/pose_landmarker_heavy.task
   в `app/src/main/assets/`.
2. Добавь в enum `Model` значение `HEAVY("pose_landmarker_heavy.task", "Тяжёлая")`.
3. Проследи, чтобы выбор модели доходил из настроек (`data/SettingsRepository.kt`,
   `ui/settings`) и корректно пересоздавал `PoseLandmarker` при смене (проверь отсутствие
   утечки GPU-inference-контекста — вызывай `.close()` на старом landmarker).
4. Проверь на device/emulator, что heavy не роняет FPS ниже порога, при котором ломается
   подсчёт (если ломает — heavy только для записи клипов, не live).

## Задача 2. One-Euro фильтр вместо/поверх EMA
1. Реализуй `OneEuroFilter` в `core/counting/Filters.kt`:
   - параметры: `minCutoff`, `beta`, `dCutoff`; внутренне — EMA от значения и от производной;
   - интерфейс: `fun filter(timestampMs: Long, value: Float): Float` + `reset()`.
2. Замени применение EMA в производстве сигналов на One-Euro за feature-flag
   (например, `core/counting/FilterKind { EMA, ONE_EURO }` + настройка в Settings, по умолчанию EMA).
3. Обязательно добавь юнит-тесты: синусоида с шумом — One-Euro должен давать меньший лаг,
   чем EMA при равном подавлении шума (сравни по фазе пика).
4. Не меняй семантику `RepCounter` — он должен получать уже отфильтрованный сигнал.

## Задача 3. Адаптивные пороги и рефрактерный период в RepCounter
1. Сейчас пороги (амплитуда, гистерезис) заданы константами/из шаблона упражнения. Сделай
   калибровку: первые N повторов или отдельная фаза «калибровка» — замер амплитуды пользователя,
   затем порог = k * медиана амплитуды (k ≈ 0.4–0.5), а не фиксированное число.
2. Добавь рефрактерный период: после засчитанного повтора игнорируй новые пики, пока не пройдёт
   `minRepIntervalMs` (для гири ~300–400 мс). Значение — параметр с дефолтом.
3. Сохрани обратную совместимость существующих тестов; новые случаи (дрожащая рука,
   двойной пик) добавь в `RepCounterTest`.

## Задача 4. Использование visibility / world landmarks
1. В `BodySignals`/`SignalComputer` при вычислении угла проверяй `visibility` соответствующих
   точек; если ниже порога (например 0.5) — помечай кадр как low-confidence и не обновляй
   состояние счётчика (hold last known good), а не считай по мусорным координатам.
2. Для глубинных жестов (подъём гири к груди vs мах) предпочитай `worldLandmarks`
   (метрические 3D) вместо нормализованных 2D — проверь, что они уже приходят в `PoseFrame`,
   и используй там, где сейчас 2D даёт нестабильность.

## Задача 5. Нормализация по антропометрии
1. Вычисляй длину предплечья/плеча в кадре как масштаб (расстояние shoulder–wrist и т.п.).
2. Сигналы «высота запястья» переводи в единицы этой длины — тогда пороги не зависят от
   роста пользователя и дистанции до камеры.

## Порядок работы и критерии приёмки
- Каждую задачу — отдельным коммитом/PR с тестами. Команды: `./gradlew test` (unit),
  `./gradlew assembleDebug`. Перед правками читай соответствующие тесты — они фиксируют текущее поведение.
- Приёмка: все существующие тесты зелёные; новые тесты покрывают One-Euro, рефрактер,
  адаптивный порог и low-confidence hold; качество live-подсчёта проверено на синтетических
  сигналах через `PoseStream.externalSource` (генерируй траектории гири с шумом и пропусками).
- Не трогай UI кроме экранов настроек, куда добавляются новые опции (фильтр, модель, калибровка).
