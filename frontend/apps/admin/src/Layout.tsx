import { Outlet, useNavigate } from 'react-router-dom';
import { Activity, BarChart3, Megaphone, Building2, Coins, HardDrive, Layers, LayoutDashboard, Package, Server, ServerCog, Users, ListChecks, FileSpreadsheet } from 'lucide-react';
import { Shell, UserMenu, useAuth, useT } from '@caps/shared';
import { useNodes, useUsers } from './queries';

export function AdminLayout() {
  const t = useT();
  const { me, signOut } = useAuth();
  const navigate = useNavigate();
  const nodes = useNodes();
  const pending = useUsers({ status: 'PENDING', page: 0 });
  const waitingServers = (nodes.data ?? []).filter((n) => n.status === 'DISCOVERED').length;

  const sections = [
    { items: [{ to: '/', label: t('Overview'), icon: <LayoutDashboard size={17} aria-hidden="true" />, end: true }] },
    {
      title: t('Compute'),
      items: [
        { to: '/servers', label: t('GPU servers'), icon: <ServerCog size={17} aria-hidden="true" />, count: waitingServers },
        { to: '/instances', label: t('Instances'), icon: <Server size={17} aria-hidden="true" /> },
        { to: '/tiers', label: t('Tiers'), icon: <Layers size={17} aria-hidden="true" /> },
        { to: '/images', label: t('Images'), icon: <Package size={17} aria-hidden="true" /> },
        { to: '/storage', label: t('Storage'), icon: <HardDrive size={17} aria-hidden="true" /> },
      ],
    },
    {
      title: t('People'),
      items: [
        { to: '/users', label: t('Users'), icon: <Users size={17} aria-hidden="true" />, count: pending.data?.totalElements ?? 0 },
        { to: '/account-lists', label: t('Account lists'), icon: <FileSpreadsheet size={17} aria-hidden="true" /> },
        { to: '/rosters', label: t('Sign-up rosters'), icon: <ListChecks size={17} aria-hidden="true" /> },
        { to: '/labs', label: t('Labs'), icon: <Building2 size={17} aria-hidden="true" /> },
        { to: '/credits', label: t('Credits'), icon: <Coins size={17} aria-hidden="true" /> },
      ],
    },
    {
      title: t('Monitoring'),
      items: [
        { to: '/usage', label: t('Usage report'), icon: <BarChart3 size={17} aria-hidden="true" /> },
        { to: '/notices', label: t('Notices'), icon: <Megaphone size={17} aria-hidden="true" /> },
        { to: '/events', label: t('Events'), icon: <Activity size={17} aria-hidden="true" /> },
      ],
    },
  ];

  return (
    <Shell
      sub={t('Administration')}
      sections={sections}
      footer={t('Administrator console')}
      topbar={
        <UserMenu
          name={me?.name ?? ''}
          detail={me?.studentNo}
          onSignOut={async () => {
            await signOut();
            navigate('/login');
          }}
        />
      }
    >
      <Outlet />
    </Shell>
  );
}
