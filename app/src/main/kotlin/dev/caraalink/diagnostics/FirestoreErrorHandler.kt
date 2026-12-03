package dev.caraalink.diagnostics

import android.util.Log
import org.json.JSONObject

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE,
}

/**
 * Logs structured bug report operation context to Logcat + DiagnosticLogger
 * without crashing the UI, then returns a user-readable error message.
 */
fun handleFirestoreError(
    error: Throwable,
    operationType: OperationType,
    path: String?,
    logger: DiagnosticLogger? = null,
): String {
    val payload = JSONObject().apply {
        put("error", error.message ?: error.toString())
        put("operationType", operationType.name.lowercase())
        put("path", path ?: "")
    }
    val json = payload.toString()
    Log.e("BugReportError", json, error)
    logger?.log("BugReportError $json")
    return error.message ?: "Bug report operation failed"
}
