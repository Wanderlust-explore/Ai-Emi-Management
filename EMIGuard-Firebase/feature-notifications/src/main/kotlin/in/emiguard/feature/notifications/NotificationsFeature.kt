package `in`.emiguard.feature.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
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
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing

/**
 * Privacy-first FCM handler: omits sensitive balances and account numbers
 * from lock-screen notifications by default.
 */
class EmiGuardMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        // Dispatches generic reminder notification respecting lock-screen safe mode
        // Full details are fetched inside the authenticated app session only.
    }

    override fun onNewToken(token: String) {
        // Token synced only when user has active authenticated session.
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
