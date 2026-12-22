package `in`.emiguard.customer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.feature.auth.AuthUiState
import `in`.emiguard.feature.auth.SignInScreen
import org.junit.Rule
import org.junit.Test

class CustomerOnboardingComposeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun displaysCustomerQrOnboardingOption() {
        composeRule.setContent {
            EmiGuardTheme {
                SignInScreen(
                    appTitle = "EMIGuard",
                    subtitle = "Shivam Electronics • Customer EMI Account",
                    uiState = AuthUiState(),
                    showCustomerOnboarding = true,
                    onEmailSignIn = { _, _ -> },
                    onForgotPassword = {},
                    onRedeemInvite = { _, _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("EMIGuard").assertIsDisplayed()
        composeRule.onNodeWithText("QR / Invite Code").assertIsDisplayed()
    }
}
