-- EMIGuard Universal Android Compatibility Registry — Standalone Supabase Mirror Schema
-- Purpose: Optional SQL bridge for the user's EXTERNAL Supabase-based EMI repository.
-- Note: This file was NOT executed against any live Supabase project (not connected in this workspace).
-- Review role/claim mappings before applying via Supabase SQL Editor or migration CLI.

create type public.compatibility_status as enum (
  'UNTESTED',
  'TESTING_IN_PROGRESS',
  'COMPATIBLE_ORDINARY_MANAGEMENT',
  'AUTHORIZED_FINANCING_COMPATIBLE',
  'PARTIALLY_SUPPORTED',
  'UNSUPPORTED',
  'REGRESSION_DETECTED'
);

create type public.compatibility_test_outcome as enum (
  'NOT_RUN',
  'PASS',
  'FAIL',
  'BLOCKED'
);

create type public.financing_provider_kind as enum (
  'COMPANY_OWNED_MANAGED_TEST',
  'AUTHORIZED_DEVICE_LOCK_MANAGER',
  'AUTHORIZED_OEM_FINANCING',
  'SIMULATED_DEV',
  'UNSUPPORTED_DEVICE'
);

create table if not exists public.device_compatibility_registry (
  entry_id text primary key,
  organization_id text not null,
  manufacturer text not null,
  brand text not null,
  model text not null,
  android_version int not null check (android_version >= 26),
  firmware_version text not null,
  supported_features jsonb not null default '[]'::jsonb,
  enrollment_test public.compatibility_test_outcome not null default 'NOT_RUN',
  emergency_access_test public.compatibility_test_outcome not null default 'NOT_RUN',
  restoration_test public.compatibility_test_outcome not null default 'NOT_RUN',
  offline_recovery_test public.compatibility_test_outcome not null default 'NOT_RUN',
  permanent_release_test public.compatibility_test_outcome not null default 'NOT_RUN',
  last_tested_date timestamptz,
  app_version text not null default '',
  evidence_uri text not null default '',
  known_limitations jsonb not null default '[]'::jsonb,
  authorization_evidence_present boolean not null default false,
  status public.compatibility_status not null default 'UNTESTED',
  updated_by_uid text not null,
  updated_at timestamptz not null default now(),

  -- Enforce safety invariant: AUTHORIZED_FINANCING_COMPATIBLE requires all 5 PASS tests + authorization evidence.
  constraint chk_authorized_financing_requires_full_qa check (
    status <> 'AUTHORIZED_FINANCING_COMPATIBLE'
    or (
      enrollment_test = 'PASS'
      and emergency_access_test = 'PASS'
      and restoration_test = 'PASS'
      and offline_recovery_test = 'PASS'
      and permanent_release_test = 'PASS'
      and authorization_evidence_present = true
      and length(trim(evidence_uri)) > 0
      and length(trim(firmware_version)) > 0
    )
  )
);

create index if not exists idx_compat_org_oem_sdk
  on public.device_compatibility_registry (organization_id, manufacturer, android_version);

create index if not exists idx_compat_status
  on public.device_compatibility_registry (organization_id, status);

alter table public.device_compatibility_registry enable row level security;

-- Active organization staff can read compatibility records for their org.
create policy "staff_read_org_compatibility"
  on public.device_compatibility_registry
  for select
  using (
    auth.jwt() ->> 'organization_id' = organization_id
    and (auth.jwt() ->> 'role') in ('OWNER', 'ADMIN', 'BRANCH_MANAGER', 'SALES', 'COLLECTION', 'ACCOUNTANT', 'AUDITOR')
  );

-- Direct client inserts/updates/deletes are denied; route mutations through Edge Function / service role with audit logging.
create policy "deny_client_writes_compatibility"
  on public.device_compatibility_registry
  for all
  using (false)
  with check (false);
