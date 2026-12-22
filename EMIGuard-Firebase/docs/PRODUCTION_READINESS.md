# Production Readiness Checklist

- [x] Dual independent Android app modules (`in.emiguard.admin`, `in.emiguard.customer`) created
- [x] Shared Kotlin `BigInteger` & TypeScript `BigInt` EMI engines verified against shared fixtures
- [x] Deterministic Firestore uniqueness locks & idempotency keys implemented
- [x] Zero-trust Firestore & Storage rules + Emulator test suite authored
- [x] Pure-TypeScript PDF 1.4 generator implemented
- [x] Hard-disabled real device restrictions (`SIMULATED_ONLY` adapter)
- [ ] Run GitHub Actions CI workflow with Java 17 + Android SDK to produce signed-off debug APKs
- [ ] Run Firebase Emulator Suite security-rule tests (`firebase/firestore.rules.test.ts`)
- [ ] Configure real `dev`, `staging`, and `prod` Firebase projects & `google-services.json` files
- [ ] Complete SHA-1/SHA-256 registration, Phone OTP verification, and Play Integrity App Check
- [ ] Set up Firebase Blaze billing alerts (with explicit owner approval)
- [ ] Complete legal review of customer agreements, KFS, privacy notice, and financing terms
- [ ] Execute physical-device QA checklist (TalkBack, font scale, offline wipe, QR scan)
- [ ] Configure release signing secrets & Play Store internal test track (explicit approval required)
