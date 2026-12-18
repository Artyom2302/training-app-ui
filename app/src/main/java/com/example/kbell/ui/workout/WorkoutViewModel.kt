package com.example.kbell.ui.workout

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.core.counting.FinishedSet
import com.example.kbell.core.counting.SessionConfig
import com.example.kbell.core.counting.SessionEngine
import com.example.kbell.core.counting.SessionEvent
import com.example.kbell.core.counting.SessionSnapshot
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.Sides
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.PoseFrame
import com.example.kbell.core.pose.SignalComputer
import com.example.kbell.core.recognition.DetectingSession
import com.example.kbell.core.recognition.Verdict
import com.example.kbell.data.AppSettings
import com.example.kbell.data.ScreenOrientation
import com.example.kbell.debug.SessionJournal
import com.example.kbell.debug.SessionReport
import com.example.kbell.device.DebugSession
import com.example.kbell.ui.pick.PickViewModel
import com.example.kbell.workout.ExerciseGroup
import com.example.kbell.workout.ExerciseSelection
import com.example.kbell.workout.RecordedSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Runs one exercise: feeds pose frames to the counting engine and turns its events into screen state. */
class WorkoutViewModel(private val graph: AppGraph) : ViewModel() {
    enum class Stage {
        /** The person is getting into the frame. */
        PREP,

        /** Three seconds before the counting starts. */
        COUNTDOWN,

        /** The exercise was not chosen and is being recognised from the movement. */
        DETECTING,

        RUNNING,

        /** The exercise is over and the results are shown. */
        FINISH,
    }

    /** Values for the debug overlay. */
    data class DebugInfo(
        val signal: String,
        val value: String,
        val thresholds: String,
        val raw: String,
        val fps: Int,
    )

    /** The exercise of a chosen set that starts after this one. */
    data class NextExercise(val exerciseName: String, val weightKg: Int)

    data class UiState(
        val stage: Stage = Stage.PREP,
        val countdown: Int = 3,
        val exerciseName: String = "",
        val description: String = "",
        val mode: CountingMode = CountingMode.REPS,
        val weightKg: Int = 0,
        /** Where this exercise stands in the chosen set, like "2 из 5"; null for a single exercise. */
        val setProgress: String? = null,
        /** The next exercise of the chosen set; null when this is the last one or the set was not chosen. */
        val next: NextExercise? = null,
        /** True for one-arm exercises. */
        val unilateral: Boolean = false,
        /** Time mode: side of the round that starts next. */
        val nextSide: BodySide? = null,
        val snapshot: SessionSnapshot? = null,
        val personVisible: Boolean = true,
        val lastSpoken: String? = null,
        val debug: DebugInfo? = null,
        val error: String? = null,
        val sets: List<RecordedSet> = emptyList(),
        /** While the exercise is being recognised: what the movement looks like, best first. */
        val candidates: List<Exercise> = emptyList(),
        /** While the exercise is being recognised: why it could not be named. */
        val detectionNote: String? = null,
        /** The exercise is being recorded for a later look. */
        val debugRecording: Boolean = false,
        /** What the person says went wrong, for the debug record. */
        val debugNote: String = "",
    )

    private val voice = graph.voice

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var engine: SessionEngine? = null

    /** Counts every candidate in parallel while the exercise is still unnamed. */
    private var detecting: DetectingSession? = null
    private var catalog: Map<Long, Exercise> = emptyMap()
    private var selection: ExerciseSelection? = null
    private var config: SessionConfig? = null

    @Volatile
    private var settings: AppSettings? = null

    /** Rating by the monotonic start time of the set, which is how the engine identifies sets. */
    private val ratings = ConcurrentHashMap<Long, SetRating>()

    /** Engine times are monotonic; these two anchor them to wall-clock time for storage. */
    private var originElapsedMs = 0L
    private var originWallMs = 0L
    private var lastPersonAtMs = 0L

    /** The debug record of the exercise and the journal that words its lines; null when not recorded. */
    @Volatile
    private var recorder: DebugSession? = null
    private var journal: SessionJournal? = null
    private var lastVerdict: String? = null
    private var runners: Job? = null

    /**
     * The counting, the recognition and the clock of the exercise share their state and take turns
     * on this thread. It is not the thread of the interface: that one is busy drawing the skeleton,
     * and a counter waiting for it misses frames.
     */
    private val counting = Executors.newSingleThreadExecutor { Thread(it, "kbell-counting") }.asCoroutineDispatcher()

    init {
        val autoWeightKg = graph.session.autoWeightKg
        val selected = graph.session.selection
        if (autoWeightKg != null) prepareAuto(autoWeightKg) else selected?.let { prepare(it) }
        val position = graph.session.setPosition
        _ui.update {
            it.copy(
                setProgress = if (position > 0 && graph.session.setTotal > 1) "$position из ${graph.session.setTotal}" else null,
                next = graph.session.next?.toNext(),
            )
        }
        viewModelScope.launch {
            graph.settings.settings.collect { s ->
                settings = s
                _ui.update { it.copy(debugRecording = s.debugRecording) }
                if (!s.debugSignals) _ui.update { it.copy(debug = null) }
            }
        }
        viewModelScope.launch {
            graph.poseStream.lastError.collect { message ->
                _ui.update { it.copy(error = message) }
                if (message != null) logEvent("error", message)
            }
        }
    }

    private fun prepare(selected: ExerciseSelection) {
        if (engine != null || detecting != null) return
        viewModelScope.launch {
            val s = settings ?: graph.settings.settings.first().also { settings = it }
            val sessionEngine = SessionEngine(
                exercise = selected.exercise,
                config = SessionConfig(
                    pauseMs = s.pauseSeconds * 1000L,
                    restMs = s.restSeconds * 1000L,
                    targetReps = selected.targetReps,
                    workMs = selected.workSeconds * 1000L,
                    timedRestMs = selected.restSeconds * 1000L,
                    rounds = selected.rounds,
                ),
            )
            selection = selected
            config = sessionEngine.config
            engine = sessionEngine
            _ui.update {
                it.copy(
                    exerciseName = selected.exercise.name,
                    description = selected.exercise.description,
                    mode = selected.exercise.mode,
                    weightKg = selected.weightKg,
                    unilateral = selected.exercise.sides == Sides.UNILATERAL,
                    nextSide = sessionEngine.upcomingSide(),
                    snapshot = sessionEngine.snapshot(),
                )
            }
        }
    }

    /** The exercise will be recognised from the movement; every exercise that can be is counted. */
    private fun prepareAuto(weightKg: Int) {
        if (engine != null || detecting != null) return
        viewModelScope.launch {
            val s = settings ?: graph.settings.settings.first().also { settings = it }
            val exercises = graph.repository.exercises().filter { it.template != null }
            catalog = exercises.associateBy { it.id }
            detecting = DetectingSession(catalog = exercises, configFor = { baseConfig(s, it) })
            _ui.update {
                it.copy(
                    exerciseName = "Определение упражнения",
                    description = "Упражнение не выбрано: начните его делать, и оно будет названо по первым повторениям.",
                    weightKg = weightKg,
                )
            }
        }
    }

    /** Counting set-up of an exercise the user has not chosen: its own intervals, no target. */
    private fun baseConfig(s: AppSettings, exercise: Exercise) = SessionConfig(
        pauseMs = s.pauseSeconds * 1000L,
        restMs = s.restSeconds * 1000L,
        targetReps = null,
        workMs = exercise.workSeconds * 1000L,
        timedRestMs = exercise.restSeconds * 1000L,
        rounds = PickViewModel.DEFAULT_ROUNDS,
    )

    /** The person is in position: a three-second countdown, then the counting starts. */
    fun startCountdown() {
        if (engine == null && detecting == null) return
        if (_ui.value.stage != Stage.PREP) return
        originElapsedMs = SystemClock.elapsedRealtime()
        originWallMs = System.currentTimeMillis()
        graph.session.begin()
        startRecording()
        journal?.let { recorder?.report(listOf(it.event(originElapsedMs, "stage", "countdown"))) }

        runners = count {
            for (n in 3 downTo 1) {
                _ui.update { it.copy(stage = Stage.COUNTDOWN, countdown = n) }
                voice.speak(n.toString(), flush = true)
                delay(1_000)
            }
            val auto = detecting != null
            // Nothing is announced until the exercise has been named.
            if (!auto && engine?.exercise?.mode == CountingMode.REPS) voice.speak("Старт", flush = true)
            _ui.update { it.copy(stage = if (auto) Stage.DETECTING else Stage.RUNNING, snapshot = engine?.snapshot()) }
            logEvent("stage", if (auto) "detecting" else "running")
            if (!auto) logExercise()

            launch { graph.poseStream.frames.collect { frame -> onPoseFrame(frame) } }
            launch {
                while (isActive) {
                    tick()
                    delay(250)
                }
            }
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    /** Runs [block] on the counting thread, the only one allowed to touch the engine and its state. */
    private fun count(block: suspend CoroutineScope.() -> Unit) = viewModelScope.launch(counting, block = block)

    private fun onPoseFrame(frame: PoseFrame) {
        recorder?.skeleton(frame)
        val signals = if (frame.isEmpty) null else SignalComputer.compute(frame)
        if (signals == null) {
            logFrame(frame, null)
            if (now() - lastPersonAtMs > PERSON_LOST_MS) setPersonVisible(false)
            return
        }
        lastPersonAtMs = now()
        setPersonVisible(true)
        val session = detecting
        if (session != null) {
            handleVerdict(session.onFrame(signals))
        } else {
            handle(engine?.onFrame(signals) ?: return)
        }
        logFrame(frame, signals)
    }

    private fun setPersonVisible(visible: Boolean) {
        if (_ui.value.personVisible != visible) _ui.update { it.copy(personVisible = visible) }
    }

    private fun tick() {
        detecting?.onTick(now())
        val sessionEngine = engine ?: return
        handle(sessionEngine.onTick(now()))
        updateDebug(sessionEngine)
    }

    private fun handleVerdict(verdict: Verdict?) {
        logVerdict(verdict)
        when (verdict) {
            null, Verdict.Waiting -> setDetection(candidates = emptyList(), note = null)
            is Verdict.Matched -> adopt(verdict.exercise.id)
            is Verdict.Unsure -> setDetection(candidates = verdict.candidates.map { it.exercise }, note = null)
            Verdict.Unknown -> setDetection(
                candidates = emptyList(),
                note = "Не узнал упражнение. Выберите его из списка или покажите образец на камеру.",
            )
        }
    }

    private fun setDetection(candidates: List<Exercise>, note: String?) {
        val current = _ui.value
        if (current.candidates == candidates && current.detectionNote == note) return
        _ui.update { it.copy(candidates = candidates, detectionNote = note) }
    }

    /** Takes a candidate offered on the screen as the exercise being performed. */
    fun chooseCandidate(exerciseId: Long) = count { adopt(exerciseId) }

    private fun adopt(exerciseId: Long) {
        val session = detecting ?: return
        val exercise = catalog[exerciseId] ?: return
        if (!session.adopt(exercise)) return
        val sessionEngine = session.engine ?: return

        val selected = ExerciseSelection(
            exercise = exercise,
            weightKg = _ui.value.weightKg,
            workSeconds = exercise.workSeconds,
            restSeconds = exercise.restSeconds,
            rounds = PickViewModel.DEFAULT_ROUNDS,
        )
        graph.session.choose(selected)
        selection = selected
        engine = sessionEngine
        detecting = null
        _ui.update {
            it.copy(
                stage = Stage.RUNNING,
                exerciseName = exercise.name,
                description = exercise.description,
                mode = exercise.mode,
                unilateral = exercise.sides == Sides.UNILATERAL,
                nextSide = sessionEngine.upcomingSide(),
                snapshot = sessionEngine.snapshot(),
                candidates = emptyList(),
                detectionNote = null,
                // A set may have closed while the exercise was still unnamed.
                sets = sessionEngine.sets.map(::toRecorded),
            )
        }
        logEvent(
            "adopt",
            "id=${exercise.id} by=${if (lastVerdict?.startsWith("matched") == true) "match" else "user"} " +
                "reps=${sessionEngine.totalReps} sets=${sessionEngine.sets.size}",
        )
        logExercise()

        voice.speak("Узнал: ${exercise.name}", flush = true)
        if (exercise.mode == CountingMode.REPS) {
            val reps = sessionEngine.totalReps
            if (reps > 0) voice.speak("Повторений: $reps${sideSuffix(sessionEngine.snapshot().side)}")
        } else {
            voice.speak("Нажмите старт, когда будете готовы")
        }
    }

    private fun sideSuffix(side: BodySide?) = side?.let { "${it.label} сторона" }?.let { ", $it" } ?: ""

    private fun handle(events: List<SessionEvent>) {
        for (event in events) {
            when (event) {
                is SessionEvent.Speech -> {
                    voice.speak(event.text, event.flush)
                    _ui.update { it.copy(lastSpoken = event.text) }
                    logEvent("say", event.text)
                }

                is SessionEvent.State -> _ui.update { it.copy(snapshot = event.snapshot) }

                is SessionEvent.SetClosed -> {
                    recordSet(event.set)
                    val set = event.set
                    logEvent(
                        "set",
                        "n=${set.setNumber} side=${set.side?.name ?: "-"} reps=${set.reps} kind=${set.kind} " +
                            "start=${set.startedAtMs - originElapsedMs} end=${set.endedAtMs - originElapsedMs}",
                    )
                }

                SessionEvent.RestFinished -> logEvent("rest_finished")
                SessionEvent.AllRoundsDone -> logEvent("all_rounds_done")

                SessionEvent.RepRefused -> {
                    val signals = engine?.lastSignals
                    logEvent(
                        "refused",
                        "value=${fixed(1, engine?.lastSample?.value)} wristL=${fixed(2, signals?.leftWristHeight)} " +
                            "wristR=${fixed(2, signals?.rightWristHeight)}",
                    )
                }

                is SessionEvent.StrayRep -> logEvent("stray", "set=${event.setNumber}")
            }
        }
    }

    private fun fixed(decimals: Int, value: Double?): String =
        value?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: "-"

    /** The exercise being counted and how; the record follows its rule from now on. */
    private fun logExercise() {
        val sessionEngine = engine ?: return
        val exercise = sessionEngine.exercise
        val sessionConfig = sessionEngine.config
        journal?.rule = exercise.rule
        journal?.unilateral = exercise.sides == Sides.UNILATERAL
        val rule = exercise.rule
            ?.let { "signal=${it.signal} enter=${it.enter} exit=${it.exit} bellAtChest=${it.bellAtChest}" }
            ?: "signal=-"
        logEvent(
            "exercise",
            "id=${exercise.id} name=\"${exercise.name}\" mode=${exercise.mode} sides=${exercise.sides} $rule " +
                "pauseMs=${sessionConfig.pauseMs} restMs=${sessionConfig.restMs} targetReps=${sessionConfig.targetReps} " +
                "workMs=${sessionConfig.workMs} timedRestMs=${sessionConfig.timedRestMs} rounds=${sessionConfig.rounds}",
        )
    }

    /** Begins the debug record of the exercise; nothing is recorded while the setting is off. */
    private fun startRecording() {
        val s = settings ?: return
        if (!s.debugRecording) return
        val record = graph.debug.begin("workout", originWallMs, originElapsedMs)
        recorder = record
        // The camera hands its frames to the record for the stills, unless a clip is being recorded.
        if (graph.poseStream.frameSink == null) graph.poseStream.frameSink = record
        val j = SessionJournal(originElapsedMs).also { journal = it }
        val chosen = selection
        record.report(
            j.legend() + listOf(
                SessionReport.header("source", if (graph.poseStream.externalSource) "demo figure" else "camera"),
                SessionReport.header(
                    "settings",
                    "poseModel=${s.model} frontCamera=${s.frontCamera} " +
                        "landscape=${s.screenOrientation == ScreenOrientation.LANDSCAPE} " +
                        "pauseMs=${s.pauseSeconds * 1000} restMs=${s.restSeconds * 1000} debugSignals=${s.debugSignals}",
                ),
                SessionReport.header(
                    "selection",
                    if (chosen == null) {
                        "by movement weightKg=${_ui.value.weightKg}"
                    } else {
                        "chosen id=${chosen.exercise.id} weightKg=${chosen.weightKg} targetReps=${chosen.targetReps}"
                    },
                ),
            ),
        )
    }

    private fun logEvent(kind: String, text: String = "") {
        val j = journal ?: return
        recorder?.report(listOf(j.event(now(), kind, text)))
    }

    private fun logFrame(frame: PoseFrame, signals: BodySignals?) {
        val j = journal ?: return
        recorder?.report(
            j.frame(
                atMs = frame.timestampMs,
                width = frame.imageWidth,
                height = frame.imageHeight,
                signals = signals,
                engine = engine.takeIf { detecting == null },
                stage = if (detecting != null) 'D' else 'R',
                fps = graph.poseStream.fps.roundToInt(),
            ),
        )
    }

    /** A new verdict of the recognition, with the features it was drawn from. */
    private fun logVerdict(verdict: Verdict?) {
        val text = when (verdict) {
            null, Verdict.Waiting -> "waiting"
            is Verdict.Matched -> "matched id=${verdict.exercise.id} score=${fmt(verdict.score)}"
            is Verdict.Unsure -> "unsure " + verdict.candidates.joinToString("; ") { "id=${it.exercise.id} score=${fmt(it.score)}" }
            Verdict.Unknown -> "unknown"
        }
        if (text == lastVerdict) return
        lastVerdict = text
        val j = journal ?: return
        recorder?.report(
            listOf(j.event(now(), "verdict", text)) +
                detecting?.features?.let { listOf(j.event(now(), "features", it.toString())) }.orEmpty(),
        )
    }

    private fun recordSet(set: FinishedSet) {
        _ui.update { it.copy(sets = it.sets + toRecorded(set)) }
    }

    private fun toRecorded(set: FinishedSet) = RecordedSet(
        setNumber = set.setNumber,
        side = set.side,
        kind = set.kind,
        reps = set.reps,
        durationMs = set.durationMs,
        startedAtMs = toWallClock(set.startedAtMs),
        endedAtMs = toWallClock(set.endedAtMs),
        rating = ratings[set.startedAtMs],
    )

    private fun toWallClock(elapsedMs: Long) = originWallMs + (elapsedMs - originElapsedMs)

    private fun toElapsed(wallMs: Long) = wallMs - originWallMs + originElapsedMs

    /** Time mode: starts the countdown of the first round. */
    fun startRounds() {
        count {
            logEvent("action", "start_rounds")
            engine?.let { handle(it.startRounds(now())) }
        }
    }

    /** Time mode: ends the rest and starts the countdown of the next round. */
    fun skipRest() {
        count {
            logEvent("action", "skip_rest")
            engine?.let { handle(it.skipRest(now())) }
        }
    }

    /** Time mode: swaps the side of the rounds that have not started yet. */
    fun toggleNextSide() {
        count {
            logEvent("action", "toggle_side")
            engine?.toggleNextSide()
            _ui.update { it.copy(nextSide = engine?.upcomingSide()) }
        }
    }

    /** Sets or clears the rating of a finished set, by its index in [UiState.sets]. */
    fun rate(setIndex: Int, rating: SetRating?) {
        val sets = _ui.value.sets
        val set = sets.getOrNull(setIndex) ?: return
        val key = toElapsed(set.startedAtMs)
        if (rating == null) ratings.remove(key) else ratings[key] = rating
        _ui.update { it.copy(sets = sets.mapIndexed { i, r -> if (i == setIndex) r.copy(rating = rating) else r }) }
        logEvent("action", "rate set=${setIndex + 1} rating=${rating?.name ?: "-"}")
    }

    /** The person's own account of the exercise, kept with the debug record. */
    fun setDebugNote(text: String) {
        _ui.update { it.copy(debugNote = text.take(MAX_DEBUG_NOTE)) }
    }

    fun finishExercise() {
        count {
            val sessionEngine = engine ?: return@count
            if (_ui.value.stage != Stage.RUNNING) return@count
            runners?.cancel()
            handle(sessionEngine.finish(now()))
            logEvent("action", "finish")
            _ui.value.sets.forEachIndexed { index, set ->
                logEvent("result", "set=${index + 1} side=${set.side?.name ?: "-"} reps=${set.reps} rating=${set.rating?.name ?: "-"}")
            }
            // The record stays open for the ratings and the note on the results; it ends with the screen.
            if (graph.poseStream.frameSink === recorder) graph.poseStream.frameSink = null
            recorder?.flush()
            voice.stop()
            _ui.update { it.copy(stage = Stage.FINISH, debug = null) }
        }
    }

    /** Adds the exercise to the workout in progress. Returns false when nothing was done. */
    fun commitToWorkout(): Boolean {
        logEvent("action", "leave note=\"${_ui.value.debugNote.trim()}\"")
        val selected = selection ?: return false
        val sets = _ui.value.sets
        if (sets.isEmpty()) return false
        graph.session.add(ExerciseGroup(selected.exercise, selected.weightKg, sets))
        return true
    }

    /** The next exercise of the set will not be done; the one after it follows this exercise. */
    fun skipNext() {
        logEvent("action", "skip_next")
        graph.session.skipNext()
        _ui.update { it.copy(next = graph.session.next?.toNext()) }
    }

    private fun ExerciseSelection.toNext() = NextExercise(exercise.name, weightKg)

    private fun updateDebug(sessionEngine: SessionEngine) {
        if (settings?.debugSignals != true) return
        val rule = sessionEngine.exercise.rule
        val sample = sessionEngine.lastSample
        val s = sessionEngine.lastSignals
        _ui.update {
            it.copy(
                debug = DebugInfo(
                    signal = rule?.signal?.label ?: "нет сигнала",
                    value = sample?.value?.let(::fmt) ?: "—",
                    thresholds = rule?.let { "${fmt(it.enter)} → ${fmt(it.exit)}" } ?: "—",
                    raw = if (s == null) {
                        "—"
                    } else {
                        "запястье Л ${fmt(s.leftWristHeight)} / П ${fmt(s.rightWristHeight)} · " +
                            "колено ${fmt(s.leftKneeAngle)}° · " +
                            "локоть Л ${fmt(s.leftElbowAngle)}° / П ${fmt(s.rightElbowAngle)}° · " +
                            "таз ${fmt(s.hipHeight)} · ${s.posture.name.lowercase(Locale.ROOT)}"
                    },
                    fps = graph.poseStream.fps.roundToInt(),
                ),
            )
        }
    }

    private fun fmt(v: Double) = String.format(Locale.ROOT, "%.2f", v)

    override fun onCleared() {
        // The camera must not hand frames to a record that is closed.
        if (graph.poseStream.frameSink === recorder) graph.poseStream.frameSink = null
        recorder?.close()
        // Left before the exercise was over, as with "back" at the framing: the exercise has not
        // been done, so it takes its place at the head of the set again.
        if (_ui.value.stage != Stage.FINISH) graph.session.putBack()
        counting.close()
    }

    private companion object {
        /** Silence from the camera before the screen says the person is gone. */
        const val PERSON_LOST_MS = 2_000L
        const val MAX_DEBUG_NOTE = 500
    }
}
