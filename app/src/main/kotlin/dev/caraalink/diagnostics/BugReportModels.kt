package dev.caraalink.diagnostics

import android.content.Context
import android.os.Build
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import dev.caraalink.BuildConfig
import dev.caraalink.connection.ConnectionStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class BugReportCategory {
    CONNECTION,
    VIDEO_AUDIO,
    USB,
    WIRELESS,
    STREAMING,
    OTHER,
}

@Keep
@IgnoreExtraProperties
data class BugReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = BugReportCategory.CONNECTION.name,
    val title: String = "",
    val description: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val appVersion: String = "",
    val connectionSummary: String = "",
    val logExcerpt: String = "",
    val status: String = "submitted",
    val createdAt: Timestamp? = null,
)

object BugReportDiagnosticsCollector {
    private const val MAX_LOG_CHARS = 60_000

    fun buildDeviceModel(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120)

    fun buildAndroidVersion(): String =
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})".take(40)

    fun buildAppVersion(): String =
        "${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA})".take(60)

    fun buildConnectionSummary(): String {
        val snap = ConnectionStateHolder.snapshot
        return buildString {
            append("phase=${snap.phase.name}, link=${snap.link.name}, wireless=${snap.wireless.name}")
            snap.carName?.let { append(", car=$it") }
            snap.lastError?.let { append(", lastError=$it") }
        }.take(400)
    }

    suspend fun readLogExcerpt(context: Context): String = withContext(Dispatchers.IO) {
        runCatching {
            val file = DiagnosticLogger(context, "bug-report").latestLogFile()
            if (!file.exists() || file.length() == 0L) return@runCatching ""
            val text = file.readText()
            if (text.length <= MAX_LOG_CHARS) return@runCatching text

            val lines = text.lines()
            val priority = lines.filter { line ->
                line.contains("[aa-session]") ||
                    line.contains("[car-session]") ||
                    line.contains("[wireless]") ||
                    line.contains("error", ignoreCase = true) ||
                    line.contains("exception", ignoreCase = true) ||
                    line.contains("failed", ignoreCase = true) ||
                    line.contains("disconnect", ignoreCase = true)
            }.takeLast(120)
            val tail = lines.takeLast(160)
            buildString {
                if (priority.isNotEmpty()) {
                    append("=== Key Session & Error Events ===\n")
                    append(priority.joinToString("\n"))
                    append("\n\n=== Recent Log Tail ===\n")
                }
                append(tail.joinToString("\n"))
            }.takeLast(MAX_LOG_CHARS)
        }.getOrDefault("")
    }
}
