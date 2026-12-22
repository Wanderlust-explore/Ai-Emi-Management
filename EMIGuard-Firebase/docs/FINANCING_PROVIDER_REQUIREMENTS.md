# Financing Provider Requirements & Safety Boundaries

## Current Implementation Status
- **Active Adapter**: `SimulatedFinancingProvider` (`mode = SIMULATED_ONLY`).
- **Real OS Device Restrictions**: `REAL_DEVICE_RESTRICTIONS_ENABLED = false` (hard-disabled in both Kotlin and TypeScript).
- **NO** Device Owner bypasses, hidden surveillance, anti-removal hooks, factory-reset circumvention, or unauthorized consumer smartphone restrictions exist anywhere in this codebase.

## Mandatory Gates Before Any Real Provider Integration
1. Official written authorization from Google/Android/OEM financing programs applicable to India.
2. Independent legal review confirming compliance with Indian consumer protection, data privacy, and applicable RBI/NBFC guidelines (no compliance is claimed here without supporting legal evidence).
3. Explicit, informed, recorded customer consent prior to enrollment.
4. Physical-device safety validation guaranteeing uninterrupted emergency calling, retailer support access, dispute protection pause, safe restoration, and permanent release after full repayment.
