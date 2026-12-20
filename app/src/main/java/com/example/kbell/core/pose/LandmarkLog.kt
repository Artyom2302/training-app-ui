package com.example.kbell.core.pose

import java.util.Locale

/**
 * Text form of a pose frame for the debug landmark log. One line per frame:
 * timestamp, width and height, then six numbers per landmark (world x y z, image x y z).
 * Numbers are rounded to four decimals, so a line is about a kilobyte.
 */
object LandmarkLog {
    /** How a line reads, for the head of a file. */
    const val FORMAT = "skeleton.txt: timestamp width height, then for each of the 33 landmarks " +
        "world x y z image x y z; world in metres from between the hips, image in image heights; " +
        "then v and 33 visibility values of 0..1"

    private const val VALUES_PER_LANDMARK = 6

    fun encode(frame: PoseFrame): String {
        val sb = StringBuilder(33 * VALUES_PER_LANDMARK * 7 + 32 + 33 * 5 + 2)
        sb.append(frame.timestampMs).append(' ').append(frame.imageWidth).append(' ').append(frame.imageHeight)
        for (i in 0 until PoseFrame.COUNT) {
            val w = frame.world.getOrNull(i)
            val p = frame.image.getOrNull(i)
            val x = w?.x ?: p?.x ?: 0f
            val y = w?.y ?: p?.y ?: 0f
            val z = w?.z ?: p?.z ?: 0f
            sb.append(' ').append(fmt(x)).append(' ').append(fmt(y)).append(' ').append(fmt(z))
            sb.append(' ').append(fmt(p?.x ?: 0f)).append(' ').append(fmt(p?.y ?: 0f)).append(' ').append(fmt(p?.z ?: 0f))
        }
        // Visibility comes last, so the coordinates stay where a reader that ignores it looks for them.
        if (frame.visibility.size == PoseFrame.COUNT) {
            sb.append(" v")
            for (v in frame.visibility) sb.append(' ').append(String.format(Locale.ROOT, "%.2f", v))
        }
        return sb.toString()
    }

    /** Parses one line written by [encode]; null for blank or damaged lines. */
    fun decode(line: String): PoseFrame? {
        val parts = line.trim().split(' ').filter { it.isNotEmpty() }
        val coordinates = 3 + PoseFrame.COUNT * VALUES_PER_LANDMARK
        if (parts.size < coordinates) return null
        return try {
            val timestampMs = parts[0].toLong()
            val width = parts[1].toInt()
            val height = parts[2].toInt()
            val world = ArrayList<Pt>(PoseFrame.COUNT)
            val image = ArrayList<Pt>(PoseFrame.COUNT)
            for (i in 0 until PoseFrame.COUNT) {
                val base = 3 + i * VALUES_PER_LANDMARK
                world += Pt(parts[base].toFloat(), parts[base + 1].toFloat(), parts[base + 2].toFloat())
                image += Pt(parts[base + 3].toFloat(), parts[base + 4].toFloat(), parts[base + 5].toFloat())
            }
            PoseFrame(timestampMs, world, image, width, height, visibilityOf(parts, coordinates))
        } catch (e: NumberFormatException) {
            null
        }
    }

    /** The visibility block of a line, when it is there and whole; its damage costs only itself. */
    private fun visibilityOf(parts: List<String>, coordinates: Int): List<Float> {
        if (parts.size < coordinates + 1 + PoseFrame.COUNT || parts[coordinates] != "v") return emptyList()
        return try {
            List(PoseFrame.COUNT) { i -> parts[coordinates + 1 + i].toFloat() }
        } catch (e: NumberFormatException) {
            emptyList()
        }
    }

    private fun fmt(v: Float): String = String.format(Locale.ROOT, "%.4f", v)
}
