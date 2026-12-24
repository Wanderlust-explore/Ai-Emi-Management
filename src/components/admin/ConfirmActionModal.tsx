import { FormEvent, useState } from 'react';
import { X } from 'lucide-react';

export function ConfirmActionModal({
  open,
  title,
  description,
  confirmLabel,
  danger,
  busy,
  onClose,
  onConfirm,
}: {
  open: boolean;
  title: string;
  description: string;
  confirmLabel: string;
  danger?: boolean;
  busy?: boolean;
  onClose: () => void;
  onConfirm: (reason: string) => void | Promise<void>;
}) {
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');

  if (!open) return null;

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    const trimmed = reason.trim();
    if (trimmed.length < 5) {
      setError('Enter a clear audit reason (minimum 5 characters).');
      return;
    }
    setError('');
    await onConfirm(trimmed);
    setReason('');
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="confirm-action-title"
    >
      <div className="w-full max-w-md rounded-xl border border-[#E5E7EB] bg-white p-6 shadow-lg">
        <div className="flex items-start justify-between gap-4">
          <h2 id="confirm-action-title" className="text-base font-semibold text-[#111827]">
            {title}
          </h2>
          <button
            type="button"
            onClick={() => {
              setReason('');
              setError('');
              onClose();
            }}
            className="text-[#6B7280] hover:text-[#111827] cursor-pointer"
            aria-label="Close dialog"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>

        <p className="mt-2 text-sm leading-relaxed text-[#4B5563]">{description}</p>

        <form onSubmit={handleSubmit} className="mt-5 space-y-4">
          <div>
            <label className="block text-xs font-medium text-[#374151]">
              Mandatory audit reason
            </label>
            <textarea
              required
              rows={3}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="Explain why this action is being taken (logged permanently)…"
              className="mt-1.5 w-full rounded-lg border border-[#D1D5DB] px-3 py-2 text-sm text-[#111827] focus:border-[#E65100] focus:outline-none"
            />
            {error && <p className="mt-1 text-xs text-[#991B1B]">{error}</p>}
          </div>

          <p className="text-xs text-[#6B7280]">
            Actions remain marked <span className="font-mono text-[#111827]">Pending device confirmation</span> until the device acknowledges execution.
          </p>

          <div className="flex items-center justify-end gap-3 pt-2">
            <button
              type="button"
              disabled={busy}
              onClick={() => {
                setReason('');
                setError('');
                onClose();
              }}
              className="rounded-lg border border-[#D1D5DB] bg-white px-4 py-2 text-sm font-medium text-[#374151] hover:bg-[#F3F4F6] disabled:opacity-60 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={busy}
              className={`rounded-lg px-4 py-2 text-sm font-medium text-white disabled:opacity-60 cursor-pointer ${
                danger ? 'bg-[#B91C1C] hover:bg-[#991B1B]' : 'bg-[#E65100] hover:bg-[#CC4700]'
              }`}
            >
              {busy ? 'Submitting…' : confirmLabel}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
