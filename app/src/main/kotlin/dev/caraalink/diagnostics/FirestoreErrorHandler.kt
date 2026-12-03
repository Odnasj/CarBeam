package dev.caraalink.diagnostics

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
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
 * Logs structured Firestore permission/operation context to Logcat + DiagnosticLogger
 * without crashing the UI, then returns a user-readable error message.
 */
fun handleFirestoreError(
    error: Throwable,
    operationType: OperationType,
    path: String?,
    auth: FirebaseAuth,
    logger: DiagnosticLogger? = null,
): String {
    val user = auth.currentUser
    val payload = JSONObject().apply {
        put("error", error.message ?: error.toString())
        put("operationType", operationType.name.lowercase())
        put("path", path ?: "")
        put("userId", user?.uid ?: "")
        put("isAuthenticated", user != null)
        if (error is FirebaseFirestoreException) {
            put("code", error.code.name)
        }
    }
    val json = payload.toString()
    Log.e("FirestoreError", json, error)
    logger?.log("FirestoreError $json")
    return if (error is FirebaseFirestoreException) {
        "${error.code.name}: ${error.message ?: "Firestore operation failed"}"
    } else {
        error.message ?: "Firestore operation failed"
    }
}
