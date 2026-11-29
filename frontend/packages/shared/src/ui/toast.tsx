import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';
import { X } from 'lucide-react';
import { useT } from '../i18n';

type Toast = { id: number; text: string; tone?: 'danger' };
type Ctx = { show: (text: string, tone?: 'danger') => void };

const ToastContext = createContext<Ctx>({ show: () => {} });
let nextId = 1;

export function ToastProvider({ children }: { children: ReactNode }) {
  const tr = useT();
  const [toasts, setToasts] = useState<Toast[]>([]);
  const dismiss = useCallback((id: number) => setToasts((ts) => ts.filter((t) => t.id !== id)), []);
  const show = useCallback(
    (text: string, tone?: 'danger') => {
      const id = nextId++;
      setToasts((ts) => [...ts.slice(-3), { id, text, tone }]);
      setTimeout(() => dismiss(id), tone === 'danger' ? 8000 : 4500);
    },
    [dismiss],
  );
  const value = useMemo(() => ({ show }), [show]);
  return (
    <ToastContext.Provider value={value}>
      {children}
      <div className="toasts" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} className={`toast${t.tone ? ` ${t.tone}` : ''}`} role={t.tone === 'danger' ? 'alert' : 'status'}>
            <span>{t.text}</span>
            <button type="button" onClick={() => dismiss(t.id)} aria-label={tr('Dismiss')}>
              <X size={14} aria-hidden="true" />
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast() {
  return useContext(ToastContext);
}
