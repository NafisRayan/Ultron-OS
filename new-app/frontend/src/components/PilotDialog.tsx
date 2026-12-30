import type { ReactNode } from 'react';
import { X } from 'lucide-react';
import { useDialogFocus } from '../lib/useDialogFocus';

/** What Pilot does and how to stop it, shown before it starts on a phone. */
export function PilotDialog({ onClose, foot, children }: { onClose: () => void; foot: ReactNode; children: ReactNode }) {
  const dialog = useDialogFocus<HTMLElement>(true);
  return (
    <div className="jv-scrim jv-tour-scrim" onClick={onClose}>
      <section ref={dialog} tabIndex={-1} className="jv-panel jv-bill jv-bill-footed" role="dialog" aria-modal="true" aria-label="Pilot" onClick={(e) => e.stopPropagation()}>
        <button className="jv-icon jv-bill-x" onClick={onClose} aria-label="Close" autoFocus>
          <X size={18} />
        </button>
        <div className="jv-bill-ask">
          <h2>Pilot</h2>
          <div className="jv-bill-free">{children}</div>
        </div>
        <div className="jv-bill-foot">{foot}</div>
      </section>
    </div>
  );
}
