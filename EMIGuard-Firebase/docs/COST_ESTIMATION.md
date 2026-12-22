# Firebase Cost Estimation & Optimization

## Built-In Cost Controls
- Bounded Firestore queries (`.limit(50)` / `.limit(60)`), no full-collection listeners.
- Server-maintained `daily_collection_summaries` rollups instead of scanning all payments per dashboard open.
- Private Cloud Storage compressed uploads (< 5 MB image cap).
- Cloud Functions Gen 2 configured with `region: asia-south1`, `memory: 256MiB`, `maxInstances: 10`.
- Idempotent keys prevent retried duplicate writes and notification storms.

## Billing Requirements
- **Spark (Free Tier)**: Auth (limited SMS), Firestore, Storage (limited), Hosting, Emulator Suite.
- **Blaze (Pay-as-you-go Required)**: Cloud Functions v2 deployment, outbound networking, larger Phone OTP SMS volumes, higher Firestore/Storage usage.

> **Important**: Firebase Budget Alerts send notifications only — they are **not guaranteed spending caps**.

## Estimated Monthly Workload (Rough Planning Ranges)
| Customers | Est. Firestore Reads | Est. Firestore Writes | Storage (KYC + PDFs) | Cloud Function Calls | Notes |
|---|---|---|---|---|---|
| 100 | ~150k | ~10k | ~0.5 GB | ~5k | Fits mostly within free allowances (excl. Blaze req. for Functions) |
| 1,000 | ~1.5M | ~80k | ~4 GB | ~40k | Low Blaze cost; monitor Phone OTP SMS |
| 10,000 | ~12M | ~700k | ~40 GB | ~350k | Add pagination cursors + Cloud Storage lifecycle rules |
| 100,000 | ~100M+ | ~6M+ | ~400 GB | ~3M+ | Partition summaries by branch/month; review dedicated SLA |
