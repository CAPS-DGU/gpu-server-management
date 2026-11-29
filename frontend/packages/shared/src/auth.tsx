// Session state for a console. On load it trades the refresh cookie for an access token;
// login and logout go through the backend's /api/v1/auth endpoints.
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, onUnauthorized, refreshAccessToken, request, sessionHint, setAccessToken } from './api/client';
import type { LoginResponse, Me } from './api/types';
import { solveCaptcha } from './captcha';
import { errorCode } from './labels';

type Status = 'loading' | 'signedOut' | 'signedIn';
export type SignInResult = { kind: 'done'; me: Me } | { kind: 'twoFactor'; challenge: string };

type AuthCtx = {
  status: Status;
  me: Me | null;
  /** Password step. Returns the signed-in user, or a challenge when the account has two-step sign-in. */
  signIn: (studentNo: string, password: string) => Promise<SignInResult>;
  /** Second step with the authenticator code or a recovery code. */
  completeSignIn: (challenge: string, code: string) => Promise<Me>;
  signOut: () => Promise<void>;
  reloadMe: () => Promise<Me | null>;
};

const Ctx = createContext<AuthCtx | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>('loading');
  const [me, setMe] = useState<Me | null>(null);
  const queryClient = useQueryClient();

  const loadMe = useCallback(async () => {
    const m = await api.get<Me>('/api/v1/users/me');
    setMe(m);
    setStatus('signedIn');
    return m;
  }, []);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      // Signed out last time in this browser: nothing to refresh
      if (sessionHint() === 'out') {
        if (!cancelled) setStatus('signedOut');
        return;
      }
      if (await refreshAccessToken()) {
        try {
          const m = await api.get<Me>('/api/v1/users/me');
          if (!cancelled) {
            setMe(m);
            setStatus('signedIn');
          }
          return;
        } catch {
          // fall through to signed out
        }
      }
      if (!cancelled) setStatus('signedOut');
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(
    () =>
      onUnauthorized(() => {
        setMe(null);
        setStatus('signedOut');
        queryClient.clear();
      }),
    [queryClient],
  );

  const signIn = useCallback(
    async (studentNo: string, password: string) => {
      let res: LoginResponse;
      try {
        res = await request<LoginResponse>('POST', '/api/v1/auth/login', { body: { studentNo, password }, noRefresh: true });
      } catch (err) {
        // After a few wrong passwords the server asks for the proof-of-work check: solve it and try once more
        if (errorCode(err) !== 'CAPTCHA_REQUIRED') throw err;
        const captcha = await solveCaptcha();
        res = await request<LoginResponse>('POST', '/api/v1/auth/login', { body: { studentNo, password, captcha }, noRefresh: true });
      }
      if (res.twoFactorChallenge) return { kind: 'twoFactor', challenge: res.twoFactorChallenge } as SignInResult;
      setAccessToken(res.accessToken ?? null);
      return { kind: 'done', me: await loadMe() } as SignInResult;
    },
    [loadMe],
  );

  const completeSignIn = useCallback(
    async (challenge: string, code: string) => {
      const res = await request<LoginResponse>('POST', '/api/v1/auth/login/2fa', { body: { challenge, code }, noRefresh: true });
      setAccessToken(res.accessToken ?? null);
      return loadMe();
    },
    [loadMe],
  );

  const signOut = useCallback(async () => {
    try {
      await request('POST', '/api/v1/auth/logout', { noRefresh: true });
    } catch {
      // the session is cleared locally either way
    }
    setAccessToken(null);
    setMe(null);
    setStatus('signedOut');
    queryClient.clear();
  }, [queryClient]);

  const reloadMe = useCallback(async () => {
    try {
      return await loadMe();
    } catch {
      return null;
    }
  }, [loadMe]);

  const value = useMemo(() => ({ status, me, signIn, completeSignIn, signOut, reloadMe }), [status, me, signIn, completeSignIn, signOut, reloadMe]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth() {
  const c = useContext(Ctx);
  if (!c) throw new Error('useAuth outside AuthProvider');
  return c;
}
