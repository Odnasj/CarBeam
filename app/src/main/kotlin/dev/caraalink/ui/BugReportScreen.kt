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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.caraalink.R
import dev.caraalink.diagnostics.BugReport
import dev.caraalink.diagnostics.BugReportCategory
import dev.caraalink.diagnostics.BugReportDiagnosticsCollector
import dev.caraalink.diagnostics.BugReportListUiState
import dev.caraalink.diagnostics.BugReportRepository
import dev.caraalink.diagnostics.BugReportViewModel
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.SubmitReportState
import dev.caraalink.ui.theme.CarBeamThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BugReportScreen(onBack: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    SubScreen(stringResource(R.string.bug_report_title), onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                stringResource(R.string.bug_report_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(14.dp))

            LocalBugReportContent()

            Spacer(Modifier.height(12.dp))
            ShareLogsZipButton()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalBugReportContent() {
    val colors = CarBeamThemeTokens.colors
    val context = LocalContext.current
    val repository = remember(context) {
        BugReportRepository(
            context = context,
            logger = DiagnosticLogger(context, "bug-report"),
        )
    }
    val vm: BugReportViewModel = viewModel(
        factory = BugReportViewModel.Factory(repository),
    )

    val listState by vm.listState.collectAsStateWithLifecycle()
    val submitState by vm.submitState.collectAsStateWithLifecycle()

    var category by rememberSaveable { mutableStateOf(BugReportCategory.CONNECTION) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var validationError by rememberSaveable { mutableStateOf(false) }
    var logExcerpt by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<BugReport?>(null) }

    LaunchedEffect(Unit) {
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

    Column(
        Modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
            .padding(16.dp),
    ) {
        Text(
            stringResource(R.string.bug_report_local_notice),
            style = MaterialTheme.typography.bodySmall,
            color = colors.accent,
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.bug_report_category), style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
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
                        selectedContainerColor = colors.accentSoft,
                        selectedLabelColor = colors.accent,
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
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.cardBorder,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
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
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.cardBorder,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
            ),
            modifier = Modifier.fillMaxWidth().testTag("bug_report_desc_input"),
        )

        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.bug_report_log_preview), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        Spacer(Modifier.height(4.dp))
        val previewLines = logExcerpt.lines().takeLast(4).joinToString("\n").ifBlank { stringResource(R.string.diagnostics_none) }
        Text(
            previewLines,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.canvas)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(12.dp))
                .padding(10.dp),
        )

        if (validationError) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.bug_report_validation_error), color = colors.danger, style = MaterialTheme.typography.bodySmall)
        }
        if (submitState is SubmitReportState.Error) {
            Spacer(Modifier.height(8.dp))
            Text((submitState as SubmitReportState.Error).message, color = colors.danger, style = MaterialTheme.typography.bodySmall)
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
    Text(stringResource(R.string.bug_report_history), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
    Spacer(Modifier.height(8.dp))

    when (val current = listState) {
        BugReportListUiState.Loading -> {
            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(26.dp))
            }
        }
        is BugReportListUiState.Error -> {
            Text(current.message, color = colors.danger, style = MaterialTheme.typography.bodySmall)
        }
        is BugReportListUiState.Success -> {
            if (current.reports.isEmpty()) {
                Text(stringResource(R.string.bug_report_empty_history), color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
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
            containerColor = colors.cardSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text(stringResource(R.string.bug_report_delete_confirm_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.bug_report_delete_confirm_body, report.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(report.id)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.bug_report_delete), color = colors.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun BugReportHistoryCard(report: BugReport, onDelete: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val dateLabel = formatter.format(Date(report.createdAtMillis))
    Column(
        Modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 18.dp)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${report.category} · $dateLabel", style = MaterialTheme.typography.labelSmall, color = colors.accent)
                Spacer(Modifier.height(2.dp))
                Text(report.title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.bug_report_delete), tint = colors.textSecondary)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(report.description, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ShareLogsZipButton() {
    val colors = CarBeamThemeTokens.colors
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
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.cardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.cardSurface,
            contentColor = colors.accent,
        ),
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
