package com.sapogames.wolfcastle

import android.app.Application
import android.content.Context
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only diagnostics. No logs are uploaded automatically and no secrets are recorded.
 * The latest crash report is kept in app-private storage until the user shares or clears it.
 */
internal object CrashDiagnostics {
    private const val DIRECTORY = "diagnostics"
    private const val TRACE_FILE = "session_trace.txt"
    private const val CRASH_FILE = "last_crash.txt"
    private const val MAX_TRACE_BYTES = 96 * 1024

    private fun directory(context: Context): File =
        File(context.filesDir, DIRECTORY).apply { mkdirs() }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())

    @Synchronized
    fun record(context: Context, message: String) {
        runCatching {
            val file = File(directory(context), TRACE_FILE)
            if (file.exists() && file.length() > MAX_TRACE_BYTES) {
                val previous = file.readLines().takeLast(250)
                file.writeText(previous.joinToString("\n", postfix = "\n"))
            }
            file.appendText("${timestamp()} | ${message.take(500)}\n")
        }
    }

    @Synchronized
    fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        runCatching {
            val writer = StringWriter()
            throwable.printStackTrace(PrintWriter(writer))
            val trace = File(directory(context), TRACE_FILE).takeIf { it.exists() }
                ?.readText()?.takeLast(MAX_TRACE_BYTES) ?: "No recent diagnostic events."
            File(directory(context), CRASH_FILE).writeText(
                buildString {
                    appendLine("Wolf Castle Android crash report")
                    appendLine("Time: ${timestamp()}")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
                    appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine()
                    appendLine("=== Exception ===")
                    appendLine(writer.toString())
                    appendLine()
                    appendLine("=== Recent app trace ===")
                    appendLine(trace)
                }
            )
        }
    }

    fun lastCrashFile(context: Context): File? =
        File(directory(context), CRASH_FILE).takeIf { it.exists() && it.length() > 0L }

    fun clearCrashReport(context: Context) {
        runCatching { File(directory(context), CRASH_FILE).delete() }
    }
}

class WolfCastleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            CrashDiagnostics.writeCrash(this, thread, throwable)
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
            }
        }
    }
}
