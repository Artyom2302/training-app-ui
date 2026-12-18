package com.example.kbell.core.counting

import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalFeedTest {
    private val squat = RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0, bellAtChest = true)
    private val FRAME_MS = 33L

    private fun signals(tMs: Long, leftWrist: Double, rightWrist: Double = leftWrist) = BodySignals(
        timestampMs = tMs,
        leftWristHeight = leftWrist,
        rightWristHeight = rightWrist,
        leftKneeAngle = 170.0,
        rightKneeAngle = 170.0,
        leftElbowAngle = 170.0,
        rightElbowAngle = 170.0,
        hipHeight = 1.7,
        torsoLength = 0.5,
        posture = Posture.UPRIGHT,
        ankleSpread = 0.7,
    )

    /** Gives the feed a second of frames with the given wrists and returns the last sample. */
    private fun second(feed: SignalFeed, startMs: Long, leftWrist: Double, rightWrist: Double = leftWrist): Sample {
        var last: Sample? = null
        var t = startMs
        repeat((1_000 / FRAME_MS).toInt()) {
            val smoothed = feed.update(signals(t, leftWrist, rightWrist))
            last = feed.sample(squat, false, smoothed)
            t += FRAME_MS
        }
        return last!!
    }

    @Test
    fun `the bell is at the chest while both wrists are high`() {
        val feed = SignalFeed()
        assertTrue(second(feed, 0, leftWrist = 0.9, rightWrist = 0.8).held)
        assertFalse(second(feed, 1_000, leftWrist = 0.1, rightWrist = 0.2).held)
    }

    @Test
    fun `one low hand is not the bell at the chest`() {
        val feed = SignalFeed()
        assertFalse(second(feed, 0, leftWrist = 0.9, rightWrist = 0.1).held)
    }

    @Test
    fun `a wrist that dips for a frame at the top of a repetition does not refuse it`() {
        val feed = SignalFeed()
        second(feed, 0, 0.9)

        val dip = feed.update(signals(1_000, 0.1))
        assertTrue(feed.sample(squat, false, dip).held)

        // Half a second low: no longer held.
        assertFalse(second(feed, 1_033, 0.1).held)
    }
}
