import { Link, Outlet, useLocation, useNavigate } from "react-router-dom";
import {
  Activity,
  Bell,
  BookOpen,
  Coins,
  HardDrive,
  KeyRound,
  Network,
  Server,
  Users,
  Settings,
} from "lucide-react";
import {
  Brand,
  LanguageSwitch,
  NoticeBanners,
  Shell,
  UserMenu,
  fmt,
  role,
  useAuth,
  useServiceStatus,
  useT,
  PoweredBy,
} from "@caps/shared";
import { useCredits, useMyLab, useNotifications } from "./queries";
import { HelpButton } from "./help";

export function ConsoleLayout() {
  const t = useT();
  const { me, signOut } = useAuth();
  const navigate = useNavigate();
  const credits = useCredits();
  const myLab = useMyLab();
  const notifications = useNotifications(0, true);
  const unread = notifications.data?.unreadCount ?? 0;
  const status = useServiceStatus();
  const location = useLocation();

  // A short flat list (the console has few things): what you run, where its files live, how you log in;
  // then what it costs and whether the service is up.
  const sections = [
    {
      items: [
        {
          to: "/getting-started",
          label: t("Getting started"),
          icon: <BookOpen size={17} aria-hidden="true" />,
        },
        {
          to: "/instances",
          label: t("Instances"),
          icon: <Server size={17} aria-hidden="true" />,
        },
        {
          to: "/homes",
          label: t("Storage"),
          icon: <HardDrive size={17} aria-hidden="true" />,
        },
        {
          to: "/ssh-keys",
          label: t("SSH keys"),
          icon: <KeyRound size={17} aria-hidden="true" />,
        },
        {
          to: "/network",
          label: t("Network"),
          icon: <Network size={17} aria-hidden="true" />,
          tag: t("Coming soon"),
        },
      ],
    },
    {
      items: [
        {
          to: "/credits",
          label: t("Credits"),
          icon: <Coins size={17} aria-hidden="true" />,
        },
        // Shown to a member of a lab and to someone a lab has invited; the page itself opens for anyone
        ...(me?.lab || (myLab.data?.received ?? []).length > 0
          ? [
              {
                to: "/lab",
                label: t("Lab"),
                icon: <Users size={17} aria-hidden="true" />,
                ...((myLab.data?.received ?? []).length > 0 ? { tag: t("Invitation") } : {}),
              },
            ]
          : []),
        {
          to: "/status",
          label: t("Service status"),
          icon: <Activity size={17} aria-hidden="true" />,
        },
      ],
    },
  ];

  return (
    <Shell
      sections={sections}
      footer={t("Dongguk University · Computer Science and AI · GPU Cloud")}
      topbar={
        <>
          <Link
            to="/credits"
            className="btn btn-ghost"
            title={
              (credits.data?.weeklyAllowance ?? 0) > 0
                ? t("Weekly credits left plus your balance")
                : t("Credit balance")
            }
          >
            <Coins size={16} aria-hidden="true" />
            <span className="num">
              {credits.data
                ? fmt.credits(
                    (credits.data.balance ?? 0) +
                      (credits.data.allowanceLeft ?? 0),
                  )
                : "—"}
            </span>
            <span className="muted hide-sm">{t("credits")}</span>
          </Link>
          <HelpButton />
          <Link
            to="/notifications"
            className="btn btn-ghost btn-icon"
            aria-label={
              unread
                ? t("Notifications, {n} unread", { n: unread })
                : t("Notifications")
            }
            style={{ position: "relative" }}
          >
            <Bell size={17} aria-hidden="true" />
            {unread > 0 && (
              <span
                className="badge danger"
                style={{
                  position: "absolute",
                  top: 2,
                  right: -2,
                  height: 16,
                  padding: "0 5px",
                  fontSize: 10.5,
                }}
              >
                {unread > 9 ? "9+" : unread}
              </span>
            )}
          </Link>
          <UserMenu
            name={me?.name ?? ""}
            detail={`${me?.studentNo ?? ""} · ${role(me?.role)}`}
            onSignOut={async () => {
              await signOut();
              navigate("/login");
            }}
          >
            <Link to="/account" role="menuitem">
              <Settings size={15} aria-hidden="true" />
              {t("Account settings")}
            </Link>
          </UserMenu>
        </>
      }
    >
      {/* The status page lists the same things itself */}
      {location.pathname !== "/status" && (
        <NoticeBanners status={status.data} />
      )}
      <Outlet />
    </Shell>
  );
}

/** Frame for the public service status page (signed out): brand, language, sign-in link. */
export function PublicFrame() {
  const t = useT();
  return (
    <div className="public-status">
      <header className="public-status-head">
        <Brand />
        <div className="row" style={{ gap: 8 }}>
          <LanguageSwitch compact />
          <Link to="/login" className="btn btn-sm">
            {t("Sign in")}
          </Link>
        </div>
      </header>
      <main id="main">
        <Outlet />
      </main>
      <footer
        className="small subtle"
        style={{ marginTop: 32, textAlign: "center" }}
      >
        <div>
          {t("Dongguk University · Computer Science and AI · GPU Cloud")}
        </div>
        <div style={{ marginTop: 10 }}>
          <PoweredBy />
        </div>
      </footer>
    </div>
  );
}
