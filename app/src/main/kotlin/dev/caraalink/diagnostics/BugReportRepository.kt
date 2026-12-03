package dev.caraalink.diagnostics

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.snapshots
import dev.caraalink.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

object CarBeamFirestore {
    fun instance(context: Context): FirebaseFirestore =
        Firebase.firestore(database = context.getString(R.string.firestore_database_id))
}

class BugReportRepository(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val logger: DiagnosticLogger? = null,
) {
    private fun reportsCollection(userId: String) =
        firestore.collection("users").document(userId).collection("bugReports")

    fun observeReports(userId: String): Flow<List<BugReport>> {
        val path = "users/$userId/bugReports"
        return reportsCollection(userId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(30)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(
                            BugReport::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                    }.getOrNull()
                }
            }
            .catch { error ->
                if (error is CancellationException) throw error
                handleFirestoreError(error, OperationType.LIST, path, auth, logger)
                throw error
            }
    }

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
        val userId = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        val reportId = UUID.randomUUID().toString()
        val path = "users/$userId/bugReports/$reportId"
        val payload = hashMapOf(
            "userId" to userId,
            "category" to category.name,
            "title" to title.trim().take(120),
            "description" to description.trim().take(1500),
            "deviceModel" to deviceModel.take(120),
            "androidVersion" to androidVersion.take(40),
            "appVersion" to appVersion.take(60),
            "connectionSummary" to connectionSummary.take(400),
            "logExcerpt" to logExcerpt.take(64_000),
            "status" to "submitted",
            "createdAt" to FieldValue.serverTimestamp(),
        )
        return try {
            reportsCollection(userId).document(reportId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = handleFirestoreError(e, OperationType.CREATE, path, auth, logger)
            Result.failure(IllegalStateException(msg, e))
        }
    }

    suspend fun deleteReport(reportId: String): Result<Unit> {
        val userId = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not signed in"))
        if (reportId.isBlank()) {
            return Result.failure(IllegalArgumentException("Blank report id"))
        }
        val path = "users/$userId/bugReports/$reportId"
        return try {
            reportsCollection(userId).document(reportId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = handleFirestoreError(e, OperationType.DELETE, path, auth, logger)
            Result.failure(IllegalStateException(msg, e))
        }
    }
}
