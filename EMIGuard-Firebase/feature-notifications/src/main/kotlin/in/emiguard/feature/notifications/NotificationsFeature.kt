package `in`.emiguard.feature.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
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

@Composable
fun NotificationPreferencesCard(
    lockScreenSafe: Boolean,
    upcomingEnabled: Boolean,
    onToggleLockScreenSafe: (Boolean) -> Unit,
    onToggleUpcoming: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Upcoming installment reminders", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = upcomingEnabled, onCheckedChange = onToggleUpcoming)
            }
        }
    }
}
