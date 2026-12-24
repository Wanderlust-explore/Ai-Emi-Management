import { useCallback, useEffect, useState } from 'react';
import {
  FirebaseServices,
  StaffRole,
  callCloudFunction,
  formatInrFromPaise,
  hasControlTier,
} from '../../lib/firebase';
import { ConfirmActionModal } from './ConfirmActionModal';
import {
  EmptyState,
  ErrorBanner,
  LoadingState,
  SimulationBanner,
  extractErrorMessage,
  formatDateTime,
} from './SharedStates';
import type {
  AdminNavSection,
  AgreementSummary,
  ControlDashboardData,
  DeviceControlState,
  DeviceHealthItem,
  DisputeItem,
} from './types';

// ---------------------------------------------------------------------------
// Page 1: Dashboard
// ---------------------------------------------------------------------------
export function DashboardPage({
  services,
  organizationId,
  onNavigate,
}: {
  services: FirebaseServices;
  organizationId: string;
  onNavigate: (section: AdminNavSection) => void;
}) {
  const [data, setData] = useState<ControlDashboardData | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<{ organizationId: string }, ControlDashboardData>(
        services,
        'getControlDashboard',
        { organizationId }
      );
      setData(res);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [services, organizationId]);

  useEffect(() => {
    void load();
  }, [load]);

  if (loading) return <LoadingState label="Loading live dashboard metrics from Cloud Functions…" />;
  if (error) return <ErrorBanner message={error} onRetry={() => void load()} />;
  if (!data) return <EmptyState title="No dashboard data" detail="No control summary was returned for this organization." />;

  const c = data.counts;
  return (
    <div className="space-y-6">
      <SimulationBanner active={data.simulationMode} />

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {[
          { label: 'Overdue accounts', value: c.overdueAccounts, hint: `of ${c.totalAgreements} agreements`, target: 'customers' as AdminNavSection },
          { label: 'Pending approvals', value: c.pendingApprovals, hint: 'two-person queue', target: 'approvals' as AdminNavSection },
          { label: 'Failed commands', value: c.failedCommands, hint: `${c.pendingConfirmations} awaiting device`, target: 'health' as AdminNavSection },
          { label: 'Restoration timers', value: c.activeRestorationTimers, hint: `${c.restorationBreaches} SLA breach(es)`, target: 'restoration' as AdminNavSection },
        ].map((card) => (
          <button
            key={card.label}
            type="button"
            onClick={() => onNavigate(card.target)}
            className="rounded-xl border border-[#E5E7EB] bg-white p-5 text-left transition-colors hover:border-[#D1D5DB] cursor-pointer"
          >
            <p className="text-xs font-medium text-[#6B7280]">{card.label}</p>
            <p className="mt-2 text-2xl font-semibold text-[#111827] tabular-nums">{card.value}</p>
            <p className="mt-1 text-xs text-[#6B7280]">{card.hint}</p>
          </button>
        ))}
      </div>

      <section className="rounded-xl border border-[#E5E7EB] bg-white p-6">
        <h2 className="text-base font-semibold text-[#111827]">DPD distribution</h2>
        <p className="mt-1 text-xs text-[#6B7280]">
          No restriction before 30 DPD. Partial restriction only after advance notice. Full restriction only at 60+ DPD with two-person approval.
        </p>
        <div className="mt-5 grid grid-cols-2 gap-4 sm:grid-cols-4">
          {[
            ['0 DPD (Current)', c.dpdBuckets.dpd0],
            ['1–29 DPD (No Lock)', c.dpdBuckets.dpd1To29],
            ['30–59 DPD (Partial Only)', c.dpdBuckets.dpd30To59],
            ['60+ DPD (Full Eligible)', c.dpdBuckets.dpd60Plus],
          ].map(([label, val]) => (
            <div key={String(label)} className="border-t border-[#E5E7EB] pt-3">
              <div className="text-xs text-[#6B7280]">{label}</div>
              <div className="mt-1 text-xl font-semibold text-[#111827] tabular-nums">{val}</div>
            </div>
          ))}
        </div>
      </section>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <button
          type="button"
          onClick={() => onNavigate('disputes')}
          className="rounded-xl border border-[#E5E7EB] bg-white p-5 text-left hover:border-[#D1D5DB] cursor-pointer"
        >
          <p className="text-xs text-[#6B7280]">Open disputes (paused)</p>
          <p className="mt-1 text-xl font-semibold text-[#111827] tabular-nums">{c.openDisputes}</p>
        </button>
        <button
          type="button"
          onClick={() => onNavigate('location')}
          className="rounded-xl border border-[#E5E7EB] bg-white p-5 text-left hover:border-[#D1D5DB] cursor-pointer"
        >
          <p className="text-xs text-[#6B7280]">Active alerts (never auto-lock)</p>
          <p className="mt-1 text-xl font-semibold text-[#111827] tabular-nums">{c.activeAlerts}</p>
        </button>
        <div className="rounded-xl border border-[#E5E7EB] bg-white p-5">
          <p className="text-xs text-[#6B7280]">Access tier</p>
          <p className="mt-1 text-sm font-mono font-semibold text-[#111827]">
            {data.webRole} ({data.role})
          </p>
          <p className="mt-1 text-xs text-[#6B7280]">Updated {formatDateTime(data.generatedAt)}</p>
        </div>
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 2: Customers & Agreements
// ---------------------------------------------------------------------------
const CONTROL_STATES: Array<DeviceControlState | 'ALL'> = [
  'ALL',
  'CONSENT_PENDING',
  'ENROLLED',
  'OVERDUE',
  'WARNED',
  'PARTLY_RESTRICTED',
  'RESTRICTED',
  'DISPUTE_PAUSED',
  'RELEASE_PENDING',
  'RELEASED',
];

export function CustomersAgreementsPage({
  services,
  organizationId,
  onSelectAgreement,
}: {
  services: FirebaseServices;
  organizationId: string;
  onSelectAgreement: (agreementId: string) => void;
}) {
  const [search, setSearch] = useState('');
  const [dpdGroup, setDpdGroup] = useState<'ALL' | '0' | '1-29' | '30-59' | '60+'>('ALL');
  const [stateFilter, setStateFilter] = useState<DeviceControlState | 'ALL'>('ALL');
  const [page, setPage] = useState(1);
  const pageSize = 15;

  const [items, setItems] = useState<AgreementSummary[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<
        Record<string, unknown>,
        { items: AgreementSummary[]; total: number; page: number; pageSize: number }
      >(services, 'listControlAgreements', {
        organizationId,
        search,
        dpdGroup,
        stateFilter,
        page,
        pageSize,
      });
      setItems(res.items);
      setTotal(res.total);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [services, organizationId, search, dpdGroup, stateFilter, page]);

  useEffect(() => {
    void load();
  }, [load]);

  const totalPages = Math.max(1, Math.ceil(total / pageSize));

  return (
    <div className="space-y-5">
      <div className="grid grid-cols-1 gap-3 rounded-xl border border-[#E5E7EB] bg-white p-4 sm:grid-cols-4">
        <input
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(1);
          }}
          placeholder="Search agreement, customer, device…"
          className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm sm:col-span-2"
        />
        <select
          value={dpdGroup}
          onChange={(e) => {
            setDpdGroup(e.target.value as 'ALL' | '0' | '1-29' | '30-59' | '60+');
            setPage(1);
          }}
          className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm"
        >
          <option value="ALL">All DPD groups</option>
          <option value="0">0 DPD</option>
          <option value="1-29">1–29 DPD</option>
          <option value="30-59">30–59 DPD</option>
          <option value="60+">60+ DPD</option>
        </select>
        <select
          value={stateFilter}
          onChange={(e) => {
            setStateFilter(e.target.value as DeviceControlState | 'ALL');
            setPage(1);
          }}
          className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm"
        >
          {CONTROL_STATES.map((s) => (
            <option key={s} value={s}>
              {s === 'ALL' ? 'All control states' : s}
            </option>
          ))}
        </select>
      </div>

      {loading ? (
        <LoadingState label="Loading agreements…" />
      ) : error ? (
        <ErrorBanner message={error} onRetry={() => void load()} />
      ) : items.length === 0 ? (
        <EmptyState
          title="No matching agreements"
          detail="No agreements match the selected filters in Firestore for this organization."
        />
      ) : (
        <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
          <table className="w-full min-w-[880px] border-collapse text-left text-sm">
            <thead>
              <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
                <th className="px-4 py-3">Agreement / Device</th>
                <th className="px-4 py-3">Customer</th>
                <th className="px-4 py-3 text-right">Balance</th>
                <th className="px-4 py-3">Due date</th>
                <th className="px-4 py-3 text-right">DPD</th>
                <th className="px-4 py-3">Consent</th>
                <th className="px-4 py-3">Control state</th>
                <th className="px-4 py-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#F3F4F6]">
              {items.map((row) => (
                <tr key={row.agreementId} className="hover:bg-[#F9FAFB]">
                  <td className="px-4 py-3">
                    <div className="font-mono text-xs font-medium text-[#111827]">{row.agreementId}</div>
                    <div className="text-xs text-[#6B7280]">{row.deviceModel}</div>
                  </td>
                  <td className="px-4 py-3 text-[#374151]">{row.customerName}</td>
                  <td className="px-4 py-3 text-right font-mono tabular-nums text-[#111827]">
                    {formatInrFromPaise(row.outstandingPaise)}
                  </td>
                  <td className="px-4 py-3 text-xs font-mono text-[#4B5563]">{row.dueDate}</td>
                  <td className="px-4 py-3 text-right font-mono tabular-nums text-[#111827]">{row.dpd}</td>
                  <td className="px-4 py-3 text-xs text-[#374151]">
                    {row.consentCaptured ? 'Captured' : 'Pending'}
                    {row.locationConsentCaptured ? ' · Loc OK' : ''}
                  </td>
                  <td className="px-4 py-3">
                    <div className="font-mono text-xs text-[#111827]">{row.controlState}</div>
                    {row.pendingConfirmationCount > 0 && (
                      <div className="text-[11px] text-[#92400E]">
                        {row.pendingConfirmationCount} pending device confirmation
                      </div>
                    )}
                    {row.isPermanentlyReleased && (
                      <div className="text-[11px] text-[#166534]">Cannot be re-locked</div>
                    )}
                  </td>
                  <td className="px-4 py-3 text-right">
                    <button
                      type="button"
                      onClick={() => onSelectAgreement(row.agreementId)}
                      className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-1.5 text-xs font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer whitespace-nowrap"
                    >
                      Controls
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <div className="flex items-center justify-between border-t border-[#E5E7EB] px-4 py-3 text-xs text-[#6B7280]">
            <span>
              Page {page} of {totalPages} · {total} total
            </span>
            <div className="flex gap-2">
              <button
                type="button"
                disabled={page <= 1}
                onClick={() => setPage((p) => Math.max(1, p - 1))}
                className="rounded-md border border-[#D1D5DB] px-2.5 py-1 disabled:opacity-40 cursor-pointer"
              >
                Prev
              </button>
              <button
                type="button"
                disabled={page >= totalPages}
                onClick={() => setPage((p) => Math.min(totalPages, p + 1))}
                className="rounded-md border border-[#D1D5DB] px-2.5 py-1 disabled:opacity-40 cursor-pointer"
              >
                Next
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 3: Device Health
// ---------------------------------------------------------------------------
export function DeviceHealthPage({
  services,
  organizationId,
}: {
  services: FirebaseServices;
  organizationId: string;
}) {
  const [items, setItems] = useState<DeviceHealthItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<{ organizationId: string }, { items: DeviceHealthItem[] }>(
        services,
        'listDeviceHealth',
        { organizationId }
      );
      setItems(res.items);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [services, organizationId]);

  useEffect(() => {
    void load();
  }, [load]);

  if (loading) return <LoadingState label="Loading device health snapshots…" />;
  if (error) return <ErrorBanner message={error} onRetry={() => void load()} />;
  if (items.length === 0) {
    return (
      <EmptyState
        title="No device health snapshots yet"
        detail="Devices report heartbeat, app version, granted/missing permissions, and connectivity once enrolled."
      />
    );
  }

  return (
    <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
      <table className="w-full min-w-[920px] border-collapse text-left text-sm">
        <thead>
          <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
            <th className="px-4 py-3">Device / Agreement</th>
            <th className="px-4 py-3">Last seen</th>
            <th className="px-4 py-3">Version</th>
            <th className="px-4 py-3">Connectivity</th>
            <th className="px-4 py-3">Provider mode</th>
            <th className="px-4 py-3">Permissions</th>
            <th className="px-4 py-3 text-right">Queue / Retries</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-[#F3F4F6]">
          {items.map((d) => {
            const perms = Object.entries(d.permissions ?? {});
            const granted = perms.filter(([, ok]) => ok).map(([k]) => k);
            const missing = perms.filter(([, ok]) => !ok).map(([k]) => k);
            return (
              <tr key={d.deviceId}>
                <td className="px-4 py-3">
                  <div className="font-mono text-xs font-medium text-[#111827]">{d.deviceId}</div>
                  <div className="font-mono text-[11px] text-[#6B7280]">{d.agreementId}</div>
                </td>
                <td className="px-4 py-3 text-xs text-[#374151]">{formatDateTime(d.lastSeenAt)}</td>
                <td className="px-4 py-3 font-mono text-xs text-[#111827]">{d.appVersion || '—'}</td>
                <td className="px-4 py-3 font-mono text-xs text-[#111827]">{d.connectivity}</td>
                <td className="px-4 py-3 font-mono text-xs text-[#4B5563]">{d.providerMode}</td>
                <td className="px-4 py-3 text-xs">
                  <div className="text-[#166534]">Granted: {granted.length ? granted.join(', ') : 'None'}</div>
                  <div className="text-[#991B1B]">Missing: {missing.length ? missing.join(', ') : 'None'}</div>
                </td>
                <td className="px-4 py-3 text-right font-mono text-xs tabular-nums">
                  <div>{d.commandQueueSize} pending</div>
                  <div className="text-[#6B7280]">
                    {d.maxRetries} retry(s) · {d.failedCount} failed
                  </div>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 6: Disputes
// ---------------------------------------------------------------------------
export function DisputesPage({
  services,
  organizationId,
  staffRole,
}: {
  services: FirebaseServices;
  organizationId: string;
  staffRole: StaffRole;
}) {
  const [items, setItems] = useState<DisputeItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [pendingAction, setPendingAction] = useState<{
    disputeId: string;
    agreementId: string;
    action: 'OPEN' | 'RESOLVE';
  } | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<{ organizationId: string }, { items: DisputeItem[] }>(
        services,
        'listDisputesAdmin',
        { organizationId }
      );
      setItems(res.items);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [services, organizationId]);

  useEffect(() => {
    void load();
  }, [load]);

  const canPause = hasControlTier(staffRole, 'operator');
  const canResolve = hasControlTier(staffRole, 'approver');

  const execute = async (reason: string) => {
    if (!pendingAction) return;
    setBusy(true);
    setNotice(null);
    try {
      await callCloudFunction(services, 'updateControlDisputeState', {
        organizationId,
        agreementId: pendingAction.agreementId,
        disputeId: pendingAction.disputeId,
        action: pendingAction.action,
        reason,
      });
      setNotice(
        pendingAction.action === 'OPEN'
          ? 'Dispute marked active — backend paused escalation.'
          : 'Dispute resolved and control state restored.'
      );
      setPendingAction(null);
      await load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingState label="Loading disputes…" />;
  if (error) return <ErrorBanner message={error} onRetry={() => void load()} />;

  return (
    <div className="space-y-4">
      {notice && (
        <div className="rounded-lg border border-[#BBF7D0] bg-[#F0FDF4] px-4 py-3 text-sm text-[#166534]">
          {notice}
        </div>
      )}

      {items.length === 0 ? (
        <EmptyState
          title="No customer disputes"
          detail="When a customer raises a dispute, escalation automatically pauses until an approver resolves it."
        />
      ) : (
        <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
          <table className="w-full min-w-[760px] border-collapse text-left text-sm">
            <thead>
              <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
                <th className="px-4 py-3">Dispute / Agreement</th>
                <th className="px-4 py-3">Subject</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Created</th>
                <th className="px-4 py-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#F3F4F6]">
              {items.map((d) => {
                const isResolved = d.status === 'RESOLVED' || d.status === 'CLOSED';
                const agreementId = d.agreementId ?? '';
                return (
                  <tr key={d.disputeId}>
                    <td className="px-4 py-3">
                      <div className="font-mono text-xs text-[#111827]">{d.disputeId}</div>
                      <div className="font-mono text-[11px] text-[#6B7280]">{agreementId || '—'}</div>
                    </td>
                    <td className="px-4 py-3">
                      <div className="font-medium text-[#111827]">{d.subject || d.category || 'Dispute'}</div>
                      <div className="text-xs text-[#6B7280] line-clamp-2">{d.description || d.resolutionNote || ''}</div>
                    </td>
                    <td className="px-4 py-3 font-mono text-xs text-[#111827]">
                      {d.status || 'OPEN'}
                      {!isResolved && <div className="font-sans text-[11px] text-[#92400E]">Escalation paused</div>}
                    </td>
                    <td className="px-4 py-3 text-xs text-[#6B7280]">{formatDateTime(d.createdAt)}</td>
                    <td className="px-4 py-3 text-right space-x-2 whitespace-nowrap">
                      {!isResolved && agreementId && canPause && d.status !== 'UNDER_REVIEW' && (
                        <button
                          type="button"
                          onClick={() => setPendingAction({ disputeId: d.disputeId, agreementId, action: 'OPEN' })}
                          className="rounded-lg border border-[#D1D5DB] bg-white px-2.5 py-1.5 text-xs font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer"
                        >
                          Pause Escalation
                        </button>
                      )}
                      {!isResolved && agreementId && canResolve && (
                        <button
                          type="button"
                          onClick={() => setPendingAction({ disputeId: d.disputeId, agreementId, action: 'RESOLVE' })}
                          className="rounded-lg bg-[#E65100] px-2.5 py-1.5 text-xs font-medium text-white hover:bg-[#CC4700] cursor-pointer"
                        >
                          Resolve
                        </button>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

      <ConfirmActionModal
        open={Boolean(pendingAction)}
        title={pendingAction?.action === 'RESOLVE' ? 'Resolve dispute' : 'Pause escalation for dispute'}
        description={
          pendingAction?.action === 'RESOLVE'
            ? 'Resolving this dispute records your resolution note and restores the agreement state machine.'
            : 'Keeping an open dispute prevents any partial or full restriction from being applied.'
        }
        confirmLabel={pendingAction?.action === 'RESOLVE' ? 'Confirm resolution' : 'Pause escalation'}
        busy={busy}
        onClose={() => setPendingAction(null)}
        onConfirm={execute}
      />
    </div>
  );
}
