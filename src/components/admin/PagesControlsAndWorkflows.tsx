import { FormEvent, useCallback, useEffect, useState } from 'react';
import { Copy, Check, Download } from 'lucide-react';
import {
  FirebaseServices,
  StaffRole,
  callCloudFunction,
  formatInrFromPaise,
  hasControlTier,
  newIdempotencyKey,
} from '../../lib/firebase';
import { ConfirmActionModal } from './ConfirmActionModal';
import {
  EmptyState,
  ErrorBanner,
  LoadingState,
  SimulationBanner,
  extractErrorMessage,
  formatDateTime,
  formatSecondsCountdown,
} from './SharedStates';
import type {
  AdminAlertItem,
  AgreementDetailResponse,
  ApprovalItem,
  AuditLogItem,
  LocationSampleItem,
  NoticeKind,
  OfflineReleaseToken,
  RestorationTimerItem,
  SharedRestrictionConfig,
} from './types';

// ---------------------------------------------------------------------------
// Page 4: Controls (Timeline, Notices, Actions, Pending-until-confirmed)
// ---------------------------------------------------------------------------
export function ControlsPage({
  services,
  organizationId,
  staffRole,
  initialAgreementId,
}: {
  services: FirebaseServices;
  organizationId: string;
  staffRole: StaffRole;
  initialAgreementId: string;
}) {
  const [agreementInput, setAgreementInput] = useState(initialAgreementId);
  const [activeId, setActiveId] = useState(initialAgreementId);
  const [detail, setDetail] = useState<AgreementDetailResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [noticeKind, setNoticeKind] = useState<NoticeKind>('WARNING_30_DPD');
  const [noticeChannel, setNoticeChannel] = useState<'PUSH' | 'SMS' | 'EMAIL' | 'IN_APP'>('SMS');
  const [noticeMsg, setNoticeMsg] = useState('');

  const [modal, setModal] = useState<{
    kind: 'SEND_NOTICE' | 'REQUEST_FULL' | 'UNLOCK' | 'STOP_RING' | 'RELEASE';
    title: string;
    description: string;
    confirmLabel: string;
    danger?: boolean;
  } | null>(null);

  const canOperate = hasControlTier(staffRole, 'operator');
  const canApproveOrRelease = hasControlTier(staffRole, 'approver');

  const load = useCallback(
    async (id: string) => {
      if (!id.trim()) return;
      setLoading(true);
      setError(null);
      try {
        const res = await callCloudFunction<
          { organizationId: string; agreementId: string },
          AgreementDetailResponse
        >(services, 'getControlAgreementDetail', { organizationId, agreementId: id.trim() });
        setDetail(res);
      } catch (err) {
        setDetail(null);
        setError(extractErrorMessage(err));
      } finally {
        setLoading(false);
      }
    },
    [services, organizationId]
  );

  useEffect(() => {
    if (activeId) void load(activeId);
  }, [activeId, load]);

  const handleConfirmAction = async (reason: string) => {
    if (!modal || !detail) return;
    setBusy(true);
    setFeedback(null);
    setError(null);
    try {
      const idempotencyKey = newIdempotencyKey(modal.kind.toLowerCase());
      if (modal.kind === 'SEND_NOTICE') {
        await callCloudFunction(services, 'sendControlNotice', {
          organizationId,
          agreementId: detail.record.agreementId,
          kind: noticeKind,
          channel: noticeChannel,
          message: noticeMsg.trim() || `EMI advance notice (${noticeKind})`,
          reason,
          idempotencyKey,
        });
        setNoticeMsg('');
        setFeedback('Notice queued and logged in audit trail.');
      } else if (modal.kind === 'REQUEST_FULL') {
        await callCloudFunction(services, 'requestFullRestriction', {
          organizationId,
          agreementId: detail.record.agreementId,
          reason,
          idempotencyKey,
        });
        setFeedback('Two-person approval request submitted. A different approver must review it.');
      } else {
        const actionMap: Record<'UNLOCK' | 'STOP_RING' | 'RELEASE', 'UNLOCK' | 'STOP_RING' | 'RELEASE'> = {
          UNLOCK: 'UNLOCK',
          STOP_RING: 'STOP_RING',
          RELEASE: 'RELEASE',
        };
        const res = await callCloudFunction<
          Record<string, unknown>,
          { commandId: string; status: string }
        >(services, 'issueProtectiveCommand', {
          organizationId,
          agreementId: detail.record.agreementId,
          action: actionMap[modal.kind],
          reason,
          idempotencyKey,
        });
        setFeedback(
          `Command ${res.commandId} queued (${res.status} — awaiting device confirmation, never marked done early).`
        );
      }
      setModal(null);
      await load(detail.record.agreementId);
    } catch (err) {
      setError(extractErrorMessage(err));
      setModal(null);
    } finally {
      setBusy(false);
    }
  };

  const simulateConfirm = async (commandId: string) => {
    if (!detail) return;
    setBusy(true);
    setError(null);
    try {
      await callCloudFunction(services, 'confirmDeviceCommandExecution', {
        organizationId,
        commandId,
        success: true,
      });
      setFeedback(`Device confirmation recorded for ${commandId}.`);
      await load(detail.record.agreementId);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-6">
      <form
        onSubmit={(e: FormEvent) => {
          e.preventDefault();
          setActiveId(agreementInput.trim());
        }}
        className="flex flex-wrap gap-3 rounded-xl border border-[#E5E7EB] bg-white p-4"
      >
        <input
          value={agreementInput}
          onChange={(e) => setAgreementInput(e.target.value)}
          placeholder="Enter Agreement ID to inspect controls…"
          className="min-w-[220px] flex-1 rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono"
        />
        <button
          type="submit"
          className="rounded-lg bg-[#111827] px-4 py-2 text-sm font-medium text-white hover:bg-[#1F2937] cursor-pointer"
        >
          Load agreement
        </button>
      </form>

      {feedback && (
        <div className="rounded-lg border border-[#BBF7D0] bg-[#F0FDF4] px-4 py-3 text-sm text-[#166534]">
          {feedback}
        </div>
      )}
      {error && <ErrorBanner message={error} onRetry={activeId ? () => void load(activeId) : undefined} />}
      {loading && <LoadingState label="Loading agreement control timeline and notices…" />}

      {!loading && !detail && !error && (
        <EmptyState
          title="Select an agreement"
          detail="Choose an agreement from Customers & Agreements or enter an Agreement ID above."
        />
      )}

      {!loading && detail && (
        <div className="space-y-6">
          <SimulationBanner active={detail.simulationMode} />

          <div className="grid grid-cols-1 gap-4 rounded-xl border border-[#E5E7EB] bg-white p-6 md:grid-cols-4">
            <div>
              <div className="text-xs text-[#6B7280]">Control state</div>
              <div className="mt-1 font-mono text-sm font-semibold text-[#111827]">{detail.record.state}</div>
              {detail.record.pendingConfirmationCount > 0 && (
                <div className="mt-1 text-xs text-[#92400E]">
                  {detail.record.pendingConfirmationCount} pending device confirmation
                </div>
              )}
            </div>
            <div>
              <div className="text-xs text-[#6B7280]">DPD / Outstanding</div>
              <div className="mt-1 font-mono text-sm font-semibold tabular-nums text-[#111827]">
                {detail.record.dpd} DPD · {formatInrFromPaise(detail.record.outstandingPaise)}
              </div>
            </div>
            <div>
              <div className="text-xs text-[#6B7280]">Outgoing calls</div>
              <div className="mt-1 text-sm font-semibold text-[#166534]">
                {detail.record.dpd < 60
                  ? 'Allowed (cannot restrict < 60 DPD)'
                  : detail.record.outgoingCallsAllowed
                    ? 'Allowed'
                    : 'Restricted'}
              </div>
            </div>
            <div>
              <div className="text-xs text-[#6B7280]">Release lock</div>
              <div className="mt-1 text-sm font-semibold text-[#111827]">
                {detail.record.isPermanentlyReleased ? 'Released permanently (no re-lock)' : 'Not released'}
              </div>
            </div>
          </div>

          <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
            <h2 className="text-base font-semibold text-[#111827]">Actions</h2>
            <p className="mt-1 text-xs text-[#6B7280]">
              Unlock, Stop Ring, and Release are never blocked by feature flags. Every sensitive action requires a mandatory reason and stays pending until the device confirms.
            </p>
            <div className="mt-4 flex flex-wrap gap-3">
              {canApproveOrRelease && (
                <button
                  type="button"
                  onClick={() =>
                    setModal({
                      kind: 'UNLOCK',
                      title: 'Unlock device',
                      description: 'Queues a signed UNLOCK command (ignores feature flags). Stays pending until device confirms.',
                      confirmLabel: 'Queue Unlock',
                    })
                  }
                  className="rounded-lg bg-[#E65100] px-4 py-2 text-sm font-medium text-white hover:bg-[#CC4700] cursor-pointer"
                >
                  Unlock
                </button>
              )}
              {canOperate && (
                <button
                  type="button"
                  onClick={() =>
                    setModal({
                      kind: 'STOP_RING',
                      title: 'Stop ringing',
                      description: 'Queues a signed STOP_RING command (ignores feature flags). Stays pending until device confirms.',
                      confirmLabel: 'Queue Stop Ring',
                    })
                  }
                  className="rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer"
                >
                  Stop Ring
                </button>
              )}
              {canOperate && (
                <button
                  type="button"
                  disabled={detail.record.isPermanentlyReleased || detail.simulationMode}
                  onClick={() =>
                    setModal({
                      kind: 'REQUEST_FULL',
                      title: 'Request full restriction (2-person approval)',
                      description: 'Allowed only at 60+ DPD with delivered FINAL_WARNING_60_DPD notice and no open dispute. Requires a different approver.',
                      confirmLabel: 'Submit request',
                      danger: true,
                    })
                  }
                  className="rounded-lg border border-[#FCA5A5] bg-white px-4 py-2 text-sm font-medium text-[#991B1B] hover:bg-[#FEF2F2] disabled:opacity-40 cursor-pointer"
                >
                  Request Full Restriction
                </button>
              )}
              {canApproveOrRelease && (
                <button
                  type="button"
                  disabled={detail.record.isPermanentlyReleased}
                  onClick={() =>
                    setModal({
                      kind: 'RELEASE',
                      title: 'Permanently release device',
                      description: 'Queues a signed RELEASE command (ignores feature flags). Once confirmed by the device, it can never be locked again.',
                      confirmLabel: 'Queue Release',
                      danger: true,
                    })
                  }
                  className="rounded-lg bg-[#111827] px-4 py-2 text-sm font-medium text-white hover:bg-[#1F2937] disabled:opacity-40 cursor-pointer"
                >
                  Release Device
                </button>
              )}
            </div>

            {canOperate && !detail.record.isPermanentlyReleased && (
              <div className="mt-6 grid grid-cols-1 gap-3 border-t border-[#E5E7EB] pt-5 sm:grid-cols-4">
                <select
                  value={noticeKind}
                  onChange={(e) => setNoticeKind(e.target.value as NoticeKind)}
                  className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm"
                >
                  <option value="PRE_DUE">Pre-due reminder</option>
                  <option value="OVERDUE">Overdue notice</option>
                  <option value="WARNING_30_DPD">30-DPD advance warning</option>
                  <option value="FINAL_WARNING_60_DPD">60-DPD final warning</option>
                  <option value="RESTORATION_NOTICE">Restoration notice</option>
                </select>
                <select
                  value={noticeChannel}
                  onChange={(e) => setNoticeChannel(e.target.value as 'PUSH' | 'SMS' | 'EMAIL' | 'IN_APP')}
                  className="rounded-lg border border-[#D1D5DB] bg-white px-3 py-2 text-sm"
                >
                  <option value="SMS">SMS</option>
                  <option value="PUSH">Push</option>
                  <option value="EMAIL">Email</option>
                  <option value="IN_APP">In-app</option>
                </select>
                <input
                  value={noticeMsg}
                  onChange={(e) => setNoticeMsg(e.target.value)}
                  placeholder="Notice text (min 5 chars)"
                  className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm"
                />
                <button
                  type="button"
                  onClick={() =>
                    setModal({
                      kind: 'SEND_NOTICE',
                      title: 'Send advance notice',
                      description: `Records and queues ${noticeKind} via ${noticeChannel}.`,
                      confirmLabel: 'Send Notice',
                    })
                  }
                  className="rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer"
                >
                  Send Notice
                </button>
              </div>
            )}
          </div>

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
              <h3 className="text-sm font-semibold text-[#111827]">State timeline</h3>
              {detail.timeline.length === 0 ? (
                <p className="mt-3 text-xs text-[#6B7280]">No state transitions recorded yet.</p>
              ) : (
                <ul className="mt-4 divide-y divide-[#F3F4F6] text-xs">
                  {detail.timeline.map((t) => (
                    <li key={t.logId} className="py-3">
                      <div className="font-mono text-[#111827]">
                        {t.fromState} → {t.toState} ({t.dpd} DPD)
                      </div>
                      <div className="mt-0.5 text-[#4B5563]">{t.reason}</div>
                      <div className="mt-0.5 text-[#6B7280]">
                        {formatDateTime(t.timestamp)} · Actor: {t.actorUid}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
              <h3 className="text-sm font-semibold text-[#111827]">Notices & delivery status</h3>
              {detail.notices.length === 0 ? (
                <p className="mt-3 text-xs text-[#6B7280]">No advance notices sent yet.</p>
              ) : (
                <ul className="mt-4 divide-y divide-[#F3F4F6] text-xs">
                  {detail.notices.map((n) => (
                    <li key={n.noticeId} className="py-3">
                      <div className="flex items-center justify-between gap-2 font-mono text-[#111827]">
                        <span>{n.kind} ({n.channel})</span>
                        <span>{n.status}</span>
                      </div>
                      <div className="mt-0.5 text-[#4B5563]">{n.message}</div>
                      <div className="mt-0.5 text-[#6B7280]">Sent {formatDateTime(n.sentAt)}</div>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>

          <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
            <div className="border-b border-[#E5E7EB] px-5 py-3 text-sm font-semibold text-[#111827]">
              Command queue (ECDSA P-256 signed on backend)
            </div>
            {detail.commands.length === 0 ? (
              <p className="px-5 py-6 text-xs text-[#6B7280]">No commands issued for this agreement yet.</p>
            ) : (
              <table className="w-full min-w-[700px] border-collapse text-left text-xs">
                <thead>
                  <tr className="border-b border-[#E5E7EB] text-[#6B7280]">
                    <th className="px-4 py-2.5">Command</th>
                    <th className="px-4 py-2.5">Action</th>
                    <th className="px-4 py-2.5">Status</th>
                    <th className="px-4 py-2.5 text-right">Attempts</th>
                    <th className="px-4 py-2.5">Issued</th>
                    <th className="px-4 py-2.5 text-right">Simulator</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F3F4F6]">
                  {detail.commands.map((cmd) => (
                    <tr key={cmd.commandId}>
                      <td className="px-4 py-2.5 font-mono text-[#111827]">{cmd.commandId}</td>
                      <td className="px-4 py-2.5 font-mono">{cmd.action}</td>
                      <td className="px-4 py-2.5 font-mono">
                        {cmd.status === 'PENDING' || cmd.status === 'ACKNOWLEDGED'
                          ? 'Pending device confirmation'
                          : cmd.status}
                      </td>
                      <td className="px-4 py-2.5 text-right font-mono tabular-nums">{cmd.attempts}</td>
                      <td className="px-4 py-2.5 text-[#6B7280]">{formatDateTime(cmd.issuedAt)}</td>
                      <td className="px-4 py-2.5 text-right">
                        {detail.simulationMode && canOperate && cmd.status === 'PENDING' ? (
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => void simulateConfirm(cmd.commandId)}
                            className="rounded border border-[#D1D5DB] px-2 py-1 text-[11px] font-medium hover:bg-[#F3F4F6] cursor-pointer"
                          >
                            Simulate device ACK
                          </button>
                        ) : (
                          <span className="text-[#9CA3AF]">—</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>

          <div className="rounded-xl border border-[#E5E7EB] bg-white p-5 text-xs text-[#4B5563]">
            <span className="font-semibold text-[#111827]">Always-available essential services: </span>
            {detail.record.essentialServices.join(', ')}
            <span className="mx-2">·</span>
            No access to photos, contacts, messages, or call logs.
          </div>
        </div>
      )}

      <ConfirmActionModal
        open={Boolean(modal)}
        title={modal?.title ?? ''}
        description={modal?.description ?? ''}
        confirmLabel={modal?.confirmLabel ?? 'Confirm'}
        danger={modal?.danger}
        busy={busy}
        onClose={() => setModal(null)}
        onConfirm={handleConfirmAction}
      />
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 5: Approvals (Two-person rule + expiry)
// ---------------------------------------------------------------------------
export function ApprovalsPage({
  services,
  organizationId,
  currentUid,
  staffRole,
}: {
  services: FirebaseServices;
  organizationId: string;
  currentUid: string;
  staffRole: StaffRole;
}) {
  const [items, setItems] = useState<ApprovalItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [selected, setSelected] = useState<{ requestId: string; decision: 'APPROVE' | 'REJECT' } | null>(null);

  const canApprove = hasControlTier(staffRole, 'approver');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<{ organizationId: string }, { items: ApprovalItem[] }>(
        services,
        'listApprovals',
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

  const submitDecision = async (note: string) => {
    if (!selected) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const res = await callCloudFunction<
        Record<string, unknown>,
        { approval: ApprovalItem; commandStatus: string; commandId: string | null }
      >(services, 'reviewFullRestrictionApproval', {
        organizationId,
        requestId: selected.requestId,
        decision: selected.decision,
        note,
        idempotencyKey: newIdempotencyKey('apr'),
      });
      setNotice(
        selected.decision === 'APPROVE'
          ? `Approved. Command ${res.commandId} queued (pending device confirmation).`
          : 'Request rejected and logged.'
      );
      setSelected(null);
      await load();
    } catch (err) {
      setError(extractErrorMessage(err));
      setSelected(null);
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingState label="Loading approval queue…" />;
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
          title="No approval requests"
          detail="Two-person full-restriction requests (60+ DPD only) appear here and expire after 24 hours."
        />
      ) : (
        <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
          <table className="w-full min-w-[820px] border-collapse text-left text-sm">
            <thead>
              <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
                <th className="px-4 py-3">Request / Agreement</th>
                <th className="px-4 py-3">Requester</th>
                <th className="px-4 py-3">Reason</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Expires</th>
                <th className="px-4 py-3 text-right">Decision</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#F3F4F6]">
              {items.map((a) => {
                const isSelf = a.requesterUid === currentUid;
                const isPending = a.status === 'PENDING';
                return (
                  <tr key={a.requestId}>
                    <td className="px-4 py-3">
                      <div className="font-mono text-xs text-[#111827]">{a.requestId}</div>
                      <div className="font-mono text-[11px] text-[#6B7280]">{a.agreementId}</div>
                    </td>
                    <td className="px-4 py-3 text-xs">
                      <div className="font-mono text-[#111827]">{a.requesterUid}</div>
                      <div className="text-[#6B7280]">{a.requesterRole}</div>
                    </td>
                    <td className="px-4 py-3 text-xs text-[#374151]">{a.reason}</td>
                    <td className="px-4 py-3 font-mono text-xs text-[#111827]">{a.status}</td>
                    <td className="px-4 py-3 text-xs text-[#6B7280]">{formatDateTime(a.expiresAt)}</td>
                    <td className="px-4 py-3 text-right whitespace-nowrap space-x-2">
                      {!isPending ? (
                        <span className="text-xs text-[#6B7280]">Closed</span>
                      ) : !canApprove ? (
                        <span className="text-xs text-[#6B7280]">Approver role required</span>
                      ) : isSelf ? (
                        <span className="text-xs text-[#92400E]">Self-approval blocked</span>
                      ) : (
                        <>
                          <button
                            type="button"
                            onClick={() => setSelected({ requestId: a.requestId, decision: 'APPROVE' })}
                            className="rounded-lg bg-[#E65100] px-2.5 py-1.5 text-xs font-medium text-white hover:bg-[#CC4700] cursor-pointer"
                          >
                            Approve
                          </button>
                          <button
                            type="button"
                            onClick={() => setSelected({ requestId: a.requestId, decision: 'REJECT' })}
                            className="rounded-lg border border-[#D1D5DB] bg-white px-2.5 py-1.5 text-xs font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer"
                          >
                            Reject
                          </button>
                        </>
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
        open={Boolean(selected)}
        title={selected?.decision === 'APPROVE' ? 'Approve full restriction request' : 'Reject full restriction request'}
        description="Backend re-checks two-person separation (requester ≠ approver), expiry, dispute pause, and feature flags."
        confirmLabel={selected?.decision === 'APPROVE' ? 'Approve request' : 'Reject request'}
        danger={selected?.decision === 'APPROVE'}
        busy={busy}
        onClose={() => setSelected(null)}
        onConfirm={submitDecision}
      />
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 7: Location & Relocation Alerts (consent-gated + audited view)
// ---------------------------------------------------------------------------
export function LocationAlertsPage({
  services,
  organizationId,
  staffRole,
}: {
  services: FirebaseServices;
  organizationId: string;
  staffRole: StaffRole;
}) {
  const [reason, setReason] = useState('');
  const [agreementFilter, setAgreementFilter] = useState('');
  const [samples, setSamples] = useState<LocationSampleItem[] | null>(null);
  const [alerts, setAlerts] = useState<AdminAlertItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const canViewLocation = hasControlTier(staffRole, 'operator');

  const handleFetch = async (e: FormEvent) => {
    e.preventDefault();
    if (reason.trim().length < 5) {
      setError('Enter a mandatory audit reason (min 5 characters) before viewing location data.');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<
        { organizationId: string; agreementId?: string; reason: string },
        { samples: LocationSampleItem[]; alerts: AdminAlertItem[]; autoLockPossible: false }
      >(services, 'viewLocationAndAlerts', {
        organizationId,
        agreementId: agreementFilter.trim() || undefined,
        reason: reason.trim(),
      });
      setSamples(res.samples);
      setAlerts(res.alerts);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  if (!canViewLocation) {
    return (
      <EmptyState
        title="Operator role or higher required"
        detail="Location records are restricted to authorized operators, approvers, and super admins. Every view is logged in the audit trail."
      />
    );
  }

  return (
    <div className="space-y-6">
      <form onSubmit={handleFetch} className="grid grid-cols-1 gap-3 rounded-xl border border-[#E5E7EB] bg-white p-5 sm:grid-cols-4">
        <input
          value={agreementFilter}
          onChange={(e) => setAgreementFilter(e.target.value)}
          placeholder="Agreement ID (optional)"
          className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono"
        />
        <input
          required
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder="Mandatory audit reason (logged on backend)"
          className="rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm sm:col-span-2"
        />
        <button
          type="submit"
          disabled={loading}
          className="rounded-lg bg-[#111827] px-4 py-2 text-sm font-medium text-white hover:bg-[#1F2937] cursor-pointer"
        >
          {loading ? 'Loading…' : 'View consented data'}
        </button>
        <p className="text-xs text-[#6B7280] sm:col-span-4">
          Only samples with active customer consent and unexpired retention are returned. Relocation alerts never trigger automatic locks.
        </p>
      </form>

      {error && <ErrorBanner message={error} />}

      {samples === null ? (
        <EmptyState
          title="Audit reason required to load location"
          detail="Submit a reason above to record a LOCATION_VIEWED audit entry and fetch consented samples."
        />
      ) : (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
          <div className="rounded-xl border border-[#E5E7EB] bg-white p-5">
            <h3 className="text-sm font-semibold text-[#111827]">Consented location samples</h3>
            {samples.length === 0 ? (
              <p className="mt-3 text-xs text-[#6B7280]">No active consented location samples found.</p>
            ) : (
              <ul className="mt-3 divide-y divide-[#F3F4F6] text-xs">
                {samples.map((s) => (
                  <li key={s.sampleId} className="py-3">
                    <div className="font-mono text-[#111827]">
                      {s.latitude.toFixed(5)}, {s.longitude.toFixed(5)} (±{s.accuracyMeters}m)
                    </div>
                    <div className="mt-0.5 text-[#6B7280]">
                      {s.agreementId} · Expires {formatDateTime(s.expiresAt)}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>

          <div className="rounded-xl border border-[#E5E7EB] bg-white p-5">
            <h3 className="text-sm font-semibold text-[#111827]">Relocation & SLA alerts (never auto-lock)</h3>
            {alerts.length === 0 ? (
              <p className="mt-3 text-xs text-[#6B7280]">No relocation or alert records found.</p>
            ) : (
              <ul className="mt-3 divide-y divide-[#F3F4F6] text-xs">
                {alerts.map((a) => (
                  <li key={a.alertId} className="py-3">
                    <div className="font-mono text-[#111827]">{a.type} · {a.agreementId}</div>
                    <div className="mt-0.5 text-[#374151]">{a.message}</div>
                    <div className="mt-0.5 text-[#6B7280]">
                      Auto-lock triggered: false · {formatDateTime(a.createdAt)}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 8: Restoration Monitor (1-hour SLA + ₹250/hr capped compensation)
// ---------------------------------------------------------------------------
export function RestorationMonitorPage({
  services,
  organizationId,
}: {
  services: FirebaseServices;
  organizationId: string;
}) {
  const [items, setItems] = useState<RestorationTimerItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [tick, setTick] = useState(0);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<{ organizationId: string }, { items: RestorationTimerItem[] }>(
        services,
        'listRestorationTimers',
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
    const timer = window.setInterval(() => setTick((t) => t + 1), 1000);
    return () => window.clearInterval(timer);
  }, [load]);

  if (loading) return <LoadingState label="Loading 1-hour restoration timers…" />;
  if (error) return <ErrorBanner message={error} onRetry={() => void load()} />;
  if (items.length === 0) {
    return (
      <EmptyState
        title="No active restoration timers"
        detail="After a verified payment clears overdue dues, a 1-hour restoration countdown appears here. Breaches accrue ₹250/hr capped at loan principal disbursed."
      />
    );
  }

  return (
    <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
      <table className="w-full min-w-[820px] border-collapse text-left text-sm">
        <thead>
          <tr className="border-b border-[#E5E7EB] text-xs font-medium text-[#6B7280]">
            <th className="px-4 py-3">Agreement / Device</th>
            <th className="px-4 py-3">Deadline</th>
            <th className="px-4 py-3">Countdown</th>
            <th className="px-4 py-3">Status</th>
            <th className="px-4 py-3 text-right">Disbursed principal</th>
            <th className="px-4 py-3 text-right">Est. compensation</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-[#F3F4F6]">
          {items.map((r) => {
            const liveRemaining = r.restoreConfirmedAt ? 0 : r.remainingSeconds - tick;
            const liveBreached = r.breached || liveRemaining < 0;
            return (
              <tr key={r.agreementId}>
                <td className="px-4 py-3 font-mono text-xs text-[#111827]">
                  <div>{r.agreementId}</div>
                  <div className="text-[#6B7280]">{r.deviceId}</div>
                </td>
                <td className="px-4 py-3 text-xs text-[#374151]">{formatDateTime(r.restoreDeadlineIso)}</td>
                <td className={`px-4 py-3 font-mono text-xs tabular-nums ${liveBreached ? 'text-[#991B1B]' : 'text-[#111827]'}`}>
                  {r.restoreConfirmedAt ? 'Confirmed' : formatSecondsCountdown(liveRemaining)}
                </td>
                <td className="px-4 py-3 font-mono text-xs">
                  {r.restoreConfirmedAt ? 'RESTORED' : liveBreached ? 'SLA_BREACH' : 'COUNTDOWN'}
                </td>
                <td className="px-4 py-3 text-right font-mono text-xs tabular-nums">
                  {formatInrFromPaise(r.principalPaise)}
                </td>
                <td className="px-4 py-3 text-right font-mono text-xs tabular-nums text-[#111827]">
                  ₹{r.estimatedCompensationRupees.toLocaleString('en-IN')}
                  {r.capped ? ' (capped)' : ''}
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
// Page 9: Offline Release Code Issuer
// ---------------------------------------------------------------------------
export function OfflineReleasePage({
  services,
  organizationId,
  staffRole,
}: {
  services: FirebaseServices;
  organizationId: string;
  staffRole: StaffRole;
}) {
  const [agreementId, setAgreementId] = useState('');
  const [modalOpen, setModalOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [issued, setIssued] = useState<OfflineReleaseToken | null>(null);
  const [copied, setCopied] = useState(false);

  const canIssue = hasControlTier(staffRole, 'approver');

  const issue = async (reason: string) => {
    setBusy(true);
    setError(null);
    try {
      const res = await callCloudFunction<
        Record<string, unknown>,
        { token: OfflineReleaseToken }
      >(services, 'issueOfflineReleaseCode', {
        organizationId,
        agreementId: agreementId.trim(),
        reason,
        idempotencyKey: newIdempotencyKey('offrel'),
      });
      setIssued(res.token);
      setModalOpen(false);
    } catch (err) {
      setError(extractErrorMessage(err));
      setModalOpen(false);
    } finally {
      setBusy(false);
    }
  };

  if (!canIssue) {
    return (
      <EmptyState
        title="Approver or Super Admin role required"
        detail="Only authorized approvers and super admins can issue single-use ECDSA-signed offline release tokens."
      />
    );
  }

  return (
    <div className="space-y-6">
      <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
        <h2 className="text-base font-semibold text-[#111827]">Issue offline release code</h2>
        <p className="mt-1 text-xs text-[#6B7280]">
          Generates a single-use, device-bound, expiring ECDSA P-256 release code on the server. Feature flags never block offline release.
        </p>
        <div className="mt-4 flex flex-wrap gap-3">
          <input
            value={agreementId}
            onChange={(e) => setAgreementId(e.target.value)}
            placeholder="Agreement ID"
            className="min-w-[220px] flex-1 rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm font-mono"
          />
          <button
            type="button"
            disabled={!agreementId.trim()}
            onClick={() => setModalOpen(true)}
            className="rounded-lg bg-[#111827] px-4 py-2 text-sm font-medium text-white hover:bg-[#1F2937] disabled:opacity-40 cursor-pointer"
          >
            Issue release code
          </button>
        </div>
      </div>

      {error && <ErrorBanner message={error} />}

      {issued && (
        <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
          <div className="flex items-center justify-between gap-4">
            <h3 className="text-sm font-semibold text-[#111827]">Issued token ({issued.tokenId})</h3>
            <button
              type="button"
              onClick={async () => {
                await navigator.clipboard.writeText(JSON.stringify(issued, null, 2));
                setCopied(true);
                window.setTimeout(() => setCopied(false), 1800);
              }}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#D1D5DB] px-3 py-1.5 text-xs font-medium hover:bg-[#F3F4F6] cursor-pointer"
            >
              {copied ? <Check className="h-3.5 w-3.5 text-[#166534]" /> : <Copy className="h-3.5 w-3.5" />}
              {copied ? 'Copied' : 'Copy JSON'}
            </button>
          </div>
          <p className="mt-1 text-xs text-[#6B7280]">
            Bound to device <span className="font-mono text-[#111827]">{issued.deviceId}</span> · Expires {formatDateTime(issued.expiresAt)} · Key <span className="font-mono">{issued.keyId}</span>
          </p>
          <pre className="mt-3 overflow-x-auto rounded-lg bg-[#111827] p-4 text-[11px] font-mono text-[#F3F4F6]">
            {JSON.stringify(issued, null, 2)}
          </pre>
        </div>
      )}

      <ConfirmActionModal
        open={modalOpen}
        title="Issue single-use offline release code"
        description={`Issues an expiring ECDSA-signed RELEASE code bound to agreement ${agreementId}. Once redeemed on the device, it cannot be reused.`}
        confirmLabel="Issue code"
        danger
        busy={busy}
        onClose={() => setModalOpen(false)}
        onConfirm={issue}
      />
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 10: Audit Log (searchable, read-only, exportable)
// ---------------------------------------------------------------------------
export function AuditLogPage({
  services,
  organizationId,
}: {
  services: FirebaseServices;
  organizationId: string;
}) {
  const [search, setSearch] = useState('');
  const [items, setItems] = useState<AuditLogItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(
    async (recordExport = false) => {
      setLoading(true);
      setError(null);
      try {
        const res = await callCloudFunction<
          { organizationId: string; search?: string; limitCount: number; recordExport?: boolean },
          { items: AuditLogItem[] }
        >(services, 'listAuditLogs', {
          organizationId,
          search,
          limitCount: 150,
          recordExport,
        });
        setItems(res.items);
        return res.items;
      } catch (err) {
        setError(extractErrorMessage(err));
        return null;
      } finally {
        setLoading(false);
      }
    },
    [services, organizationId, search]
  );

  useEffect(() => {
    void load(false);
  }, [load]);

  const exportCsv = async () => {
    const rows = await load(true);
    if (!rows) return;
    const headers = ['timestamp', 'action', 'actorUid', 'actorRole', 'entityType', 'entityId', 'summary'];
    const csv = [
      headers.join(','),
      ...rows.map((r) =>
        headers
          .map((h) => `"${String((r as unknown as Record<string, unknown>)[h] ?? '').replace(/"/g, '""')}"`)
          .join(',')
      ),
    ].join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `emiguard-audit-${organizationId}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap gap-3 rounded-xl border border-[#E5E7EB] bg-white p-4">
        <input
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Search actor, action, agreement, or summary…"
          className="min-w-[220px] flex-1 rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm"
        />
        <button
          type="button"
          onClick={() => void exportCsv()}
          className="inline-flex items-center gap-1.5 rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium text-[#111827] hover:bg-[#F3F4F6] cursor-pointer"
        >
          <Download className="h-4 w-4" aria-hidden="true" />
          Export CSV
        </button>
      </div>

      {loading ? (
        <LoadingState label="Loading immutable audit logs…" />
      ) : error ? (
        <ErrorBanner message={error} onRetry={() => void load(false)} />
      ) : items.length === 0 ? (
        <EmptyState title="No audit log entries" detail="Staff actions, location views, and exports appear here." />
      ) : (
        <div className="overflow-x-auto rounded-xl border border-[#E5E7EB] bg-white">
          <table className="w-full min-w-[820px] border-collapse text-left text-xs">
            <thead>
              <tr className="border-b border-[#E5E7EB] text-[#6B7280]">
                <th className="px-4 py-3">Timestamp</th>
                <th className="px-4 py-3">Action</th>
                <th className="px-4 py-3">Actor / Role</th>
                <th className="px-4 py-3">Entity</th>
                <th className="px-4 py-3">Summary</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#F3F4F6]">
              {items.map((row) => (
                <tr key={row.logId}>
                  <td className="px-4 py-2.5 text-[#6B7280] whitespace-nowrap">{formatDateTime(row.timestamp)}</td>
                  <td className="px-4 py-2.5 font-mono text-[#111827] whitespace-nowrap">{row.action}</td>
                  <td className="px-4 py-2.5">
                    <div className="font-mono text-[#111827]">{row.actorUid}</div>
                    <div className="text-[#6B7280]">{row.webRole ?? row.actorRole}</div>
                  </td>
                  <td className="px-4 py-2.5 font-mono text-[#4B5563]">
                    {row.entityType}:{row.entityId}
                  </td>
                  <td className="px-4 py-2.5 text-[#374151]">{row.summary}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------
// Page 11: Settings (Read-only feature flags + SIMULATION MODE banner)
// ---------------------------------------------------------------------------
export function SettingsPage({
  services,
  organizationId,
  mfaPanel,
  orgManagementPanel,
}: {
  services: FirebaseServices;
  organizationId: string;
  mfaPanel?: React.ReactNode;
  orgManagementPanel?: React.ReactNode;
}) {
  const [settings, setSettings] = useState<{
    config: SharedRestrictionConfig;
    simulationMode: boolean;
    essentialServices: string[];
    role: StaffRole;
    webRole: string;
  } | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await callCloudFunction<
        { organizationId: string },
        {
          config: SharedRestrictionConfig;
          simulationMode: boolean;
          essentialServices: string[];
          role: StaffRole;
          webRole: string;
        }
      >(services, 'getControlSettings', { organizationId });
      setSettings(res);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [services, organizationId]);

  useEffect(() => {
    void load();
  }, [load]);

  if (loading) return <LoadingState label="Loading read-only feature flags…" />;
  if (error) return <ErrorBanner message={error} onRetry={() => void load()} />;
  if (!settings) return null;

  const flagRows: Array<[string, boolean]> = [
    ['Master kill switch (realDeviceRestrictionsEnabled)', settings.config.realDeviceRestrictionsEnabled],
    ['lock', settings.config.features.lock],
    ['location', settings.config.features.location],
    ['relocationAlert', settings.config.features.relocationAlert],
    ['ring', settings.config.features.ring],
    ['factoryResetBlock', settings.config.features.factoryResetBlock],
    ['reminders', settings.config.features.reminders],
  ];

  return (
    <div className="space-y-6">
      <SimulationBanner active={settings.simulationMode} />

      <div className="rounded-xl border border-[#E5E7EB] bg-white p-6">
        <h2 className="text-base font-semibold text-[#111827]">Feature flags (read-only)</h2>
        <p className="mt-1 text-xs text-[#6B7280]">
          Controlled exclusively by <span className="font-mono">shared/device-restriction-config.json</span>. Environment overrides can only disable. Flags never block Unlock, Stop Ring, or Release.
        </p>
        <div className="mt-4 divide-y divide-[#F3F4F6] text-sm">
          {flagRows.map(([name, val]) => (
            <div key={name} className="flex items-center justify-between py-2.5">
              <span className="font-mono text-xs text-[#374151]">{name}</span>
              <span className={`font-mono text-xs font-semibold ${val ? 'text-[#991B1B]' : 'text-[#166534]'}`}>
                {String(val)}
              </span>
            </div>
          ))}
        </div>
        <div className="mt-4 grid grid-cols-2 gap-3 border-t border-[#E5E7EB] pt-4 text-xs text-[#4B5563] sm:grid-cols-4">
          <div>Partial min DPD: <span className="font-mono text-[#111827]">{settings.config.policy.partialRestrictionMinDpd}</span></div>
          <div>Full min DPD: <span className="font-mono text-[#111827]">{settings.config.policy.fullRestrictionMinDpd}</span></div>
          <div>Restore SLA: <span className="font-mono text-[#111827]">{settings.config.policy.restoreSlaMinutes} min</span></div>
          <div>Provider: <span className="font-mono text-[#111827]">{settings.config.providerMode}</span></div>
        </div>
      </div>

      {mfaPanel}
      {orgManagementPanel}
    </div>
  );
}
