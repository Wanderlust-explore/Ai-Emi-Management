package `in`.emiguard.feature.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import `in`.emiguard.core.designsystem.components.EmptyStateView
import `in`.emiguard.core.designsystem.components.SectionHeader
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing

object NotificationChannels {
    const val EMI_REMINDERS = "emiguard_reminders"
    const val PAYMENT_UPDATES = "emiguard_payments"

    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val reminders = NotificationChannel(
                EMI_REMINDERS,
                "EMI Installment Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Privacy-safe installment and due-date reminders."
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
            val payments = NotificationChannel(
                PAYMENT_UPDATES,
                "Payment & Receipt Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Confirmation updates for verified payments and disputes."
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(reminders)
            manager.createNotificationChannel(payments)
        }
    }
}

/**
 * Privacy-first FCM handler: omits sensitive balances and account numbers
 * from lock-screen notifications by default and stores rotated tokens safely
 * for authenticated session sync.
 */
class EmiGuardMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        NotificationChannels.ensureCreated(this)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val category = message.data["category"] ?: "REMINDER"
        val channelId = if (category == "PAYMENT") {
            NotificationChannels.PAYMENT_UPDATES
        } else {
            NotificationChannels.EMI_REMINDERS
        }

        // Lock-screen safe content: never expose rupee amounts or account numbers in preview
        val title = message.data["safeTitle"] ?: "EMIGuard Update"
        val body = message.data["safeBody"]
            ?: "Open EMIGuard securely to view your latest EMI account update."

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        val id = (message.messageId?.hashCode() ?: System.currentTimeMillis().toInt())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager.notify(id, notification)
    }

    override fun onNewToken(token: String) {
        // Store pending token locally in private app prefs; synced to backend only after authenticated session check.
        val prefs = getSharedPreferences("emiguard_fcm_pending", Context.MODE_PRIVATE)
        prefs.edit().putString("pending_token", token).apply()
    }
}

data class InAppNotificationItem(
    val id: String,
    val title: String,
    val body: String,
    val timestampLabel: String,
    val isUnread: Boolean = false
)

@Composable
fun NotificationPreferencesCard(
    lockScreenSafe: Boolean,
    upcomingEnabled: Boolean,
    onToggleLockScreenSafe: (Boolean) -> Unit,
    onToggleUpcoming: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(EmiGuardSpacing.Md), verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
            Text("Notification Privacy", style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hide amounts on lock screen", style = MaterialTheme.typography.bodyMedium)
                    Text("Recommended for financial privacy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = lockScreenSafe, onCheckedChange = onToggleLockScreenSafe)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Upcoming installment reminders", style = MaterialTheme.typography.bodyMedium)
                    Text("Receive privacy-safe due-date alerts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = upcomingEnabled, onCheckedChange = onToggleUpcoming)
            }
        }
    }
}

@Composable
fun NotificationHistoryCard(
    items: List<InAppNotificationItem>,
    onMarkRead: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val unreadCount = items.count { it.isUnread }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)) {
        SectionHeader(
            title = "Recent Updates",
            countLabel = if (unreadCount > 0) "$unreadCount unread" else items.size.toString()
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            if (items.isEmpty()) {
                EmptyStateView(
                    title = "No updates yet",
                    description = "Verified payment receipts, reminders, and dispute updates will appear here."
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    items.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = item.isUnread) { onMarkRead(item.id) }
                                .padding(EmiGuardSpacing.Md),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (item.isUnread) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                            )
                            Spacer(modifier = Modifier.width(EmiGuardSpacing.Sm))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        item.timestampLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    item.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < items.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}
