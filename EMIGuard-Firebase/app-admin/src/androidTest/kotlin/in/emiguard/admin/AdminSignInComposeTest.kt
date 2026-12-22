package `in`.emiguard.admin

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import `in`.emiguard.core.designsystem.theme.EmiGuardTheme
import `in`.emiguard.feature.auth.AuthUiState
import `in`.emiguard.feature.auth.SignInScreen
import org.junit.Rule
import org.junit.Test

class AdminSignInComposeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun displaysAdminBrandingAndEmailSignInForm() {
        composeRule.setContent {
            EmiGuardTheme {
                SignInScreen(
                    appTitle = "EMIGuard Admin",
                    subtitle = "Shivam Electronics • Authorized Staff Console",
                    uiState = AuthUiState(),
                    showCustomerOnboarding = false,
                    onEmailSignIn = { _, _ -> },
                    onForgotPassword = {},
                    onRedeemInvite = { _, _, _ -> }
                )
            }
        }
        composeRule.onNodeWithText("EMIGuard Admin").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in securely").assertIsDisplayed()
    }
}
