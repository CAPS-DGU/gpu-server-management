// Session state for a console. On load it trades the refresh cookie for an access token;
// login and logout go through the backend's /api/v1/auth endpoints.
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, onUnauthorized, refreshAccessToken, request, setAccessToken } from './api/client';
import type { LoginResponse, Me } from './api/types';

type Status = 'loading' | 'signedOut' | 'signedIn';

type AuthCtx = {
  status: Status;
  me: Me | null;
  signIn: (studentNo: string, password: string) => Promise<Me>;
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
      const res = await request<LoginResponse>('POST', '/api/v1/auth/login', { body: { studentNo, password }, noRefresh: true });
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

  const value = useMemo(() => ({ status, me, signIn, signOut, reloadMe }), [status, me, signIn, signOut, reloadMe]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useAuth() {
  const c = useContext(Ctx);
  if (!c) throw new Error('useAuth outside AuthProvider');
  return c;
}
