package com.example.kbell.core.model

import com.example.kbell.core.pose.Posture
import kotlinx.serialization.Serializable

/**
 * Whether a movement drives both arms at once, one at a time, or neither, as seen in a
 * recording. [NONE] is never stored in a template: it means the wrists barely moved.
 */
@Serializable
enum class Arms { BOTH, ONE, NONE }

/**
 * What a few repetitions of an exercise look like in body signals. It lets the app recognise
 * the exercise from the camera before the user has chosen it.
 *
 * Heights are in torso lengths relative to the hips, angles in degrees. A null field means the
 * feature is not characteristic of the exercise and is ignored when comparing. Exercises that
 * are counted by time have no [signal] and are recognised by their [posture] alone.
 */
@Serializable
data class MotionTemplate(
    val signal: SignalId? = null,
    /** Working extreme of the signal: the low point of a swing, the bent knee of a squat. */
    val low: Double? = null,
    /** The opposite extreme. */
    val high: Double? = null,
    val arms: Arms? = null,
    /** Posture kept during most of the movement. */
    val posture: Posture? = null,
    /** Smallest and largest angle of the working arm's elbow. */
    val elbowMin: Double? = null,
    val elbowMax: Double? = null,
    /** Widest distance between the ankles during the movement, in torso lengths. */
    val ankleSpread: Double? = null,
)
