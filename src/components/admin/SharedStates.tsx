import { AlertTriangle } from 'lucide-react';

export function SimulationBanner({ active }: { active: boolean }) {
  if (!active) return null;
  return (
    <div className="mb-6 flex items-start gap-3 rounded-lg border border-[#FCD34D] bg-[#FFFBEB] px-4 py-3 text-sm text-[#92400E]">
      <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
      <div>
        <span className="font-semibold">SIMULATION MODE</span> — Commercial device-restriction feature flags are OFF in{' '}
        <span className="font-mono text-xs">shared/device-restriction-config.json</span>. Restriction commands are blocked; Unlock, Stop Ring, and Release remain available.
      </div>
    </div>
  );
}

export function LoadingState({ label }: { label: string }) {
  return (
    <div className="rounded-xl border border-[#E5E7EB] bg-white px-6 py-12 text-center text-sm text-[#6B7280]">
      {label}
    </div>
  );
}

export function EmptyState({ title, detail }: { title: string; detail: string }) {
  return (
    <div className="rounded-xl border border-[#E5E7EB] bg-white px-6 py-12 text-center">
      <p className="text-sm font-medium text-[#111827]">{title}</p>
      <p className="mt-1 text-xs text-[#6B7280]">{detail}</p>
    </div>
  );
}

export function ErrorBanner({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-[#FCA5A5] bg-[#FEF2F2] px-5 py-4 text-sm text-[#991B1B]">
      <span>{message}</span>
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="rounded-lg border border-[#FCA5A5] bg-white px-3 py-1.5 text-xs font-medium text-[#991B1B] hover:bg-[#FEE2E2] cursor-pointer"
        >
          Retry
        </button>
      )}
    </div>
  );
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleString('en-IN', {
    dateStyle: 'medium',
    timeStyle: 'short',
  });
}

export function formatSecondsCountdown(totalSeconds: number): string {
  const abs = Math.abs(Math.floor(totalSeconds));
  const h = Math.floor(abs / 3600);
  const m = Math.floor((abs % 3600) / 60);
  const s = abs % 60;
  const body = `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
  return totalSeconds < 0 ? `-${body}` : body;
}

export function extractErrorMessage(err: unknown): string {
  if (err && typeof err === 'object' && 'message' in err && typeof err.message === 'string') {
    return err.message;
  }
  return 'Request failed. Verify Firebase connectivity, App Check, and staff permissions.';
}
