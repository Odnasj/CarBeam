package dev.caraalink.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import dev.caraalink.R
import dev.caraalink.diagnostics.BugReport
import dev.caraalink.diagnostics.BugReportCategory
import dev.caraalink.diagnostics.BugReportDiagnosticsCollector
import dev.caraalink.diagnostics.BugReportListUiState
import dev.caraalink.diagnostics.BugReportRepository
import dev.caraalink.diagnostics.BugReportViewModel
import dev.caraalink.diagnostics.CarBeamFirestore
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.SubmitReportState
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun BugReportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val auth = remember { Firebase.auth }
    val user by remember(auth) { auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    SubScreen(stringResource(R.string.bug_report_title), onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                stringResource(R.string.bug_report_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = Dash.Muted,
            )
            Spacer(Modifier.height(14.dp))

            val currentUser = user
            if (currentUser == null) {
                SignedOutBugReportCard()
            } else {
                key(currentUser.uid) {
                    SignedInBugReportContent(user = currentUser)
                }
            }

            Spacer(Modifier.height(12.dp))
            ShareLogsZipButton()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SignedOutBugReportCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var signingIn by rememberSaveable { mutableStateOf(false) }
    var authError by rememberSaveable { mutableStateOf<String?>(null) }

    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(20.dp),
    ) {
        Text(stringResource(R.string.bug_report_signin_title), style = MaterialTheme.typography.titleMedium, color = Dash.Text)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.bug_report_signin_body), style = MaterialTheme.typography.bodyMedium, color = Dash.Muted)
        authError?.let { msg ->
            Spacer(Modifier.height(10.dp))
            Text(msg, style = MaterialTheme.typography.bodySmall, color = Dash.Amber)
        }
        Spacer(Modifier.height(16.dp))
        if (signingIn) {
            Box(Modifier.fillMaxWidth().height(54.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Dash.Teal, modifier = Modifier.size(28.dp))
            }
        } else {
            GlowButton(
                text = stringResource(R.string.bug_report_signin_btn),
                onClick = {
                    signingIn = true
                    authError = null
                    scope.launch {
                        try {
                            val credentialManager = CredentialManager.create(context)
                            val option = GetSignInWithGoogleOption.Builder(
                                context.getString(R.string.default_web_client_id),
                            ).build()
                            val request = GetCredentialRequest.Builder()
                                .addCredentialOption(option)
                                .build()
                            val result = credentialManager.getCredential(context, request)
                            val idToken = GoogleIdTokenCredential.createFrom(result.credential.data).idToken
                            val firebaseCred = GoogleAuthProvider.getCredential(idToken, null)
                            Firebase.auth.signInWithCredential(firebaseCred).await()
                        } catch (_: GetCredentialCancellationException) {
                            // User cancelled credential prompt.
                        } catch (e: GetCredentialException) {
                            authError = e.message ?: "Google Sign-In failed"
                        } catch (e: Exception) {
                            authError = e.message ?: "Sign-in failed"
                        } finally {
                            signingIn = false
                        }
                    }
                },
                modifier = Modifier.testTag("bug_report_google_signin_btn"),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignedInBugReportContent(user: FirebaseUser) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context, user.uid) {
        BugReportRepository(
            firestore = CarBeamFirestore.instance(context),
            auth = Firebase.auth,
            logger = DiagnosticLogger(context, "bug-report"),
        )
    }
    val vm: BugReportViewModel = viewModel(
        key = user.uid,
        factory = BugReportViewModel.Factory(repository, user.uid),
    )

    val listState by vm.listState.collectAsStateWithLifecycle()
    val submitState by vm.submitState.collectAsStateWithLifecycle()

    var category by rememberSaveable { mutableStateOf(BugReportCategory.CONNECTION) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var validationError by rememberSaveable { mutableStateOf(false) }
    var logExcerpt by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<BugReport?>(null) }

    LaunchedEffect(user.uid) {
        logExcerpt = BugReportDiagnosticsCollector.readLogExcerpt(context)
    }

    LaunchedEffect(submitState) {
        if (submitState is SubmitReportState.Success) {
            title = ""
            description = ""
            Toast.makeText(context, R.string.bug_report_submitted, Toast.LENGTH_SHORT).show()
            vm.clearSubmitState()
        }
    }

    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val accountLabel = user.email?.takeIf { it.isNotBlank() } ?: user.displayName ?: user.uid
        Text(
            stringResource(R.string.bug_report_signed_in_as, accountLabel),
            color = Dash.Teal,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = {
                scope.launch {
                    withContext(NonCancellable) {
                        runCatching { Firebase.auth.signOut() }
                        runCatching {
                            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
                        }
                    }
                }
            },
            modifier = Modifier.testTag("bug_report_signout_btn"),
        ) {
            Text(stringResource(R.string.bug_report_signout), color = Dash.Amber, fontWeight = FontWeight.Bold)
        }
    }

    Spacer(Modifier.height(12.dp))

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp),
    ) {
        Text(stringResource(R.string.bug_report_category), style = MaterialTheme.typography.labelLarge, color = Dash.Cyan)
        Spacer(Modifier.height(8.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (item in BugReportCategory.entries) {
                FilterChip(
                    selected = category == item,
                    onClick = { category = item },
                    label = { Text(categoryLabel(item)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Dash.GlowTeal,
                        selectedLabelColor = Dash.Teal,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(120); validationError = false },
            singleLine = true,
            label = { Text(stringResource(R.string.bug_report_title_label)) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Dash.Teal,
                unfocusedBorderColor = Dash.TileBorder,
                focusedTextColor = Dash.Text,
                unfocusedTextColor = Dash.Text,
            ),
            modifier = Modifier.fillMaxWidth().testTag("bug_report_title_input"),
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(1500); validationError = false },
            minLines = 3,
            maxLines = 5,
            label = { Text(stringResource(R.string.bug_report_desc_label)) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Dash.Teal,
                unfocusedBorderColor = Dash.TileBorder,
                focusedTextColor = Dash.Text,
                unfocusedTextColor = Dash.Text,
            ),
            modifier = Modifier.fillMaxWidth().testTag("bug_report_desc_input"),
        )

        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.bug_report_log_preview), style = MaterialTheme.typography.labelMedium, color = Dash.Muted)
        Spacer(Modifier.height(4.dp))
        val previewLines = logExcerpt.lines().takeLast(4).joinToString("\n").ifBlank { stringResource(R.string.diagnostics_none) }
        Text(
            previewLines,
            style = MaterialTheme.typography.bodySmall,
            color = Dash.Muted,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Dash.Track)
                .padding(10.dp),
        )

        if (validationError) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.bug_report_validation_error), color = Dash.Amber, style = MaterialTheme.typography.bodySmall)
        }
        if (submitState is SubmitReportState.Error) {
            Spacer(Modifier.height(8.dp))
            Text((submitState as SubmitReportState.Error).message, color = Dash.Amber, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(14.dp))
        val submitting = submitState == SubmitReportState.Submitting
        GlowButton(
            text = stringResource(if (submitting) R.string.bug_report_submitting else R.string.bug_report_submit),
            onClick = {
                if (submitting) return@GlowButton
                val cleanTitle = title.trim()
                val cleanDesc = description.trim()
                if (cleanTitle.length < 3 || cleanDesc.length < 5) {
                    validationError = true
                } else {
                    vm.submit(
                        category = category,
                        title = cleanTitle,
                        description = cleanDesc,
                        deviceModel = BugReportDiagnosticsCollector.buildDeviceModel(),
                        androidVersion = BugReportDiagnosticsCollector.buildAndroidVersion(),
                        appVersion = BugReportDiagnosticsCollector.buildAppVersion(),
                        connectionSummary = BugReportDiagnosticsCollector.buildConnectionSummary(),
                        logExcerpt = logExcerpt,
                    )
                }
            },
            modifier = Modifier.testTag("bug_report_submit_btn"),
        )
    }

    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.bug_report_history), style = MaterialTheme.typography.titleMedium, color = Dash.Text)
    Spacer(Modifier.height(8.dp))

    when (val current = listState) {
        BugReportListUiState.Loading -> {
            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Dash.Teal, modifier = Modifier.size(26.dp))
            }
        }
        is BugReportListUiState.Error -> {
            Text(current.message, color = Dash.Amber, style = MaterialTheme.typography.bodySmall)
        }
        is BugReportListUiState.Success -> {
            if (current.reports.isEmpty()) {
                Text(stringResource(R.string.bug_report_empty_history), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (report in current.reports) {
                        BugReportHistoryCard(report = report, onDelete = { pendingDelete = report })
                    }
                }
            }
        }
    }

    pendingDelete?.let { report ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = Dash.Tile,
            titleContentColor = Dash.Text,
            textContentColor = Dash.Muted,
            title = { Text(stringResource(R.string.bug_report_delete_confirm_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.bug_report_delete_confirm_body, report.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(report.id)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.bug_report_delete), color = Dash.Amber, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel), color = Dash.Muted)
                }
            },
        )
    }
}

@Composable
private fun BugReportHistoryCard(report: BugReport, onDelete: () -> Unit) {
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val dateLabel = report.createdAt?.toDate()?.let { formatter.format(it) } ?: "..."
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${report.category} · $dateLabel", style = MaterialTheme.typography.labelSmall, color = Dash.Cyan)
                Spacer(Modifier.height(2.dp))
                Text(report.title, style = MaterialTheme.typography.titleSmall, color = Dash.Text, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.bug_report_delete), tint = Dash.Muted)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(report.description, style = MaterialTheme.typography.bodySmall, color = Dash.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ShareLogsZipButton() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    OutlinedButton(
        onClick = {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                    .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                    .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
            }
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Dash.TileBorder),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Dash.Cyan),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("bug_report_share_zip_btn"),
    ) {
        Icon(painterResource(R.drawable.ic_bug_report), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.bug_report_share_zip), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun categoryLabel(category: BugReportCategory): String = stringResource(
    when (category) {
        BugReportCategory.CONNECTION -> R.string.bug_report_cat_connection
        BugReportCategory.VIDEO_AUDIO -> R.string.bug_report_cat_video
        BugReportCategory.USB -> R.string.bug_report_cat_usb
        BugReportCategory.WIRELESS -> R.string.bug_report_cat_wireless
        BugReportCategory.STREAMING -> R.string.bug_report_cat_streaming
        BugReportCategory.OTHER -> R.string.bug_report_cat_other
    },
)
