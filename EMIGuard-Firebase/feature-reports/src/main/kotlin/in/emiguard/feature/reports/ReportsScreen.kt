package `in`.emiguard.feature.reports

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.ActivityTimelineRow
import `in`.emiguard.core.designsystem.components.BannerTone
import `in`.emiguard.core.designsystem.components.CollectionTrendChart
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.InlineBanner
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.components.SearchBarField
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.theme.EmiGuardColors
import `in`.emiguard.core.designsystem.theme.EmiGuardSizes
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.designsystem.theme.LocalEmiGuardIsDark
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.DailyCollectionSummary
import `in`.emiguard.core.model.DashboardMetrics
import java.time.LocalDate

enum class ReportDateRange(val label: String) {
    ALL("All"),
    TODAY("Today"),
    LAST_7_DAYS("7D"),
    LAST_30_DAYS("30D"),
    THIS_MONTH("Month")
}

private fun escapeCsvField(value: String): String {
    val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
    val escaped = value.replace("\"", "\"\"")
    return if (needsQuotes) "\"$escaped\"" else escaped
}

internal fun buildAuditCsv(
    summaries: List<DailyCollectionSummary>,
    logs: List<AuditLogEntry>
): String {
    val sb = StringBuilder()
    sb.appendLine("section,date_or_timestamp,key_or_action,actor_or_count,amount_or_entity,summary_or_reversal")
    summaries.forEach { s ->
        sb.appendLine(
            listOf(
                "COLLECTION_SUMMARY",
                escapeCsvField(s.dateKey),
                escapeCsvField("NET_VERIFIED"),
                s.paymentCount.toString(),
                s.totalCollectedPaise.toString(),
                s.reversalPaise.toString()
            ).joinToString(",")
        )
    }
    logs.forEach { log ->
        sb.appendLine(
            listOf(
                "AUDIT_LOG",
                escapeCsvField(log.timestamp),
                escapeCsvField(log.action),
                escapeCsvField(log.actorUid),
                escapeCsvField("${log.entityType}:${log.entityId}"),
                escapeCsvField(log.summary)
            ).joinToString(",")
        )
    }
    return sb.toString()
}

private fun isDateInRange(isoOrDate: String, range: ReportDateRange, today: LocalDate): Boolean {
    if (range == ReportDateRange.ALL) return true
    val datePart = isoOrDate.take(10)
    val parsed = runCatching { LocalDate.parse(datePart) }.getOrNull() ?: return false
    return when (range) {
        ReportDateRange.ALL -> true
        ReportDateRange.TODAY -> parsed == today
        ReportDateRange.LAST_7_DAYS -> !parsed.isBefore(today.minusDays(6)) && !parsed.isAfter(today)
        ReportDateRange.LAST_30_DAYS -> !parsed.isBefore(today.minusDays(29)) && !parsed.isAfter(today)
        ReportDateRange.THIS_MONTH -> parsed.year == today.year && parsed.month == today.month
    }
}

@Composable
fun ReportsAndAuditScreen(
    metrics: DashboardMetrics,
    summaries: List<DailyCollectionSummary>,
    auditLogs: List<AuditLogEntry>,
    onExportCsv: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val isDark = LocalEmiGuardIsDark.current
    val today = remember { LocalDate.now() }
    var selectedRange by remember { mutableStateOf(ReportDateRange.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val filteredSummaries = remember(summaries, selectedRange, today) {
        summaries
            .filter { isDateInRange(it.dateKey, selectedRange, today) }
            .sortedBy { it.dateKey }
    }
    val filteredLogs = remember(auditLogs, selectedRange, searchQuery, today) {
        val q = searchQuery.trim().lowercase()
        auditLogs.filter { log ->
            val matchesRange = isDateInRange(log.timestamp, selectedRange, today)
            val matchesQuery = q.isEmpty() ||
                log.action.lowercase().contains(q) ||
                log.summary.lowercase().contains(q) ||
                log.actorUid.lowercase().contains(q) ||
                log.entityType.lowercase().contains(q) ||
                log.entityId.lowercase().contains(q)
            matchesRange && matchesQuery
        }
    }

    val rangeCollectedPaise = remember(filteredSummaries) {
        filteredSummaries.sumOf { it.totalCollectedPaise }
    }
    val rangeReversalPaise = remember(filteredSummaries) {
        filteredSummaries.sumOf { it.reversalPaise }
    }
    val rangePaymentCount = remember(filteredSummaries) {
        filteredSummaries.sumOf { it.paymentCount }
    }

    val successAccent = if (isDark) EmiGuardColors.StatusSuccessDark else EmiGuardColors.StatusSuccess
    val dangerAccent = if (isDark) EmiGuardColors.StatusDangerDark else EmiGuardColors.StatusDanger

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Reports & Audit Trail",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        val csv = buildAuditCsv(filteredSummaries, filteredLogs)
                        if (onExportCsv != null) {
                            onExportCsv(csv)
                            exportStatus = "Exported ${filteredSummaries.size} summaries and ${filteredLogs.size} audit entries."
                        } else {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, "EMIGuard Report (${selectedRange.label})")
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            val launched = runCatching {
                                context.startActivity(Intent.createChooser(sendIntent, "Export CSV Report"))
                            }.isSuccess
                            exportStatus = if (launched) {
                                "CSV share sheet opened (${filteredLogs.size} audit rows)."
                            } else {
                                "No app available to share CSV on this device."
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(EmiGuardSizes.IconSm)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("CSV")
                }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                ReportDateRange.entries.forEach { range ->
                    FilterChip(
                        selected = selectedRange == range,
                        onClick = { selectedRange = range },
                        label = { Text(range.label) }
                    )
                }
            }
            exportStatus?.let { msg ->
                Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
                InlineBanner(message = msg, tone = BannerTone.INFO)
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                MetricCard(
                    title = "Financed",
                    value = InrFormatter.formatPaise(metrics.totalFinancedPaise),
                    subtitle = "${metrics.activeAgreements} active",
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Outstanding",
                    value = InrFormatter.formatPaise(metrics.totalOutstandingPaise),
                    subtitle = "${metrics.overdueAgreements} overdue",
                    modifier = Modifier.weight(1f),
                    accentColor = if (metrics.overdueAgreements > 0) dangerAccent else MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
            ) {
                MetricCard(
                    title = "Today",
                    value = InrFormatter.formatPaise(metrics.todayCollectionsPaise),
                    subtitle = "Net verified",
                    modifier = Modifier.weight(1f),
                    accentColor = successAccent
                )
                MetricCard(
                    title = "This Month",
                    value = InrFormatter.formatPaise(metrics.monthlyCollectionsPaise),
                    subtitle = "${metrics.completedAgreements} closed",
                    modifier = Modifier.weight(1f),
                    accentColor = successAccent
                )
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(EmiGuardSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Xs)
                ) {
                    Text(
                        "Reconciliation (${selectedRange.label})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Net Verified", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(InrFormatter.formatPaise(rangeCollectedPaise), style = MaterialTheme.typography.labelLarge, color = successAccent)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Payments", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(rangePaymentCount.toString(), style = MaterialTheme.typography.labelLarge)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Reversals Excluded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(InrFormatter.formatPaise(rangeReversalPaise), style = MaterialTheme.typography.labelLarge, color = dangerAccent)
                        }
                    }
                    Text(
                        "Reversed payments are tracked separately and excluded from net verified collection totals.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            CollectionTrendChart(
                title = "Collection Trend (${selectedRange.label})",
                labels = if (filteredSummaries.isEmpty()) listOf("—") else filteredSummaries.takeLast(10).map { it.dateKey.takeLast(5) },
                valuesPaise = if (filteredSummaries.isEmpty()) listOf(0L) else filteredSummaries.takeLast(10).map { it.totalCollectedPaise }
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            SectionHeader(
                title = "Immutable Audit History",
                countLabel = filteredLogs.size.toString()
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Xs))
            SearchBarField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search action, actor, or entity ID"
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
        }
        if (filteredLogs.isEmpty()) {
            item {
                EmptyStateView(
                    title = "No matching audit records",
                    description = "Try switching the date range or clearing the search filter.",
                    actionLabel = if (searchQuery.isNotEmpty() || selectedRange != ReportDateRange.ALL) "Reset Filters" else null,
                    onAction = if (searchQuery.isNotEmpty() || selectedRange != ReportDateRange.ALL) {
                        {
                            searchQuery = ""
                            selectedRange = ReportDateRange.ALL
                        }
                    } else null
                )
            }
        } else {
            itemsIndexed(filteredLogs, key = { _, log -> log.logId }) { idx, log ->
                ActivityTimelineRow(
                    title = log.action.replace('_', ' '),
                    subtitle = log.summary,
                    meta = "${log.timestamp.take(19).replace('T', ' ')} • ${log.entityType} • actor: ${log.actorUid}",
                    showConnector = idx < filteredLogs.lastIndex,
                    accentColor = when {
                        log.action.contains("REVERS", ignoreCase = true) ||
                            log.action.contains("DISPUTE", ignoreCase = true) -> dangerAccent
                        log.action.contains("PAYMENT", ignoreCase = true) ||
                            log.action.contains("RESOLV", ignoreCase = true) -> successAccent
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
            }
        }
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Lg))
        }
    }
}
