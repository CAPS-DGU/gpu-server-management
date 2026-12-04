import { useState, type FormEvent } from "react";
import {
  Navigate,
  Outlet,
  Route,
  Routes,
  useLocation,
  useNavigate,
} from "react-router-dom";
import {
  Alert,
  Brand,
  Field,
  Loading,
  SecondStepForm,
  TwoFactorPanel,
  errorMessage,
  useAuth,
  useT,
  useTwoFactorStatus,
  AuthFrame,
} from "@caps/shared";
import { AdminLayout } from "./Layout";
import { OverviewPage } from "./pages/Overview";
import { ServersPage } from "./pages/Servers";
import { ServerDetailPage } from "./pages/ServerDetail";
import { InstancesPage } from "./pages/Instances";
import { TiersPage } from "./pages/Tiers";
import { ImagesPage } from "./pages/Images";
import { UsersPage } from "./pages/Users";
import { AccountListsPage } from "./pages/AccountLists";
import { PrivilegesPage } from "./pages/Privileges";
import { LabsPage } from "./pages/Labs";
import { CreditsPage } from "./pages/Credits";
import { StoragePage } from "./pages/Storage";
import { UsagePage } from "./pages/Usage";
import { NoticesPage } from "./pages/Notices";
import { EventsPage } from "./pages/Events";

function RequireAdmin() {
  const t = useT();
  const { status, me, signOut } = useAuth();
  const location = useLocation();
  if (status === "loading") return <Loading />;
  if (status === "signedOut")
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  if (me?.role !== "ADMIN")
    return (
      <AuthFrame>
        <div className="auth-card stack">
          <Brand sub={t("Administration")} />
          <Alert tone="warn" title={t("This console is for administrators")}>
            {t(
              "You are signed in as {id}, which is not an administrator account. Use the user console at {host} instead.",
              {
                id: me?.studentNo ?? "",
                host: window.location.host.replace(/^admin\./, ""),
              },
            )}
          </Alert>
          <button type="button" className="btn" onClick={signOut}>
            {t("Sign out")}
          </button>
        </div>
      </AuthFrame>
    );
  if (me.mustChangePassword)
    return (
      <AuthFrame>
        <div className="auth-card">
          <Alert tone="warn" title={t("Change your password first")}>
            {t(
              "Your password was reset. Sign in to the user console once to choose a new one, then come back.",
            )}
          </Alert>
        </div>
      </AuthFrame>
    );
  return <RequireTwoFactorIfAsked />;
}

/** When the server requires two-step sign-in for administrators, set it up before anything else. */
function RequireTwoFactorIfAsked() {
  const t = useT();
  const tf = useTwoFactorStatus();
  if (tf.isLoading) return <Loading />;
  if (tf.data?.required && !tf.data.enabled)
    return (
      <AuthFrame>
        <div className="auth-card" style={{ maxWidth: 560 }}>
          <Brand sub={t("Administration")} />
          <div className="card">
            <div className="card-body stack">
              <h1 style={{ fontSize: 20 }}>{t("Set up two-step sign-in")}</h1>
              <p className="muted">
                {t(
                  "Administrator accounts must use a code from an authenticator app in addition to the password. Set it up once; afterwards sign-in asks for the code.",
                )}
              </p>
              <TwoFactorPanel onEnabled={() => tf.refetch()} />
            </div>
          </div>
        </div>
      </AuthFrame>
    );
  return <Outlet />;
}

function LoginPage() {
  const t = useT();
  const { status, signIn } = useAuth();
  const [challenge, setChallenge] = useState<string | null>(null);
  const navigate = useNavigate();
  const location = useLocation();
  const [id, setId] = useState("");
  const [pw, setPw] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  if (status === "signedIn") return <Navigate to="/" replace />;
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!id || !pw) return;
    setBusy(true);
    setError(null);
    try {
      const result = await signIn(id.trim(), pw);
      if (result.kind === "twoFactor") {
        setChallenge(result.challenge);
        setPw("");
        return;
      }
      navigate((location.state as { from?: string } | null)?.from ?? "/", {
        replace: true,
      });
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };
  return (
    <AuthFrame>
      <div className="auth-card">
        <Brand sub={t("Administration")} />
        <div className="card">
          {challenge ? (
            <SecondStepForm
              challenge={challenge}
              onDone={() =>
                navigate(
                  (location.state as { from?: string } | null)?.from ?? "/",
                  { replace: true },
                )
              }
              onRestart={() => setChallenge(null)}
            />
          ) : (
            <form className="card-body stack" onSubmit={submit}>
              <h1 style={{ fontSize: 20 }}>{t("Sign in to administration")}</h1>
              {error && <Alert tone="danger">{error}</Alert>}
              <Field label={t("Account ID")} htmlFor="adm-id">
                <input
                  id="adm-id"
                  className="input"
                  autoComplete="username"
                  autoCapitalize="none"
                  value={id}
                  onChange={(e) => setId(e.target.value.toLowerCase())}
                  autoFocus
                />
              </Field>
              <Field label={t("Password")} htmlFor="adm-pw">
                <input
                  id="adm-pw"
                  type="password"
                  className="input"
                  autoComplete="current-password"
                  value={pw}
                  onChange={(e) => setPw(e.target.value)}
                />
              </Field>
              <button
                type="submit"
                className="btn btn-primary btn-lg btn-block"
                disabled={busy || !id || !pw}
              >
                {t("Sign in")}
              </button>
            </form>
          )}
        </div>
      </div>
    </AuthFrame>
  );
}

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route element={<RequireAdmin />}>
        <Route element={<AdminLayout />}>
          <Route index element={<OverviewPage />} />
          <Route path="/servers" element={<ServersPage />} />
          <Route path="/servers/:id" element={<ServerDetailPage />} />
          <Route path="/instances" element={<InstancesPage />} />
          <Route path="/tiers" element={<TiersPage />} />
          <Route path="/images" element={<ImagesPage />} />
          <Route path="/users" element={<UsersPage />} />
          <Route path="/account-lists" element={<AccountListsPage />} />
          <Route path="/privileges" element={<PrivilegesPage />} />
          <Route path="/labs" element={<LabsPage />} />
          <Route path="/credits" element={<CreditsPage />} />
          <Route path="/storage" element={<StoragePage />} />
          <Route path="/events" element={<EventsPage />} />
          <Route path="/usage" element={<UsagePage />} />
          <Route path="/notices" element={<NoticesPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Route>
    </Routes>
  );
}
