package `in`.emiguard.feature.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import `in`.emiguard.core.common.InrFormatter
import `in`.emiguard.core.designsystem.components.CollectionTrendChart
import `in`.emiguard.core.designsystem.components.MetricCard
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.model.AuditLogEntry
import `in`.emiguard.core.model.DailyCollectionSummary
import `in`.emiguard.core.model.DashboardMetrics

@Composable
fun ReportsAndAuditScreen(
    metrics: DashboardMetrics,
    summaries: List<DailyCollectionSummary>,
    auditLogs: List<AuditLogEntry>
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = EmiGuardSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Md))
            Text("Reports & Audit Trail", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                MetricCard("Financed", InrFormatter.formatPaise(metrics.totalFinancedPaise), modifier = Modifier.weight(1f))
                MetricCard("Outstanding", InrFormatter.formatPaise(metrics.totalOutstandingPaise), modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
                MetricCard("Today", InrFormatter.formatPaise(metrics.todayCollectionsPaise), modifier = Modifier.weight(1f))
                MetricCard("This Month", InrFormatter.formatPaise(metrics.monthlyCollectionsPaise), modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            CollectionTrendChart(
                labels = if (summaries.isEmpty()) listOf("—") else summaries.map { it.dateKey.takeLast(5) },
                valuesPaise = if (summaries.isEmpty()) listOf(0L) else summaries.map { it.totalCollectedPaise }
            )
            Spacer(modifier = Modifier.height(EmiGuardSpacing.Sm))
            Text("Immutable Audit History", style = MaterialTheme.typography.titleMedium)
        }
        items(auditLogs, key = { it.logId }) { log ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(EmiGuardSpacing.Md)) {
                    Text(log.action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(log.summary, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${log.timestamp.take(19).replace('T', ' ')} • actor: ${log.actorUid}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
