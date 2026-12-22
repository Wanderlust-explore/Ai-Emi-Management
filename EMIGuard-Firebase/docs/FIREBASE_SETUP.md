# Firebase Setup Guide (Dev / Staging / Prod)

> Do **not** enable Blaze billing or deploy production infrastructure without explicit project-owner approval.

## 1. Create Projects
Create three isolated Firebase projects:
- `emiguard-dev-<your-suffix>`
- `emiguard-staging-<your-suffix>`
- `emiguard-prod-<your-suffix>`

Update `.firebaserc` locally with your real project IDs.

## 2. Register Both Android Apps (in EACH environment)
| Flavor | Admin Package | Customer Package |
|---|---|---|
| `dev` | `in.emiguard.admin.dev` | `in.emiguard.customer.dev` |
| `staging` | `in.emiguard.admin.staging` | `in.emiguard.customer.staging` |
| `prod` | `in.emiguard.admin` | `in.emiguard.customer` |

Add SHA-1 and SHA-256 fingerprints (`./gradlew signingReport`) for Phone OTP, App Check, and dynamic linking.
Place downloaded `google-services.json` into:
- `app-admin/src/<flavor>/google-services.json`
- `app-customer/src/<flavor>/google-services.json`

## 3. Enable Firebase Services
- **Authentication**: Email/Password (enforce email verification) + Phone OTP.
- **Cloud Firestore**: Native mode in `asia-south1`.
- **Cloud Storage**: Private bucket in `asia-south1`.
- **Cloud Functions**: Gen 2 TypeScript (`asia-south1`, Node 22) — **requires Blaze billing**.
- **Cloud Messaging (FCM)**: Default enabled.
- **App Check**: Debug provider for local/dev; Play Integrity for staging/prod.
- **Crashlytics**: Enable after first debug build upload.

## 4. Local Emulator Suite (Free, Requires Java 17+)
```bash
firebase emulators:start --config firebase.json --project demo-emiguard-test
```
Android emulators connect automatically to `10.0.2.2` when `USE_FIREBASE_EMULATORS = true` (`dev` flavor).

## 5. Deploy Rules & Indexes (Only When Approved)
```bash
firebase deploy --only firestore:rules,firestore:indexes,storage:rules --project staging
```
