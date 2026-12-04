import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { Loading, useAuth } from '@caps/shared';
import { useInstances } from './queries';
import { ConsoleLayout, PublicFrame } from './Layout';
import { LoginPage } from './pages/Login';
import { SignupPage } from './pages/Signup';
import { ChangePasswordPage } from './pages/ChangePassword';
import { InstancesPage } from './pages/Instances';
import { CreateInstancePage } from './pages/CreateInstance';
import { InstanceDetailPage } from './pages/InstanceDetail';
import { ConnectPage } from './pages/Connect';
import { HomesPage } from './pages/Homes';
import { SshKeysPage } from './pages/SshKeys';
import { NetworkPage } from './pages/Network';
import { CreditsPage } from './pages/Credits';
import { LabPage } from './pages/Lab';
import { NotificationsPage } from './pages/Notifications';
import { AccountPage } from './pages/Account';
import { GettingStartedPage } from './pages/GettingStarted';
import { StatusPage } from './pages/Status';
import { NotFoundPage } from './pages/NotFound';

function RequireAuth() {
  const { status, me } = useAuth();
  const location = useLocation();
  if (status === 'loading') return <Loading />;
  if (status === 'signedOut') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  if (me?.mustChangePassword && location.pathname !== '/change-password') return <Navigate to="/change-password" replace />;
  return <Outlet />;
}

/** The service status page is public: signed out it has its own plain frame, signed in it is a console page. */
function StatusFrame() {
  const { status } = useAuth();
  if (status === 'loading') return <Loading />;
  return status === 'signedIn' ? <ConsoleLayout /> : <PublicFrame />;
}

/** Where the console opens: the list for anyone who has an instance, Getting started for an account without one. */
function Home() {
  const instances = useInstances('latest');
  if (instances.isLoading) return <Loading />;
  return <Navigate to={(instances.data?.totalElements ?? 0) > 0 || instances.error ? '/instances' : '/getting-started'} replace />;
}

function SignedOutOnly() {
  const { status } = useAuth();
  if (status === 'loading') return <Loading />;
  if (status === 'signedIn') return <Navigate to="/" replace />;
  return <Outlet />;
}

export function App() {
  return (
    <Routes>
      <Route element={<SignedOutOnly />}>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/signup" element={<SignupPage />} />
      </Route>
      <Route element={<StatusFrame />}>
        <Route path="/status" element={<StatusPage />} />
      </Route>
      <Route element={<RequireAuth />}>
        <Route path="/change-password" element={<ChangePasswordPage />} />
        <Route element={<ConsoleLayout />}>
          <Route index element={<Home />} />
          <Route path="/instances" element={<InstancesPage />} />
          <Route path="/instances/new" element={<CreateInstancePage />} />
          <Route path="/instances/:id" element={<InstanceDetailPage />} />
          <Route path="/instances/:id/connect" element={<ConnectPage />} />
          <Route path="/homes" element={<HomesPage />} />
          <Route path="/ssh-keys" element={<SshKeysPage />} />
          <Route path="/network" element={<NetworkPage />} />
          <Route path="/credits" element={<CreditsPage tab="credits" />} />
          <Route path="/credits/usage" element={<CreditsPage tab="usage" />} />
          <Route path="/usage" element={<Navigate to="/credits/usage" replace />} />
          <Route path="/lab" element={<LabPage />} />
          <Route path="/notifications" element={<NotificationsPage />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/getting-started" element={<GettingStartedPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Route>
    </Routes>
  );
}
