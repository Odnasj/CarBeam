package dev.caraalink.diagnostics

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Local disk-backed bug report store (persists to app filesDir when cloud reporting is unused).
 */
class BugReportRepository(
    context: Context? = null,
    private val logger: DiagnosticLogger? = null,
) {
    private val storeFile: File? = context?.applicationContext?.filesDir?.let { File(it, STORE_FILE_NAME) }

    init {
        loadFromDiskIfNeeded()
    }

    fun observeReports(): Flow<List<BugReport>> = reportsFlow.asStateFlow()

    suspend fun submitReport(
        category: BugReportCategory,
        title: String,
        description: String,
        deviceModel: String,
        androidVersion: String,
        appVersion: String,
        connectionSummary: String,
        logExcerpt: String,
    ): Result<Unit> {
        val report = BugReport(
            id = UUID.randomUUID().toString(),
            userId = "local",
            category = category.name,
            title = title.trim().take(120),
            description = description.trim().take(1500),
            deviceModel = deviceModel.take(120),
            androidVersion = androidVersion.take(40),
            appVersion = appVersion.take(60),
            connectionSummary = connectionSummary.take(400),
            logExcerpt = logExcerpt.take(64_000),
            status = "saved_locally",
            createdAtMillis = System.currentTimeMillis(),
        )
        var updated: List<BugReport> = emptyList()
        reportsFlow.update { current ->
            updated = (listOf(report) + current).take(MAX_STORED_REPORTS)
            updated
        }
        persistToDisk(updated)
        logger?.log("Saved local bug report id=${report.id} category=${report.category}")
        return Result.success(Unit)
    }

    suspend fun deleteReport(reportId: String): Result<Unit> {
        if (reportId.isBlank()) {
            return Result.failure(IllegalArgumentException("Blank report id"))
        }
        var updatedList: List<BugReport> = emptyList()
        reportsFlow.update { current ->
            updatedList = current.filterNot { it.id == reportId }
            updatedList
        }
        persistToDisk(updatedList)
        return Result.success(Unit)
    }

    private fun loadFromDiskIfNeeded() {
        val file = storeFile ?: return
        synchronized(fileLock) {
            if (loadedFromDisk) return
            loadedFromDisk = true
            if (!file.exists()) return
            val parsed = runCatching {
                val arr = JSONArray(file.readText())
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            BugReport(
                                id = obj.optString("id"),
                                userId = obj.optString("userId", "local"),
                                category = obj.optString("category", BugReportCategory.OTHER.name),
                                title = obj.optString("title"),
                                description = obj.optString("description"),
                                deviceModel = obj.optString("deviceModel"),
                                androidVersion = obj.optString("androidVersion"),
                                appVersion = obj.optString("appVersion"),
                                connectionSummary = obj.optString("connectionSummary"),
                                logExcerpt = obj.optString("logExcerpt"),
                                status = obj.optString("status", "saved_locally"),
                                createdAtMillis = obj.optLong("createdAtMillis", 0L),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                reportsFlow.value = parsed
            }
        }
    }

    private suspend fun persistToDisk(reports: List<BugReport>) {
        val file = storeFile ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray()
                for (r in reports.take(MAX_STORED_REPORTS)) {
                    arr.put(
                        JSONObject().apply {
                            put("id", r.id)
                            put("userId", r.userId)
                            put("category", r.category)
                            put("title", r.title)
                            put("description", r.description)
                            put("deviceModel", r.deviceModel)
                            put("androidVersion", r.androidVersion)
                            put("appVersion", r.appVersion)
                            put("connectionSummary", r.connectionSummary)
                            put("logExcerpt", r.logExcerpt)
                            put("status", r.status)
                            put("createdAtMillis", r.createdAtMillis)
                        },
                    )
                }
                synchronized(fileLock) {
                    file.writeText(arr.toString())
                }
            }
        }
    }

    companion object {
        private const val STORE_FILE_NAME = "bug_reports.json"
        private const val MAX_STORED_REPORTS = 40
        private val fileLock = Any()
        @Volatile
        private var loadedFromDisk = false
        private val reportsFlow = MutableStateFlow<List<BugReport>>(emptyList())
    }
}
