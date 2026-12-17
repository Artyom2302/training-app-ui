package com.example.kbell.core.pose

/**
 * Text form of a pose frame for the debug landmark log. One line per frame:
 * timestamp, width and height, then six numbers per landmark (world x y z, image x y z).
 * Numbers are rounded to four decimals, so a line is about a kilobyte.
 */
object LandmarkLog {
    /** How a line reads, for the head of a file. */
    const val FORMAT = "skeleton.txt: timestamp width height, then for each of the 33 landmarks " +
        "world x y z image x y z; world in metres from between the hips, image in image heights"

    private const val VALUES_PER_LANDMARK = 6

    fun encode(frame: PoseFrame): String {
        val sb = StringBuilder(33 * VALUES_PER_LANDMARK * 7 + 32)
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
        return sb.toString()
    }

    /** Parses one line written by [encode]; null for blank or damaged lines. */
    fun decode(line: String): PoseFrame? {
        val parts = line.trim().split(' ').filter { it.isNotEmpty() }
        if (parts.size < 3 + PoseFrame.COUNT * VALUES_PER_LANDMARK) return null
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
            PoseFrame(timestampMs, world, image, width, height)
        } catch (e: NumberFormatException) {
            null
        }
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.ROOT, "%.4f", v)
}
