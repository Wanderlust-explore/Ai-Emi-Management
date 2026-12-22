# Privacy, Data Minimization & Customer Consent

- Collect only fields required for retail EMI financing (`fullName`, `phone`, `address`, optional `email`, consented KYC references).
- Timestamp every customer consent in `organizations/{orgId}/customer_consents`.
- Keep KYC documents and signatures inside private Cloud Storage paths — never store base64 blobs in Firestore and never expose public download URLs.
- Embed **zero PII or financial totals** inside onboarding QR payloads.
- Default `lockScreenSafeMode = true` so FCM reminders omit balances and agreement numbers on locked devices.
- Wipe local Room cache immediately upon logout, account switch, or staff revocation.
- Never log raw phone numbers, invite codes, OTPs, tokens, or IMEIs in production builds (`SafeLogger`).
