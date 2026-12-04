import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, NavLink, useLocation } from "react-router-dom";
import {
  ChevronDown,
  LogOut,
  Menu as MenuIcon,
  PanelLeftClose,
  UserRound,
} from "lucide-react";
import { LanguageSwitch, useT } from "../i18n";

/** `tag` is a short note after the label, e.g. that the page is not open yet */
export type NavItem = {
  to: string;
  label: string;
  icon?: ReactNode;
  end?: boolean;
  count?: number;
  tag?: string;
};
export type NavSection = { title?: string; items: NavItem[] };

/** Short name: the browser tab and the account name in an authenticator app */
export const PRODUCT_NAME = "DGU GPU Cloud";
/** Who built it, shown in grey beside the name. Not translated */
export const POWERED_BY = "Powered by C.A.P.S.";

/**
 * The maker's credit for the foot of a page: "Powered by" and the CAPS mark (public/brand, source in the README there).
 * The header keeps the university's identity; the mark appears only here.
 */
export function PoweredBy() {
  return (
    <span className="powered-by">
      Powered by
      <img
        src="/brand/caps-logo.png"
        srcSet="/brand/caps-logo.png 1x, /brand/caps-logo@2x.png 2x, /brand/caps-logo@3x.png 3x"
        alt="C.A.P.S."
        width={47}
        height={20}
      />
    </span>
  );
}

/** Frame of a signed-out page (sign in, sign up, change password): the content centred, the credit at the foot. */
export function AuthFrame({ children }: { children: ReactNode }) {
  return (
    <div className="auth">
      <div className="auth-main">{children}</div>
      <footer className="auth-credit">
        <PoweredBy />
      </footer>
    </div>
  );
}

/**
 * The university symbol, the service name (Dongguk GPU Cloud / 동국대학교 GPU 클라우드 시스템) and the credit line.
 * The symbol is the university's official one as a vector (public/brand, source in the README there).
 */
export function Brand({ sub }: { sub?: string }) {
  const t = useT();
  return (
    <Link className="brand" to="/" aria-label={t("Dongguk GPU Cloud")}>
      <img
        className="brand-logo"
        src="/brand/dongguk-symbol.svg"
        alt=""
        width={28}
        height={28}
      />
      <span className="brand-name">
        {t("Dongguk GPU Cloud")}
        {sub && <span className="brand-sub">{sub}</span>}
      </span>
      <span className="brand-by">{POWERED_BY}</span>
    </Link>
  );
}

/** Wide windows keep the navigation beside the page; narrower ones open it over the page. */
const WIDE = "(min-width: 1100px)";
const NAV_PREF = "caps.nav";

function useWide() {
  const [wide, setWide] = useState(() =>
    typeof window === "undefined" || !window.matchMedia
      ? true
      : window.matchMedia(WIDE).matches,
  );
  useEffect(() => {
    if (!window.matchMedia) return;
    const mq = window.matchMedia(WIDE);
    const on = () => setWide(mq.matches);
    mq.addEventListener("change", on);
    return () => mq.removeEventListener("change", on);
  }, []);
  return wide;
}

/**
 * Console frame: a top bar (navigation toggle, brand, tools) over a navigation pane and the page.
 * The toggle is there at every width. In a wide window it shows or hides the pane beside the page and the
 * choice is remembered; in a narrower window the pane starts closed and opens over the page.
 */
export function Shell({
  sub,
  sections,
  topbar,
  footer,
  children,
}: {
  sub?: string;
  sections: NavSection[];
  topbar?: ReactNode;
  footer?: ReactNode;
  children: ReactNode;
}) {
  const t = useT();
  const wide = useWide();
  const [pinned, setPinned] = useState(() => {
    try {
      return localStorage.getItem(NAV_PREF) !== "closed";
    } catch {
      return true;
    }
  });
  const [drawer, setDrawer] = useState(false);
  const location = useLocation();
  const asideRef = useRef<HTMLElement>(null);
  const menuBtnRef = useRef<HTMLButtonElement>(null);
  const open = wide ? pinned : drawer;
  useEffect(() => setDrawer(false), [location.pathname, wide]);
  // Over the page: focus goes into the pane when it opens and back to the toggle when it closes; Escape closes it.
  useEffect(() => {
    if (wide || !drawer) return;
    requestAnimationFrame(() =>
      asideRef.current?.querySelector<HTMLElement>("nav a")?.focus(),
    );
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setDrawer(false);
        menuBtnRef.current?.focus();
      }
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [wide, drawer]);
  const toggle = () => {
    if (!wide) return setDrawer((o) => !o);
    setPinned((o) => {
      try {
        localStorage.setItem(NAV_PREF, o ? "closed" : "open");
      } catch {
        /* private mode: the choice lasts for this visit */
      }
      return !o;
    });
  };
  return (
    <div className={`shell${open ? " nav-open" : " nav-closed"}`}>
      {/* First thing a keyboard user reaches: jump past the navigation (WCAG 2.4.1) */}
      <a className="skip-link" href="#main">
        {t("Skip to main content")}
      </a>
      <header className="topbar">
        <button
          type="button"
          ref={menuBtnRef}
          className="btn btn-ghost btn-icon menu-btn"
          onClick={toggle}
          aria-label={open ? t("Close navigation") : t("Open navigation")}
          aria-expanded={open}
          aria-controls="app-sidebar"
        >
          {open && wide ? (
            <PanelLeftClose size={18} aria-hidden="true" />
          ) : (
            <MenuIcon size={18} aria-hidden="true" />
          )}
        </button>
        <Brand sub={sub} />
        <div className="spacer" />
        {topbar}
      </header>
      <div className="shell-body">
        <aside
          className="sidebar"
          id="app-sidebar"
          ref={asideRef}
          aria-label={t("Main navigation")}
        >
          <nav className="nav">
            {sections.map((s, i) => (
              <div key={i} className="nav-group">
                {s.title && <div className="nav-section">{s.title}</div>}
                {s.items.map((it) => (
                  <NavLink key={it.to} to={it.to} end={it.end}>
                    {it.icon}
                    <span>{it.label}</span>
                    {!!it.count && <span className="count">{it.count}</span>}
                    {it.tag && <span className="nav-tag">{it.tag}</span>}
                  </NavLink>
                ))}
              </div>
            ))}
          </nav>
          <div className="sidebar-foot">
            {footer && <div>{footer}</div>}
            <div>
              <PoweredBy />
            </div>
          </div>
        </aside>
        <div
          className="scrim"
          onClick={() => setDrawer(false)}
          aria-hidden="true"
        />
        <main className="content" id="main" tabIndex={-1}>
          {children}
        </main>
      </div>
    </div>
  );
}

export function UserMenu({
  name,
  detail,
  children,
  onSignOut,
}: {
  name: string;
  detail?: string;
  children?: ReactNode;
  onSignOut: () => void;
}) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) =>
      !ref.current?.contains(e.target as Node) && setOpen(false);
    const esc = (e: KeyboardEvent) => e.key === "Escape" && setOpen(false);
    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", esc);
    return () => {
      document.removeEventListener("mousedown", close);
      document.removeEventListener("keydown", esc);
    };
  }, [open]);
  return (
    <div className="menu" ref={ref}>
      <button
        type="button"
        className="btn btn-ghost"
        onClick={() => setOpen((o) => !o)}
        aria-expanded={open}
        aria-haspopup="menu"
        aria-label={t("Account menu: {name}", { name })}
      >
        <UserRound size={16} aria-hidden="true" />
        <span className="nowrap hide-sm">{name}</span>
        <ChevronDown size={14} aria-hidden="true" className="hide-sm" />
      </button>
      {open && (
        <div className="menu-panel" role="menu" onClick={() => setOpen(false)}>
          {detail && <div className="head">{detail}</div>}
          {children}
          <div className="menu-lang" onClick={(e) => e.stopPropagation()}>
            <LanguageSwitch compact />
          </div>
          <div className="sep" />
          <button type="button" role="menuitem" onClick={onSignOut}>
            <LogOut size={15} aria-hidden="true" />
            {t("Sign out")}
          </button>
        </div>
      )}
    </div>
  );
}
