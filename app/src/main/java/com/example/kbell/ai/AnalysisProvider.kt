package com.example.kbell.ai

import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.Sides
import com.example.kbell.core.model.SignalId

/** What is sent to the model about a clip: a few stills and what the skeleton measured. */
class ClipRequest(
    /** Camera frames in chronological order, JPEG. */
    val images: List<ByteArray>,
    /** Description of the movement for the model, in Russian. */
    val motionSummary: String,
)

/** The exercise as the model understood it from the clip. The names are the JSON contract. */
data class ClipAnalysis(
    val name: String,
    val description: String,
    /** How the body moves through one repetition, in a couple of sentences. */
    val pattern: String,
    val primaryMuscles: List<Muscle>,
    val secondaryMuscles: List<Muscle>,
    val sides: Sides,
    val mode: CountingMode,
    val signal: SignalId?,
    /** Repetitions the model saw in the stills; 0 when it could not tell. */
    val expectedReps: Int,
    val targetReps: Int?,
    val workSeconds: Int,
    val restSeconds: Int,
)

/** A model service that names an exercise from a short clip. */
interface AnalysisProvider {
    /** Throws [ProviderException] with a message for the user when the clip cannot be analysed. */
    suspend fun analyse(request: ClipRequest): ClipAnalysis
}

/** A model service that answers a text question with text. */
interface TextModel {
    /** Throws [ProviderException] with a message for the user when there is no answer. */
    suspend fun ask(system: String, user: String): String
}

class ProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)
