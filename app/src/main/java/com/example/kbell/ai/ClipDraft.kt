package com.example.kbell.ai

import com.example.kbell.core.counting.RepCounter
import com.example.kbell.core.counting.SignalFeed
import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.MotionTemplate
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.Sides
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.recognition.ExerciseRecognizer
import com.example.kbell.core.recognition.MotionAnalyzer
import com.example.kbell.core.recognition.MotionFeatures
import com.example.kbell.core.recognition.channelFor
import kotlin.math.abs
import kotlin.math.roundToInt

/** An exercise as proposed after its clip was shown, before the user confirms it. */
data class ExerciseDraft(
    val name: String,
    val description: String,
    val mode: CountingMode,
    val sides: Sides,
    val primaryMuscles: List<Muscle>,
    val secondaryMuscles: List<Muscle>,
    val rule: RepRule?,
    val targetReps: Int?,
    val workSeconds: Int,
    val restSeconds: Int,
    /** How the clip looked, so the exercise is later recognised from its movement. */
    val template: MotionTemplate,
    /** Repetitions the counter sees in the clip with [rule]. */
    val countedReps: Int = 0,
    /** Repetitions the model expected to see; null when no model was used or it could not tell. */
    val expectedReps: Int? = null,
    /** Set when the count in the clip does not match what was expected. */
    val warning: String? = null,
    /** True for an exercise done with the body alone: no kettlebell is chosen for it. */
    val noEquipment: Boolean = false,
)

/**
 * Builds an [ExerciseDraft] from a recorded clip, with or without a model's opinion, and checks
 * on the device that the counting rule really counts the clip.
 */
object ClipDraft {
    /** Difference between counted and expected repetitions that is still accepted. */
    const val TOLERANCE = 1
    const val DEFAULT_TARGET_REPS = 10
    private const val MIN_RANGE = 0.01

    /** The model's exercise, with its signal replaced when the clip does not repeat that way. */
    fun fromAnalysis(analysis: ClipAnalysis, clip: List<BodySignals>): ExerciseDraft {
        val features = MotionAnalyzer.analyse(clip)
        val timed = analysis.mode == CountingMode.TIME || analysis.signal == null
        val base = ExerciseDraft(
            name = analysis.name,
            description = analysis.description,
            mode = if (timed) CountingMode.TIME else CountingMode.REPS,
            sides = analysis.sides,
            primaryMuscles = analysis.primaryMuscles,
            secondaryMuscles = analysis.secondaryMuscles,
            rule = null,
            targetReps = analysis.targetReps,
            workSeconds = analysis.workSeconds,
            restSeconds = analysis.restSeconds,
            template = template(features, if (timed) null else analysis.signal),
            expectedReps = analysis.expectedReps.takeIf { it > 0 },
        )
        val signal = analysis.signal ?: return base
        if (timed) return base

        val unilateral = analysis.sides == Sides.UNILATERAL
        val rule = ruleFor(features, signal)
        val counted = countReps(clip, rule, unilateral)
        val expected = base.expectedReps
        if (expected == null || abs(counted - expected) <= TOLERANCE) return base.copy(rule = rule, countedReps = counted)

        // The clip does not repeat the way the model saw it. Another signal may: try them all,
        // the one closest to the expected count wins, the most periodic one breaks a tie.
        val others = SignalId.entries.filter { it != signal }
            .map { other -> other to countReps(clip, ruleFor(features, other), unilateral) }
            .sortedBy { (other, count) -> abs(count - expected) * 1000 - cyclesOf(features, other) }
        val (best, bestCount) = others.first()
        if (abs(bestCount - expected) <= TOLERANCE) {
            return base.copy(
                rule = ruleFor(features, best),
                countedReps = bestCount,
                warning = "Нейросеть ожидала $expected повторений, а её сигнал «${signal.label}» даёт на записи $counted. " +
                    "Поэтому взят сигнал «${best.label}»: на записи $bestCount. Проверьте перед сохранением.",
            )
        }

        // Nothing counts the clip the way the model saw it. Keep its signal when it counts at all.
        if (counted > 0) {
            return base.copy(
                rule = rule,
                countedReps = counted,
                warning = "Нейросеть ожидала $expected повторений, а счётчик видит $counted на записи. " +
                    "Проверьте сигнал и пороги.",
            )
        }
        val periodic = features?.mostPeriodic()?.signal
        val periodicRule = ruleFor(features, periodic)
        return base.copy(
            rule = periodicRule,
            countedReps = countReps(clip, periodicRule, unilateral),
            warning = "Сигнал «${signal.label}» не даёт повторений на записи. " +
                "Взят сигнал «${periodic?.label ?: "—"}». Проверьте перед сохранением.",
        )
    }

    private fun cyclesOf(features: MotionFeatures?, signal: SignalId): Int =
        features?.channels?.get(channelFor(signal, features))?.cycles ?: 0

    /** Without a model the clip alone gives the counting rule; the name and the muscles are up to the user. */
    fun fromClip(clip: List<BodySignals>): ExerciseDraft {
        val features = MotionAnalyzer.analyse(clip)
        val signal = features?.mostPeriodic()?.signal
        val rule = ruleFor(features, signal)
        val unilateral = features?.arms == Arms.ONE
        return ExerciseDraft(
            name = "",
            description = "",
            mode = if (rule == null) CountingMode.TIME else CountingMode.REPS,
            sides = if (unilateral) Sides.UNILATERAL else Sides.BILATERAL,
            primaryMuscles = emptyList(),
            secondaryMuscles = emptyList(),
            rule = rule,
            targetReps = DEFAULT_TARGET_REPS,
            workSeconds = ClipAnalysisParser.DEFAULT_WORK_SECONDS,
            restSeconds = ClipAnalysisParser.DEFAULT_REST_SECONDS,
            template = template(features, signal),
            countedReps = rule?.let { countReps(clip, it, unilateral) } ?: 0,
            warning = if (rule == null) "В записи не видно повторений: упражнение будет считаться по времени." else null,
        )
    }

    /** Recounts the clip after the user changed the rule or the sides of the draft. */
    fun recount(draft: ExerciseDraft, clip: List<BodySignals>): ExerciseDraft {
        val rule = draft.rule ?: return draft.copy(countedReps = 0)
        return draft.copy(countedReps = countReps(clip, rule, draft.sides == Sides.UNILATERAL))
    }

    /**
     * The counting rule for a signal: a repetition is counted a third of the way from each end
     * of the movement, as with the built-in exercises. Null when the signal does not move.
     */
    fun ruleFor(features: MotionFeatures?, signal: SignalId?): RepRule? {
        val wanted = signal ?: return null
        val stat = features?.channels?.get(channelFor(wanted, features)) ?: return null
        if (stat.range <= MIN_RANGE) return null
        val angle = wanted == SignalId.KNEE_ANGLE || wanted == SignalId.ELBOW_ANGLE
        fun rounded(v: Double) = if (angle) v.roundToInt().toDouble() else (v * 100).roundToInt() / 100.0
        val third = stat.range / 3
        return RepRule(wanted, enter = rounded(stat.low + third), exit = rounded(stat.high - third))
    }

    /** Runs the same counter the workout uses over the signals of a clip. */
    fun countReps(clip: List<BodySignals>, rule: RepRule?, unilateral: Boolean): Int {
        if (rule == null) return 0
        val feed = SignalFeed()
        val counter = RepCounter(rule)
        var reps = 0
        for (s in clip) {
            val sample = feed.sample(rule, unilateral, feed.update(s)) ?: continue
            if (counter.process(sample.value, s.timestampMs)) reps++
        }
        return reps
    }

    /** The library entry of a confirmed draft. The id is 0, so storing it generates a new one. */
    fun toExercise(draft: ExerciseDraft): Exercise = Exercise(
        id = 0,
        name = draft.name.trim(),
        description = draft.description.trim(),
        mode = draft.mode,
        sides = draft.sides,
        primaryMuscles = draft.primaryMuscles,
        secondaryMuscles = draft.secondaryMuscles,
        rule = if (draft.mode == CountingMode.REPS) draft.rule else null,
        workSeconds = draft.workSeconds,
        restSeconds = draft.restSeconds,
        nextStepExerciseId = null,
        builtIn = false,
        template = draft.template,
        noEquipment = draft.noEquipment,
    )

    private fun template(features: MotionFeatures?, signal: SignalId?): MotionTemplate =
        features?.let { ExerciseRecognizer.templateOf(it, signal) } ?: MotionTemplate()
}
