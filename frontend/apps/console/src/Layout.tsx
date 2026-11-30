import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { Activity, BarChart3, Bell, BookOpen, Coins, GraduationCap, HardDrive, KeyRound, Server, Settings } from 'lucide-react';
import { Alert, Brand, LanguageSwitch, NoticeBanners, Shell, UserMenu, fmt, role, useAuth, useServiceStatus, useT } from '@caps/shared';
import { useCredits, useNotifications } from './queries';
import { HelpButton } from './help';

export function ConsoleLayout() {
  const t = useT();
  const { me, signOut } = useAuth();
  const navigate = useNavigate();
  const credits = useCredits();
  const notifications = useNotifications(0, true);
  const unread = notifications.data?.unreadCount ?? 0;
  const status = useServiceStatus();
  const location = useLocation();

  const sections = [
    {
      items: [
        { to: '/instances', label: t('Instances'), icon: <Server size={17} aria-hidden="true" /> },
        { to: '/homes', label: t('Storage'), icon: <HardDrive size={17} aria-hidden="true" /> },
        { to: '/ssh-keys', label: t('SSH keys'), icon: <KeyRound size={17} aria-hidden="true" /> },
        { to: '/credits', label: t('Credits'), icon: <Coins size={17} aria-hidden="true" /> },
        { to: '/usage', label: t('Usage statement'), icon: <BarChart3 size={17} aria-hidden="true" /> },
      ],
    },
    {
      title: t('Help'),
      items: [
        { to: '/getting-started', label: t('Getting started'), icon: <BookOpen size={17} aria-hidden="true" /> },
        { to: '/status', label: t('Service status'), icon: <Activity size={17} aria-hidden="true" /> },
        { to: '/instructors', label: t('For instructors'), icon: <GraduationCap size={17} aria-hidden="true" /> },
      ],
    },
  ];

  return (
    <Shell
      sections={sections}
      footer={t('Dongguk University · Computer Science and AI · GPU Cloud')}
      topbar={
        <>
          <Link
            to="/credits"
            className="btn btn-ghost"
            title={(credits.data?.balance ?? 0) < 0 ? t('Credit balance: below zero. See Credits for what this means.') : t('Credit balance')}
          >
            <Coins size={16} aria-hidden="true" />
            <span className="num" style={(credits.data?.balance ?? 0) < 0 ? { color: 'var(--warn)' } : undefined}>
              {credits.data ? fmt.credits(credits.data.balance) : '—'}
            </span>
            <span className="muted hide-sm">{t('credits')}</span>
          </Link>
          <HelpButton />
          <Link to="/notifications" className="btn btn-ghost btn-icon" aria-label={unread ? t('Notifications, {n} unread', { n: unread }) : t('Notifications')} style={{ position: 'relative' }}>
            <Bell size={17} aria-hidden="true" />
            {unread > 0 && (
              <span className="badge danger" style={{ position: 'absolute', top: 2, right: -2, height: 16, padding: '0 5px', fontSize: 10.5 }}>
                {unread > 9 ? '9+' : unread}
              </span>
            )}
          </Link>
          <UserMenu
            name={me?.name ?? ''}
            detail={`${me?.studentNo ?? ''} · ${role(me?.role)}`}
            onSignOut={async () => {
              await signOut();
              navigate('/login');
            }}
          >
            <Link to="/account" role="menuitem">
              <Settings size={15} aria-hidden="true" />
              {t('Account settings')}
            </Link>
          </UserMenu>
        </>
      }
    >
      {/* The status page lists the same things itself */}
      {location.pathname !== '/status' && <NoticeBanners status={status.data} />}
      {me?.accessUntil && fmt.daysUntil(me.accessUntil) <= 14 && (
        <div className="notices">
          <Alert tone="warn" title={t('Your access ends on {date}', { date: fmt.date(me.accessUntil) })}>
            {fmt.daysUntil(me.accessUntil) === 0
              ? t('Today is the last day. ')
              : fmt.plural(fmt.daysUntil(me.accessUntil), '{n} day left. ', '{n} days left. ')}
            {t('Ask your instructor or an administrator if you need longer, and copy what you need from your home before then.')}
          </Alert>
        </div>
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
            {t('Sign in')}
          </Link>
        </div>
      </header>
      <main id="main">
        <Outlet />
      </main>
      <footer className="small subtle" style={{ marginTop: 32, textAlign: 'center' }}>
        {t('Dongguk University · Computer Science and AI · GPU Cloud')}
      </footer>
    </div>
  );
}
