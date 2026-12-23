package com.example.kbell.ui.teach

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.ai.ClipDraft
import com.example.kbell.ai.ClipPrompt
import com.example.kbell.ai.ClipRequest
import com.example.kbell.ai.ExerciseDraft
import com.example.kbell.ai.OpenAiCompatibleProvider
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.model.Sides
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.PoseFrame
import com.example.kbell.core.pose.SignalComputer
import com.example.kbell.core.recognition.MotionAnalyzer
import com.example.kbell.core.recognition.MotionFeatures
import com.example.kbell.data.AppSettings
import com.example.kbell.debug.SessionReport
import com.example.kbell.device.DebugSession
import com.example.kbell.device.FrameStills
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Teaches the app a new exercise: records a clip, has it analysed and saves what the user confirmed. */
class TeachViewModel(private val graph: AppGraph) : ViewModel() {
    enum class Stage {
        /** Getting into the frame. */
        READY,
        RECORDING,

        /** The clip is being analysed. */
        ANALYSING,

        /** The proposed exercise is shown for checking. */
        CONFIRM,
        SAVED,
    }

    data class UiState(
        val stage: Stage = Stage.READY,
        val secondsRecorded: Int = 0,
        val personVisible: Boolean = true,
        /** Camera or pose errors. */
        val error: String? = null,
        /** Why the last recording did not work, or why no model was used. */
        val note: String? = null,
        val draft: ExerciseDraft? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var settings: AppSettings? = null
    private var features: MotionFeatures? = null
    private val clip = ArrayList<BodySignals>()

    private var stills: FrameStills? = null
    private var collector: Job? = null
    private var recorder: Job? = null
    private var startedAtMs = 0L
    private var lastPersonAtMs = 0L
    private var stopRequested = false

    /** The debug record of the clip and of its analysis; null while the recording is off. */
    private var debugRecord: DebugSession? = null

    init {
        viewModelScope.launch { graph.settings.settings.collect { settings = it } }
        viewModelScope.launch { graph.poseStream.lastError.collect { message -> _ui.update { it.copy(error = message) } } }
    }

    fun startRecording() {
        if (_ui.value.stage != Stage.READY) return
        clip.clear()
        features = null
        stopRequested = false
        val sink = FrameStills()
        stills = sink
        graph.poseStream.frameSink = sink
        startedAtMs = SystemClock.elapsedRealtime()
        lastPersonAtMs = startedAtMs
        debugRecord = if (settings?.debugRecording == true) {
            graph.debug.begin("teach", System.currentTimeMillis(), startedAtMs).also { record ->
                val s = settings
                record.report(
                    listOf(
                        SessionReport.header(
                            "provider",
                            "url=${s?.providerBaseUrl} model=${s?.providerModel} images=${s?.providerSupportsImages} " +
                                "key=${if (s?.providerConfigured == true) "set" else "not set"}",
                        ),
                        SessionReport.header(
                            "source",
                            if (graph.poseStream.externalSource) "demo figure" else "camera",
                        ),
                    ),
                )
            }
        } else {
            null
        }
        _ui.update { it.copy(stage = Stage.RECORDING, secondsRecorded = 0, note = null, draft = null) }

        collector = viewModelScope.launch {
            graph.poseStream.frames.collect { frame -> onPoseFrame(frame) }
        }
        recorder = viewModelScope.launch {
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                val personVisible = SystemClock.elapsedRealtime() - lastPersonAtMs < PERSON_LOST_MS
                _ui.update { it.copy(secondsRecorded = (elapsed / 1000).toInt(), personVisible = personVisible) }
                val enough = elapsed >= MAX_RECORD_MS || stopRequested && elapsed >= MIN_RECORD_MS
                if (enough) break
                delay(200)
            }
            finishRecording()
        }
    }

    private fun onPoseFrame(frame: PoseFrame) {
        debugRecord?.skeleton(frame)
        if (frame.isEmpty) return
        val signals = SignalComputer.compute(frame) ?: return
        lastPersonAtMs = SystemClock.elapsedRealtime()
        clip += signals
    }

    /** Ends the recording early; it still lasts at least [MIN_RECORD_MS]. */
    fun stopRecording() {
        stopRequested = true
    }

    /** Throws the recording away and returns to getting into the frame. */
    fun discard() {
        logEvent("discarded")
        closeRecord()
        recorder?.cancel()
        recorder = null
        stopCollecting()
        stills?.discard()
        stills = null
        _ui.update { it.copy(stage = Stage.READY) }
    }

    private suspend fun finishRecording() {
        stopCollecting()
        _ui.update { it.copy(stage = Stage.ANALYSING) }
        val recorded = clip.toList()
        if (recorded.size < MIN_FRAMES) {
            logEvent("record", "too few frames with a person: ${recorded.size}")
            closeRecord()
            stills?.discard()
            stills = null
            _ui.update {
                it.copy(
                    stage = Stage.READY,
                    note = "В записи не видно человека. Встаньте в кадр целиком и покажите упражнение ещё раз.",
                )
            }
            return
        }

        features = MotionAnalyzer.analyse(recorded)
        val durationMs = recorded.last().timestampMs - recorded.first().timestampMs
        val images = try {
            stills?.finish().orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        } finally {
            stills = null
        }
        logEvent("record", "frames=${recorded.size} durationMs=$durationMs stills=${images.size}")
        features?.let { logEvent("features", it.toString()) }
        val summary = ClipPrompt.describe(features, recorded.size, durationMs)
        logEvent("summary", summary)
        debugRecord?.saveStills(images)

        val s = settings
        var draft: ExerciseDraft
        var note: String? = null
        if (s == null || !s.providerConfigured) {
            logEvent("model", "not used: no API key")
            draft = ClipDraft.fromClip(recorded)
            note = "Нейросеть не использовалась: в настройках нет ключа API. Счёт настроен по записи, " +
                "а название и мышцы заполните вручную."
        } else {
            try {
                val provider = OpenAiCompatibleProvider(
                    baseUrl = s.providerBaseUrl,
                    model = s.providerModel,
                    apiKey = s.providerKey,
                    acceptsImages = s.providerSupportsImages,
                )
                draft = ClipDraft.fromAnalysis(provider.analyse(ClipRequest(images, summary)), recorded)
                provider.lastExchange?.let { (sent, answer) ->
                    logEvent("request", sent)
                    logEvent("response", answer)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logEvent("error", e.message ?: e.javaClass.simpleName)
                draft = ClipDraft.fromClip(recorded)
                note = "Нейросеть не помогла: ${e.message}. Счёт настроен по записи, " +
                    "а название и мышцы заполните вручную."
            }
        }
        logEvent("draft", draft.toString())
        _ui.update { it.copy(stage = Stage.CONFIRM, draft = draft, note = note) }
    }

    private fun logEvent(kind: String, text: String = "") {
        val tMs = SystemClock.elapsedRealtime() - startedAtMs
        debugRecord?.report(listOf(SessionReport.event(tMs, kind, text)))
    }

    /** Ends the debug record; it is read again when the exercise is confirmed. */
    private fun closeRecord() {
        debugRecord?.close()
        debugRecord = null
    }

    /** Stops the camera feeding the clip. The recording job itself is left alone: it may be the caller. */
    private fun stopCollecting() {
        collector?.cancel()
        collector = null
        graph.poseStream.frameSink = null
    }

    /** Back from the proposed exercise to getting into the frame; an analysis still running is dropped. */
    fun showAgain() {
        logEvent("again")
        closeRecord()
        if (_ui.value.stage == Stage.ANALYSING) recorder?.cancel()
        _ui.update { it.copy(stage = Stage.READY, note = null, draft = null) }
    }

    fun save() {
        val draft = _ui.value.draft ?: return
        if (draft.name.isBlank()) return
        viewModelScope.launch {
            graph.repository.saveExercise(ClipDraft.toExercise(draft))
            logEvent("saved", "name=\"${draft.name}\"")
            closeRecord()
            _ui.update { it.copy(stage = Stage.SAVED) }
        }
    }

    fun setName(name: String) = edit { it.copy(name = name.take(MAX_NAME)) }

    fun setDescription(text: String) = edit { it.copy(description = text.take(MAX_TEXT)) }

    fun setMode(mode: CountingMode) = edit { draft ->
        // Counting by repetitions needs a rule; take it from whatever repeats in the clip.
        val rule = if (mode == CountingMode.REPS && draft.rule == null) {
            ClipDraft.ruleFor(features, features?.mostPeriodic()?.signal)
        } else {
            draft.rule
        }
        ClipDraft.recount(draft.copy(mode = mode, rule = rule), clip)
    }

    fun setSides(sides: Sides) = edit { ClipDraft.recount(it.copy(sides = sides), clip) }

    /** The exercise is done with the body alone, or with a bell again. */
    fun toggleNoEquipment() = edit { it.copy(noEquipment = !it.noEquipment) }

    /** Switches the counting signal; its thresholds are taken from the clip. */
    fun setSignal(signal: SignalId) = edit { ClipDraft.recount(it.copy(rule = ClipDraft.ruleFor(features, signal)), clip) }

    fun setThresholds(enter: Double, exit: Double) = edit { draft ->
        val rule = draft.rule ?: return@edit draft
        ClipDraft.recount(draft.copy(rule = rule.copy(enter = enter, exit = exit)), clip)
    }

    fun setTargetReps(reps: Int?) = edit { it.copy(targetReps = reps?.coerceIn(1, MAX_REPS)) }

    fun setWorkSeconds(seconds: Int) = edit { it.copy(workSeconds = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS)) }

    fun setRestSeconds(seconds: Int) = edit { it.copy(restSeconds = seconds.coerceIn(0, MAX_SECONDS)) }

    /** A muscle is either primary or secondary for an exercise, never both. */
    fun toggleMuscle(primary: Boolean, muscle: Muscle) = edit { draft ->
        if (primary) {
            draft.copy(
                primaryMuscles = draft.primaryMuscles.toggled(muscle),
                secondaryMuscles = draft.secondaryMuscles - muscle,
            )
        } else {
            draft.copy(
                secondaryMuscles = draft.secondaryMuscles.toggled(muscle),
                primaryMuscles = draft.primaryMuscles - muscle,
            )
        }
    }

    private fun List<Muscle>.toggled(muscle: Muscle): List<Muscle> =
        if (muscle in this) this - muscle else this + muscle

    private fun edit(transform: (ExerciseDraft) -> ExerciseDraft) {
        val draft = _ui.value.draft ?: return
        _ui.update { it.copy(draft = transform(draft)) }
    }

    override fun onCleared() {
        stopCollecting()
        stills?.discard()
        closeRecord()
    }

    companion object {
        const val MAX_RECORD_SECONDS = 12
        const val MIN_RECORD_MS = 3_000L
        const val MAX_RECORD_MS = MAX_RECORD_SECONDS * 1000L

        /** Skeleton frames that must have a person for a clip to be looked at. */
        const val MIN_FRAMES = 45
        private const val PERSON_LOST_MS = 1_500L
        private const val MAX_NAME = 80
        private const val MAX_TEXT = 600
        private const val MAX_REPS = 200
        private const val MIN_SECONDS = 10
        private const val MAX_SECONDS = 600
    }
}
