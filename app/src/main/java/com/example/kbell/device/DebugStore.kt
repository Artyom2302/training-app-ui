package com.example.kbell.device

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.example.kbell.core.pose.LandmarkLog
import com.example.kbell.core.pose.PoseFrame
import com.example.kbell.debug.SessionReport
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Debug records of the app on the phone, one folder per exercise session. A record shows what the
 * camera saw, what the app decided and what it said, so that a mistake can be looked into without
 * the phone. Nothing leaves the phone unless the user sends a record.
 */
class DebugStore(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "debug")

    /** The newest record, or null when there is none. */
    fun latest(): File? = records().maxByOrNull { it.name }

    /**
     * Starts a record named by its time and [kind], with the lines every record begins with. The
     * records of the same kind beyond the newest [KEPT_RECORDS] are deleted; the kinds count
     * separately, so a short question to the model never pushes out a recorded exercise.
     * [originElapsedMs] is the reading of the engine clock that the record counts its times from.
     */
    fun begin(kind: String, wallMs: Long, originElapsedMs: Long): DebugSession {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(wallMs))
        var folder = File(directory, "${stamp}_$kind")
        var copy = 2
        while (folder.exists()) folder = File(directory, "${stamp}_${kind}_${copy++}")

        // The name is <date>_<time>_<kind> or <date>_<time>_<kind>_<copy>.
        val ofKind = records().filter { it.name.split('_').getOrNull(2) == kind }.sortedBy { it.name }
        val session = DebugSession(folder, originElapsedMs, ofKind.dropLast(KEPT_RECORDS - 1))
        session.report(
            listOf(
                SessionReport.header("record", folder.name),
                SessionReport.header("app", appVersion()),
                SessionReport.header("device", device()),
                SessionReport.header("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(wallMs))),
                SessionReport.header("skeleton", LandmarkLog.FORMAT),
            ),
        )
        return session
    }

    /** Packs a record into one archive under the cache directory; for a background thread. */
    fun zip(record: File): File {
        val sent = File(appContext.cacheDir, "sent")
        sent.mkdirs()
        // The archive of an earlier sending is of no use any more.
        sent.listFiles()?.forEach { it.delete() }
        val archive = File(sent, "${record.name}.zip")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(archive))).use { zip ->
            record.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(record).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return archive
    }

    /** Opens the system share sheet with an archive made by [zip]. */
    fun share(context: Context, archive: File) {
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", archive)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null))
    }

    private fun records(): List<File> = directory.listFiles(File::isDirectory)?.toList().orEmpty()

    private fun appVersion(): String = try {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val debuggable = appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        "${info.versionName} (${info.longVersionCode})${if (debuggable) " debug" else ""}"
    } catch (e: Exception) {
        "unknown"
    }

    private fun device(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

    companion object {
        /** Records kept on the phone: the newest ones. */
        const val KEPT_RECORDS = 6
    }
}

/**
 * One record while it is written. A thread of its own writes everything in the order it came.
 * The folder holds report.txt, skeleton.txt and the stills of the camera in frames/.
 */
class DebugSession internal constructor(
    val folder: File,
    private val originElapsedMs: Long,
    outdated: List<File>,
) : FrameSink {
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val frames = File(folder, "frames")
    private val stillsTaken = AtomicInteger()

    // Written by the writing thread only.
    private var reportWriter: BufferedWriter? = null
    private var skeletonWriter: BufferedWriter? = null
    private var writes = 0

    @Volatile
    private var closed = false

    @Volatile
    private var lastStillAtMs: Long? = null

    init {
        io.execute {
            outdated.forEach { it.deleteRecursively() }
            folder.mkdirs()
        }
    }

    /** Adds lines to the report. */
    fun report(lines: List<String>) = write({ reportWriter ?: writer("report.txt").also { reportWriter = it } }, lines)

    /** Adds the points of one frame to the skeleton log, in the form [LandmarkLog] writes. */
    fun skeleton(frame: PoseFrame) =
        write({ skeletonWriter ?: writer("skeleton.txt").also { skeletonWriter = it } }, listOf(LandmarkLog.encode(frame)))

    private fun writer(name: String): BufferedWriter =
        BufferedWriter(OutputStreamWriter(FileOutputStream(File(folder, name), true), Charsets.UTF_8), 1 shl 16)

    private fun write(open: () -> BufferedWriter, lines: List<String>) {
        if (closed) return
        io.execute {
            try {
                val w = open()
                lines.forEach { w.write(it); w.newLine() }
                // What the app did goes out at once; the many frame lines go out together now and then,
                // often enough that a record survives the app being killed.
                val told = lines.any { it.startsWith('E') || it.startsWith('#') }
                if (told || ++writes % FLUSH_EVERY_WRITES == 0) w.flush()
            } catch (e: IOException) {
                Log.w(TAG, "Could not write to the debug record", e)
            }
        }
    }

    /** Writes out what has come so far. */
    fun flush() = io.execute {
        runCatching {
            reportWriter?.flush()
            skeletonWriter?.flush()
        }
    }

    /** Ends the record; what has come by now is still written. */
    fun close() {
        if (closed) return
        closed = true
        io.execute {
            runCatching {
                reportWriter?.close()
                skeletonWriter?.close()
            }
        }
        io.shutdown()
    }

    /** A camera frame, at most one a second: enough to see the viewpoint and what hid the body. */
    override fun onFrame(bitmap: Bitmap, timestampMs: Long) {
        if (closed) return
        val last = lastStillAtMs
        val every = if (stillsTaken.get() >= STILL_LIMIT) RARE_STILL_MS else STILL_MS
        if (last != null && timestampMs - last < every) return
        lastStillAtMs = timestampMs

        // Copied or scaled here, while the frame is sure to be valid; the writing thread only saves the copy.
        val width = STILL_WIDTH.coerceAtMost(bitmap.width)
        val scaled = if (width == bitmap.width) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(bitmap, width, bitmap.height * width / bitmap.width, true)
        }
        val name = "f_${timestampMs - originElapsedMs}.jpg"
        io.execute {
            try {
                frames.mkdirs()
                FileOutputStream(File(frames, name)).use { scaled.compress(Bitmap.CompressFormat.JPEG, STILL_QUALITY, it) }
                stillsTaken.incrementAndGet()
            } catch (e: IOException) {
                Log.w(TAG, "Could not save a camera still", e)
            } finally {
                scaled.recycle()
            }
        }
    }

    /** Stills made elsewhere, as those of a recorded clip. */
    fun saveStills(images: List<ByteArray>) {
        io.execute {
            try {
                frames.mkdirs()
                images.forEachIndexed { index, jpeg -> File(frames, "still_${index + 1}.jpg").writeBytes(jpeg) }
            } catch (e: IOException) {
                Log.w(TAG, "Could not save the stills of a clip", e)
            }
        }
    }

    private companion object {
        private const val TAG = "DebugSession"
        private const val FLUSH_EVERY_WRITES = 60
        private const val STILL_MS = 1_000L
        private const val STILL_LIMIT = 900
        private const val RARE_STILL_MS = 5_000L
        private const val STILL_WIDTH = 360
        private const val STILL_QUALITY = 62
    }
}
