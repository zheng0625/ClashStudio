package studio.clash.android

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

// Never persist exception messages, configuration values or subscription URLs.
internal fun launchTrace(error: Throwable): String = buildString {
    var cause: Throwable? = error
    repeat(5) {
        val item = cause ?: return@buildString
        appendLine(item.javaClass.name)
        item.stackTrace.take(8).forEach { frame ->
            appendLine("  ${frame.className}.${frame.methodName} (${frame.lineNumber})")
        }
        cause = item.cause
    }
}.take(6000)

internal class LaunchReport(activity: Activity) {
    private val report = File(activity.noBackupFilesDir, "launch-failure-${BuildConfig.VERSION_CODE}.txt")
    private val thread = Looper.getMainLooper().thread
    private val previous = thread.uncaughtExceptionHandler
    private val handler = Handler(Looper.getMainLooper())
    private val capture = Thread.UncaughtExceptionHandler { t, error ->
        try {
            report.writeText(if(BuildConfig.PREVIEW)launchTrace(error) else "interrupted")
        } catch (_: Throwable) {
            // The normal Android crash handler must still run on storage failure.
        } finally {
            previous?.uncaughtException(t, error)
        }
    }
    private val finish = Runnable { disarm() }

    fun arm() {
        thread.uncaughtExceptionHandler = capture
        handler.postDelayed(finish, 12_000L)
    }

    fun disarm() {
        handler.removeCallbacks(finish)
        if (thread.uncaughtExceptionHandler === capture) thread.uncaughtExceptionHandler = previous
    }

    fun showPrevious(activity:Activity, retry:()->Unit):Boolean {
        val text = runCatching { if (report.exists()) report.readText() else "" }.getOrDefault("")
        if (text.isBlank()) return false
        report.delete()
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad=(resources.displayMetrics.density*22).toInt()
            setPadding(pad,pad*2,pad,pad)
        }
        panel.addView(TextView(activity).apply {
            textSize=20f
            setText("上次启动未完成")
        })
        panel.addView(TextView(activity).apply {
            setText(if(BuildConfig.PREVIEW)"下方是上次的启动错误，仅保存在本机，可长按复制。" else "请重新启动 Clash Studio。若问题持续，请在反馈中注明应用和系统版本。")
        })
        panel.addView(Button(activity).apply {
            setText("重新启动")
            setOnClickListener { retry() }
        })
        panel.addView(TextView(activity).apply {
            setText("${BuildConfig.VERSION_NAME} · Android API ${Build.VERSION.SDK_INT}" + if(BuildConfig.PREVIEW)"\n$text" else "")
            setTextIsSelectable(true)
        })
        activity.setContentView(ScrollView(activity).apply { addView(panel) })
        return true
    }
}
