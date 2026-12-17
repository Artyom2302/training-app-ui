package com.example.kbell.core.recognition

import com.example.kbell.core.counting.SessionConfig
import com.example.kbell.core.counting.SessionEngine
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.pose.BodySignals

/**
 * Counts an exercise that has not been named yet.
 *
 * Every exercise of the catalog is counted in parallel while [ExerciseRecognizer] watches the
 * movement. Once the exercise is known, [adopt] hands over its engine with every repetition
 * made so far, and the others are dropped.
 */
class DetectingSession(
    catalog: List<Exercise>,
    configFor: (Exercise) -> SessionConfig,
    private val recognizer: ExerciseRecognizer = ExerciseRecognizer(catalog),
) {
    private val engines = catalog.associate { it.id to SessionEngine(it, configFor(it)) }

    /** The engine of the adopted exercise; null until then. */
    var engine: SessionEngine? = null
        private set

    val features: MotionFeatures? get() = recognizer.features

    /** Feeds a frame to the engines. Before the adoption it returns what the movement looks like. */
    fun onFrame(signals: BodySignals): Verdict? {
        val current = engine
        if (current != null) {
            current.onFrame(signals)
            return null
        }
        engines.values.forEach { it.onFrame(signals) }
        return recognizer.onFrame(signals)
    }

    /** Lets rests and pauses pass in every engine, so nothing is late after the adoption. */
    fun onTick(nowMs: Long) {
        val current = engine
        if (current != null) {
            current.onTick(nowMs)
        } else {
            engines.values.forEach { it.onTick(nowMs) }
        }
    }

    /** Takes the exercise as the one being performed. Returns false for an exercise outside the catalog. */
    fun adopt(exercise: Exercise): Boolean {
        if (engine != null) return engine?.exercise?.id == exercise.id
        val chosen = engines[exercise.id] ?: return false
        engine = chosen
        return true
    }
}
