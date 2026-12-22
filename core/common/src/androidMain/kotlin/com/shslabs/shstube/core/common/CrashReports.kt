package com.shslabs.shstube.core.common

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

/** One saved crash: [time] in epoch ms, [summary] what happened in one line, [text] the whole report. */
class CrashReport(val time: Long, val summary: String, val text: String)

/**
 * Crash reports kept on this phone (Settings → Crash log). Nothing is sent from here: the user copies or shares one.
 * Kept out of backups, as exception messages can name addresses or files.
 */
object CrashReports {
    private const val DIR = "crash-reports"
    private const val KEEP = 10
    private const val MAX_TEXT = 100_000
    // Plain files rather than SharedPreferences: the crash screen's own process reads and writes them too.
    private const val SEEN = "seen"
    private const val EXITS_CHECKED = "exits-checked"

    /**
     * Records uncaught exceptions on any thread, then hands them on to the handler that was there before (Crashlytics,
     * then Android's). [onCrash] runs after the report is saved.
     */
    fun install(context: Context, onCrash: () -> Unit = {}) {
        val app = context.applicationContext
        val device = runCatching { device(app) }.getOrDefault("")
        // The system's crash history is only read from here on: anything older is from before this log existed.
        runCatching { if (readMark(app, EXITS_CHECKED) == null) writeMark(app, EXITS_CHECKED, System.currentTimeMillis()) }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Every step guarded: a failure here (no space, out of memory) must still reach the previous handler.
            runCatching {
                save(app, System.currentTimeMillis(), summaryOf(error), "$device\nThread: ${thread.name}\n\n${error.stackTraceToString()}")
            }
            runCatching(onCrash)
            if (previous != null) previous.uncaughtException(thread, error) else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    /**
     * Crashes in native code (decoders, Python) and freezes never reach the handler above, but Android 11+ remembers
     * them. Adds the ones since the last check; call off the main thread.
     */
    @Synchronized
    fun importSystemExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val since = readMark(context, EXITS_CHECKED) ?: System.currentTimeMillis()
            val exits = context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 16)
            exits.filter { it.timestamp > since }.forEach { exit ->
                val kind = when (exit.reason) {
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                    ApplicationExitInfo.REASON_ANR -> "App not responding"
                    else -> return@forEach
                }
                // Freezes come with a readable thread dump (native crash traces are binary).
                val trace = if (exit.reason != ApplicationExitInfo.REASON_ANR) "" else runCatching {
                    exit.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                }.getOrDefault("")
                val details = "${device(context)}\nProcess: ${exit.processName}\nStatus: ${exit.status}\n${exit.description.orEmpty()}\n\n$trace"
                save(context, exit.timestamp, "$kind: ${exit.description ?: exit.processName}", details)
            }
            val newest = exits.maxOfOrNull { it.timestamp } ?: System.currentTimeMillis()
            writeMark(context, EXITS_CHECKED, maxOf(newest, since))
        }
    }

    /** Newest first. */
    fun list(context: Context): List<CrashReport> = files(context).mapNotNull { file ->
        runCatching {
            val content = file.readText()
            CrashReport(file.nameWithoutExtension.toLong(), content.substringBefore('\n'), content.substringAfter('\n'))
        }.getOrNull()
    }

    /** True when there's a report the user hasn't been shown yet. */
    fun hasUnseen(context: Context): Boolean = (newest(context) ?: 0) > (readMark(context, SEEN) ?: 0)

    fun markSeen(context: Context) {
        runCatching { newest(context)?.let { writeMark(context, SEEN, it) } }
    }

    fun clear(context: Context) {
        files(context).forEach { it.delete() }
    }

    private fun save(context: Context, time: Long, summary: String, text: String) {
        val dir = dir(context).apply { mkdirs() }
        val at = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(Date(time))
        File(dir, "$time.txt").writeText("${summary.replace('\n', ' ').take(300)}\nTime: $at\n${text.take(MAX_TEXT)}")
        files(context).drop(KEEP).forEach { it.delete() }
    }

    /** The root cause: wrappers ("unable to start service…") say less than what they wrap. */
    private fun summaryOf(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.take(10).last()
        return "${root.javaClass.simpleName.ifBlank { root.javaClass.name }}: ${root.message.orEmpty()}".trimEnd(':', ' ')
    }

    private fun dir(context: Context) = File(context.noBackupFilesDir, DIR)

    private fun files(context: Context): List<File> =
        dir(context).listFiles()?.filter { it.extension == "txt" && it.nameWithoutExtension.toLongOrNull() != null }
            ?.sortedByDescending { it.nameWithoutExtension.toLong() }.orEmpty()

    private fun newest(context: Context): Long? = files(context).firstOrNull()?.nameWithoutExtension?.toLongOrNull()

    private fun readMark(context: Context, name: String): Long? =
        runCatching { File(dir(context), name).readText().toLongOrNull() }.getOrNull()

    private fun writeMark(context: Context, name: String, value: Long) {
        File(dir(context).apply { mkdirs() }, name).writeText(value.toString())
    }

    private fun device(context: Context): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return "SHS Tube ${version.orEmpty()}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "${Build.MANUFACTURER} ${Build.MODEL} · ${Build.SUPPORTED_ABIS.joinToString()}"
    }
}
