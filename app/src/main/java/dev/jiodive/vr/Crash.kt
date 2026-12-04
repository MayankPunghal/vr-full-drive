package dev.jiodive.vr

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Crash reports the user can copy and send, since the phone is not on a debugger.
 * Java crashes: the stack trace is written to a file and shown on the next start.
 * Native crashes: Android's exit record for the last run is shown instead (no stack).
 */
object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "last-crash.txt")

    fun install(c: Context) {
        val app = c.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file(app).writeText(report(app, e, "Crash on thread ${t.name}")) }
            prev?.uncaughtException(t, e)
        }
    }

    fun report(c: Context, e: Throwable?, title: String): String = buildString {
        appendLine(title)
        appendLine("App ${runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull()}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (e != null) append(Log.getStackTraceString(e))
    }

    /** The previous run's crash, if any, once. */
    fun takePending(c: Context): String? {
        val f = file(c)
        if (f.exists()) return f.readText().also { f.delete() }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val sp = c.getSharedPreferences("crash", Context.MODE_PRIVATE)
        val last = c.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(c.packageName, 0, 1).firstOrNull() ?: return null
        if (last.timestamp <= sp.getLong("seen", 0)) return null
        sp.edit().putLong("seen", last.timestamp).apply()
        val kind = when (last.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
            ApplicationExitInfo.REASON_ANR -> "App not responding"
            else -> return null
        }
        return report(c, null, kind) + "\n${last.description ?: ""}\nExit status ${last.status}, importance ${last.importance}"
    }

    fun show(a: Activity, title: String, text: String) {
        val body = TextView(a).apply {
            this.text = text; setTextIsSelectable(true); textSize = 12f; setPadding(48, 24, 48, 24)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(ScrollView(a).apply { addView(body) })
            .setPositiveButton("Copy") { _, _ ->
                a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("JioDive VR crash", text))
            }
            .setNeutralButton("Share") { _, _ ->
                a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
