import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, NavLink, useLocation } from 'react-router-dom';
import { ChevronDown, LogOut, Menu as MenuIcon, UserRound } from 'lucide-react';
import { LanguageSwitch, useT } from '../i18n';

export type NavItem = { to: string; label: string; icon?: ReactNode; end?: boolean; count?: number };
export type NavSection = { title?: string; items: NavItem[] };

export const PRODUCT_NAME = 'DGU GPU Cloud';

export function Brand({ sub }: { sub?: string }) {
  return (
    <Link className="brand" to="/">
      <span className="brand-mark" aria-hidden="true">GPU</span>
      <span>
        {PRODUCT_NAME}
        {sub && <span className="brand-sub">{sub}</span>}
      </span>
    </Link>
  );
}

export function Shell({ sub, sections, topbar, footer, children }: { sub?: string; sections: NavSection[]; topbar?: ReactNode; footer?: ReactNode; children: ReactNode }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const location = useLocation();
  const asideRef = useRef<HTMLElement>(null);
  const menuBtnRef = useRef<HTMLButtonElement>(null);
  useEffect(() => setOpen(false), [location.pathname]);
  // Narrow screens: the navigation is a drawer. Focus goes into it when it opens and back to the
  // menu button when it closes; Escape closes it.
  useEffect(() => {
    if (!open) return;
    requestAnimationFrame(() => asideRef.current?.querySelector<HTMLElement>('nav a')?.focus());
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        menuBtnRef.current?.focus();
      }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [open]);
  return (
    <div className={`shell${open ? ' nav-open' : ''}`}>
      {/* First thing a keyboard user reaches: jump past the navigation (WCAG 2.4.1) */}
      <a className="skip-link" href="#main">
        {t('Skip to main content')}
      </a>
      <aside className="sidebar" id="app-sidebar" ref={asideRef} aria-label={t('Main navigation')}>
        <Brand sub={sub} />
        <nav className="nav">
          {sections.map((s, i) => (
            <div key={i} className="stack-sm" style={{ gap: 2 }}>
              {s.title && <div className="nav-section">{s.title}</div>}
              {s.items.map((it) => (
                <NavLink key={it.to} to={it.to} end={it.end}>
                  {it.icon}
                  <span>{it.label}</span>
                  {!!it.count && <span className="count">{it.count}</span>}
                </NavLink>
              ))}
            </div>
          ))}
        </nav>
        {footer && <div className="sidebar-foot">{footer}</div>}
      </aside>
      <div className="scrim" onClick={() => setOpen(false)} aria-hidden="true" />
      <div className="main">
        <header className="topbar">
          <button
            type="button"
            ref={menuBtnRef}
            className="btn btn-ghost btn-icon menu-btn"
            onClick={() => setOpen(true)}
            aria-label={t('Open navigation')}
            aria-expanded={open}
            aria-controls="app-sidebar"
          >
            <MenuIcon size={18} aria-hidden="true" />
          </button>
          <div className="spacer" />
          {topbar}
        </header>
        <main className="content" id="main" tabIndex={-1}>
          {children}
        </main>
      </div>
    </div>
  );
}

export function UserMenu({ name, detail, children, onSignOut }: { name: string; detail?: string; children?: ReactNode; onSignOut: () => void }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => !ref.current?.contains(e.target as Node) && setOpen(false);
    const esc = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false);
    document.addEventListener('mousedown', close);
    document.addEventListener('keydown', esc);
    return () => {
      document.removeEventListener('mousedown', close);
      document.removeEventListener('keydown', esc);
    };
  }, [open]);
  return (
    <div className="menu" ref={ref}>
      <button type="button" className="btn btn-ghost" onClick={() => setOpen((o) => !o)} aria-expanded={open} aria-haspopup="menu" aria-label={t('Account menu: {name}', { name })}>
        <UserRound size={16} aria-hidden="true" />
        <span className="nowrap hide-sm">{name}</span>
        <ChevronDown size={14} aria-hidden="true" className="hide-sm" />
      </button>
      {open && (
        <div className="menu-panel" role="menu" onClick={() => setOpen(false)}>
          {detail && <div className="head">{detail}</div>}
          {children}
          <div className="menu-lang" onClick={(e) => e.stopPropagation()}><LanguageSwitch compact /></div>
          <div className="sep" />
          <button type="button" role="menuitem" onClick={onSignOut}>
            <LogOut size={15} aria-hidden="true" />
            {t('Sign out')}
          </button>
        </div>
      )}
    </div>
  );
}
