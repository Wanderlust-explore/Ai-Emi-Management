# QR Account-Linking & Onboarding Report — EMIGuard-Firebase

**Date**: 2026-12-22

## 1. Purpose & Strict Boundary
QR invitations exist solely to associate a signed-in customer account with their specific retailer EMI agreement (`emiguard://invite?org=<orgId>&code=<EG-...>`). Invitations **never** contain PII, balances, phone numbers, or Android device-management/provisioning tokens.

## 2. Backend Safeguards Implemented (`ISS-010`)
- **Entropy**: Upgraded `createCustomerInvitation` to `crypto.randomBytes(16)` (**128-bit cryptographic entropy**, format `^EG-[A-F0-9]{32}$`).
- **TTL**: Defaults to **24 hours**, capped between `1` and `72` hours.
- **Storage & Logging**: Only SHA-256 hash stored in `customer_invitations`; audit logs record `inviteHash.slice(0, 8)` only — raw invite codes are never persisted.
- **Binding**: Verifies `agreement.organizationId === orgId && agreement.customerId === customerId`.
- **Redemption Checks**: Rejects cross-tenant URIs, expired/revoked/redeemed invites, unaccepted consent, and malformed payloads.
- **Rate Limiting**: Persisted per-UID bucket (`invitation_rate_limits/{bucketId}`, max 5 failed attempts / 15-minute window → commits increment before throwing `resource-exhausted`). Cleared on successful redemption.

## 3. Payload Validation (`parseAndValidateQrInvitePayload` & `QrInviteParser`)
- Safely wraps `decodeURIComponent` in `try/catch` (malformed percent-encoding returns `null`).
- Rejects forbidden MDM/provisioning/PII parameters (e.g. `PROVISIONING_DEVICE_ADMIN`, `phone`, etc.).
- Android `AuthViewModel.redeemCustomerInvite` rejects unsafe `emiguard://` payloads before making network calls and requires signed-in auth first.

## 4. Android Onboarding Flows (`ISS-007`)
- **Deep Link**: `CustomerMainActivity` uses `android:launchMode="singleTop"`, reads `intent?.dataString` in `onCreate` and `onNewIntent`, and forwards to `AuthViewModel.handleDeepLinkUri`.
- **Phone OTP**: Added `PhoneAuthProvider` mode (`mode == 1`) in `SignInScreen` wired to SMS send/verify callbacks in both Admin and Customer apps.
- **Remaining Item (`PARTIAL`)**: Live CameraX + ML Kit camera viewfinder composable for scanning physical QR prints awaits Android Studio/camera-hardware implementation and testing (`ISS-011`).

## 5. Verification Status
- **Passed (Node.js)**: 128-bit regex, zero raw-token persistence, valid URI parse, MDM/PII/malformed URI rejection, cross-tenant rejection, revocation rejection, and lockout on 6th failed attempt.
- **Not Executed**: Android Phone OTP SMS verification and deep-link intent launch tests (await `ISS-011` and `ISS-020`).
