import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { Loading, useAuth } from '@caps/shared';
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
import { CreditsPage } from './pages/Credits';
import { NotificationsPage } from './pages/Notifications';
import { AccountPage } from './pages/Account';
import { GettingStartedPage } from './pages/GettingStarted';
import { StatusPage } from './pages/Status';
import { UsagePage } from './pages/Usage';
import { InstructorsPage } from './pages/Instructors';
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
          <Route index element={<Navigate to="/instances" replace />} />
          <Route path="/instances" element={<InstancesPage />} />
          <Route path="/instances/new" element={<CreateInstancePage />} />
          <Route path="/instances/:id" element={<InstanceDetailPage />} />
          <Route path="/instances/:id/connect" element={<ConnectPage />} />
          <Route path="/homes" element={<HomesPage />} />
          <Route path="/ssh-keys" element={<SshKeysPage />} />
          <Route path="/credits" element={<CreditsPage />} />
          <Route path="/usage" element={<UsagePage />} />
          <Route path="/notifications" element={<NotificationsPage />} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/getting-started" element={<GettingStartedPage />} />
          <Route path="/instructors" element={<InstructorsPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Route>
    </Routes>
  );
}
