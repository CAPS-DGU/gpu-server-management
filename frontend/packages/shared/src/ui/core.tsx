import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { AlertTriangle, ArrowLeft, Check, CheckCircle2, Copy, Info, X, XCircle } from 'lucide-react';
import { useT } from '../i18n';
import type { Tone } from '../labels';
import { errorMessage } from '../labels';

export function Badge({ tone = 'neutral', children, pulse, dot = true }: { tone?: Tone; children: ReactNode; pulse?: boolean; dot?: boolean }) {
  return (
    <span className={`badge ${tone}${pulse ? ' pulse' : ''}`}>
      {dot && <span className="dot" aria-hidden="true" />}
      {children}
    </span>
  );
}

/**
 * The six seeded instance tiers keep their English names as product names; Korean mode transliterates them
 * (미니, 엔트리 …, 정상원 11-30). A name an administrator gave stays as written.
 */
export function useTierLabel() {
  const t = useT();
  return (name?: string | null) => {
    if (!name) return '—';
    const space = name.indexOf(' ');
    const head = space < 0 ? name : name.slice(0, space);
    const rest = space < 0 ? '' : name.slice(space);
    const word =
      head === 'Mini' ? t('Mini')
      : head === 'Entry' ? t('Entry')
      : head === 'Standard' ? t('Standard')
      : head === 'Plus' ? t('Plus')
      : head === 'Pro' ? t('Pro')
      : head === 'Heavy' ? t('Heavy')
      : null;
    return word ? word + rest : name;
  };
}

/** "RTX 3060" from "NVIDIA GeForce RTX 3060": the card without the vendor prefix */
export function gpuShortName(model?: string | null) {
  return (model ?? '').replace(/^NVIDIA\s+(GeForce\s+)?/i, '');
}

export function TierName({ name, color }: { name?: string; color?: string }) {
  const label = useTierLabel();
  return <span className={`tier ${color ?? 'GRAY'}`}>{label(name)}</span>;
}

/** One level above the page: where its link goes and what it is called */
export type Crumb = { to: string; label: ReactNode };

// The browser tab as the page was served ("DGU GPU Cloud"); pages put their own name before it
const TAB_NAME = typeof document === 'undefined' ? '' : document.title;

/**
 * Page title with the way back above it: the levels above as links and the page itself last (the AWS console's
 * breadcrumbs). A narrow window shows one link to the level directly above instead.
 * `tab` names the page in the browser tab when the title is not plain text.
 */
export function PageHeader({ title, description, crumbs, current, tab, actions }: { title: ReactNode; description?: ReactNode; crumbs?: Crumb[]; current?: ReactNode; tab?: string; actions?: ReactNode }) {
  const t = useT();
  const tabName = tab ?? (typeof title === 'string' ? title : '');
  useEffect(() => {
    if (!tabName || !TAB_NAME) return;
    document.title = `${tabName} | ${TAB_NAME}`;
    return () => {
      document.title = TAB_NAME;
    };
  }, [tabName]);
  const parent = crumbs?.[crumbs.length - 1];
  return (
    <div className="page-header">
      <div className="grow">
        {crumbs && parent && (
          <nav className="crumbs" aria-label={t('Breadcrumb')}>
            <ol>
              {crumbs.map((c) => (
                <li key={c.to}>
                  <Link to={c.to}>{c.label}</Link>
                </li>
              ))}
              {current && <li aria-current="page">{current}</li>}
            </ol>
            <Link className="crumbs-back" to={parent.to}>
              <ArrowLeft size={16} aria-hidden="true" />
              {parent.label}
            </Link>
          </nav>
        )}
        <h1>{title}</h1>
        {description && <p className="desc">{description}</p>}
      </div>
      {actions && <div className="actions">{actions}</div>}
    </div>
  );
}

export function Card({ title, actions, children, foot, flush }: { title?: ReactNode; actions?: ReactNode; children: ReactNode; foot?: ReactNode; flush?: boolean }) {
  return (
    <section className="card">
      {(title || actions) && (
        <div className="card-header">
          {typeof title === 'string' ? <h2>{title}</h2> : title}
          {actions && <div className="row">{actions}</div>}
        </div>
      )}
      {flush ? children : <div className="card-body">{children}</div>}
      {foot && <div className="card-foot">{foot}</div>}
    </section>
  );
}

export function Stat({ label, value, hint }: { label: ReactNode; value: ReactNode; hint?: ReactNode }) {
  return (
    <div className="card stat">
      <div className="label">{label}</div>
      <div className="value">{value}</div>
      {hint && <div className="hint">{hint}</div>}
    </div>
  );
}

export function Alert({ tone = 'info', title, children, action }: { tone?: 'info' | 'warn' | 'danger' | 'ok'; title?: ReactNode; children?: ReactNode; action?: ReactNode }) {
  const Icon = tone === 'danger' ? XCircle : tone === 'warn' ? AlertTriangle : tone === 'ok' ? CheckCircle2 : Info;
  return (
    <div className={`alert ${tone}`} role={tone === 'danger' ? 'alert' : 'status'}>
      <Icon size={18} aria-hidden="true" />
      <div className="grow stack-sm" style={{ gap: 2 }}>
        {title && <div className="title">{title}</div>}
        {children && <div>{children}</div>}
      </div>
      {action}
    </div>
  );
}

export function ErrorAlert({ error, title }: { error: unknown; title?: string }) {
  const t = useT();
  if (!error) return null;
  return <Alert tone="danger" title={title ?? t('Something went wrong')}>{errorMessage(error)}</Alert>;
}

export function Loading({ label }: { label?: string }) {
  const t = useT();
  return (
    <div className="loading-block" role="status">
      <span className="spinner" aria-hidden="true" />
      <span>{label ?? t('Loading…')}</span>
    </div>
  );
}

export function EmptyState({ icon, title, children, action }: { icon?: ReactNode; title: ReactNode; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className="empty">
      {icon && <div className="icon" aria-hidden="true">{icon}</div>}
      <h2>{title}</h2>
      {children && <p>{children}</p>}
      {action}
    </div>
  );
}

export function CopyBox({ text, label, multiline }: { text: string; label?: string; multiline?: boolean }) {
  const t = useT();
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      const area = document.createElement('textarea');
      area.value = text;
      document.body.appendChild(area);
      area.select();
      document.execCommand('copy');
      area.remove();
    }
    setCopied(true);
    setTimeout(() => setCopied(false), 1600);
  };
  return (
    <div className="codebox">
      {multiline ? <pre>{text}</pre> : <code>{text}</code>}
      <button type="button" className="btn btn-sm" onClick={copy} aria-label={label ? t('Copy {what}', { what: label }) : t('Copy')}>
        {copied ? <Check size={14} aria-hidden="true" /> : <Copy size={14} aria-hidden="true" />}
        {copied ? t('Copied') : t('Copy')}
      </button>
    </div>
  );
}

/** A value with a small copy button beside it (addresses, user names, commands shown inline). */
export function CopyValue({ text, label, mono = true }: { text: string; label?: string; mono?: boolean }) {
  const t = useT();
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      const area = document.createElement('textarea');
      area.value = text;
      document.body.appendChild(area);
      area.select();
      document.execCommand('copy');
      area.remove();
    }
    setCopied(true);
    setTimeout(() => setCopied(false), 1600);
  };
  return (
    <span className="copy-value">
      <span className={mono ? 'mono' : undefined}>{text}</span>
      <button type="button" className="btn btn-ghost btn-icon btn-xs" onClick={copy} aria-label={label ? t('Copy {what}', { what: label }) : t('Copy')} title={copied ? t('Copied') : t('Copy')}>
        {copied ? <Check size={13} aria-hidden="true" /> : <Copy size={13} aria-hidden="true" />}
      </button>
    </span>
  );
}

/** Label and value pairs laid out in columns that fold as the box narrows (a resource's summary). */
export function Summary({ items }: { items: { label: ReactNode; value: ReactNode; wide?: boolean }[] }) {
  return (
    <dl className="summary">
      {items.map((it, i) => (
        <div key={i} className={it.wide ? 'wide' : undefined}>
          <dt>{it.label}</dt>
          <dd>{it.value}</dd>
        </div>
      ))}
    </dl>
  );
}

/** Tabs inside a page. The panel of the chosen tab is rendered by the caller. */
export function Tabs<T extends string>({ tabs, value, onChange, label }: { tabs: { id: T; label: ReactNode }[]; value: T; onChange: (id: T) => void; label?: string }) {
  return (
    <div className="tabs" role="tablist" aria-label={label}>
      {tabs.map((tab) => (
        <button key={tab.id} type="button" role="tab" id={`tab-${tab.id}`} aria-selected={value === tab.id} aria-controls={`panel-${tab.id}`} onClick={() => onChange(tab.id)}>
          {tab.label}
        </button>
      ))}
    </div>
  );
}

/** Bar meter. Without a tone it turns amber/red near full; tone "accent" keeps it neutral (no warning meaning). */
export function Meter({ value, max, tone, label }: { value: number; max: number; tone?: 'ok' | 'warn' | 'danger' | 'accent'; label?: string }) {
  const pct = max > 0 ? Math.min(100, Math.max(0, (value / max) * 100)) : 0;
  const auto = tone === 'accent' ? undefined : tone ?? (pct >= 97 ? 'danger' : pct >= 90 ? 'warn' : undefined);
  return (
    <div className={`meter${auto ? ` ${auto}` : ''}`} role="meter" aria-valuemin={0} aria-valuemax={max} aria-valuenow={value} aria-label={label}>
      <span style={{ width: `${pct}%` }} />
    </div>
  );
}

export function Field({ label, help, error, children, htmlFor }: { label: ReactNode; help?: ReactNode; error?: ReactNode; children: ReactNode; htmlFor?: string }) {
  return (
    <div className="field">
      <label htmlFor={htmlFor}>{label}</label>
      {children}
      {error ? <div className="error" role="alert">{error}</div> : help ? <div className="help">{help}</div> : null}
    </div>
  );
}

export function useFieldId() {
  return useId();
}

/** Modal dialog with focus on open and Escape to close. */
export function Modal({ title, children, footer, onClose, wide }: { title: ReactNode; children: ReactNode; footer?: ReactNode; onClose: () => void; wide?: boolean }) {
  const t = useT();
  const ref = useRef<HTMLDivElement>(null);
  const titleId = useId();
  useEffect(() => {
    const prev = document.activeElement as HTMLElement | null;
    const first = ref.current?.querySelector<HTMLElement>('input, select, textarea, button:not([data-close])');
    (first ?? ref.current)?.focus();
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('keydown', onKey);
      prev?.focus?.();
    };
  }, [onClose]);
  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className={`modal${wide ? ' wide' : ''}`} role="dialog" aria-modal="true" aria-labelledby={titleId} ref={ref} tabIndex={-1}>
        <header className="row-between">
          <h2 id={titleId}>{title}</h2>
          <button type="button" className="btn btn-ghost btn-icon btn-sm" onClick={onClose} aria-label={t('Close')} data-close>
            <X size={16} aria-hidden="true" />
          </button>
        </header>
        <div className="body">{children}</div>
        {footer && <footer>{footer}</footer>}
      </div>
    </div>
  );
}

export function ConfirmDialog({
  title,
  children,
  confirmLabel,
  danger,
  busy,
  confirmDisabled,
  onConfirm,
  onClose,
}: {
  title: ReactNode;
  children: ReactNode;
  confirmLabel: string;
  danger?: boolean;
  busy?: boolean;
  /** Keeps the confirm button off until the dialog's own condition is met (e.g. a typed name) */
  confirmDisabled?: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  const t = useT();
  return (
    <Modal
      title={title}
      onClose={onClose}
      footer={
        <>
          <button type="button" className="btn" onClick={onClose} disabled={busy}>
            {t('Cancel')}
          </button>
          <button type="button" className={`btn ${danger ? 'btn-danger' : 'btn-primary'}`} onClick={onConfirm} disabled={busy || confirmDisabled}>
            {busy && <span className="spinner" style={{ width: 14, height: 14 }} aria-hidden="true" />}
            {confirmLabel}
          </button>
        </>
      }
    >
      {children}
    </Modal>
  );
}

export function Pagination({ page, totalPages, total, onPage }: { page: number; totalPages: number; total: number; onPage: (p: number) => void }) {
  const t = useT();
  if (totalPages <= 1) return null;
  return (
    <div className="pagination">
      <span>{t('{total} items · page {page} of {pages}', { total, page: page + 1, pages: totalPages })}</span>
      <div className="row">
        <button type="button" className="btn btn-sm" disabled={page <= 0} onClick={() => onPage(page - 1)}>
          {t('Previous')}
        </button>
        <button type="button" className="btn btn-sm" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>
          {t('Next')}
        </button>
      </div>
    </div>
  );
}
