// Thin fetch wrapper for the backend API (/api/v1). The access token lives in memory only;
// the refresh token is an HttpOnly cookie on /api/v1/auth that the browser sends by itself.
// A request that gets 401 is retried once after a refresh.

export type FieldError = { field: string; message: string };

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: FieldError[];
  readonly serverMessage: string;

  constructor(status: number, code: string, serverMessage: string, fieldErrors: FieldError[] = []) {
    super(code || `HTTP ${status}`);
    this.status = status;
    this.code = code;
    this.serverMessage = serverMessage;
    this.fieldErrors = fieldErrors;
  }
}

/** Network failure (no answer at all). */
export class NetworkError extends Error {
  constructor() {
    super('NETWORK');
  }
}

let accessToken: string | null = null;
let refreshing: Promise<boolean> | null = null;
const unauthorizedListeners = new Set<() => void>();

/**
 * Whether this browser is signed in, remembered across page loads so a signed-out visitor does not probe the refresh
 * cookie (two 401s on every visit). '1' signed in, '0' signed out; missing (first visit or storage blocked) = unknown.
 */
const SESSION_HINT = 'caps.session';
export function sessionHint(): 'in' | 'out' | 'unknown' {
  try {
    const v = localStorage.getItem(SESSION_HINT);
    return v === '1' ? 'in' : v === '0' ? 'out' : 'unknown';
  } catch {
    return 'unknown';
  }
}
function setSessionHint(signedIn: boolean) {
  try {
    localStorage.setItem(SESSION_HINT, signedIn ? '1' : '0');
  } catch {
    // storage blocked: every load probes once, as before
  }
}

export function setAccessToken(token: string | null) {
  accessToken = token;
  setSessionHint(token !== null);
}

export function hasAccessToken() {
  return accessToken !== null;
}

/** Called when the session is gone for good (refresh failed after a 401). */
export function onUnauthorized(listener: () => void): () => void {
  unauthorizedListeners.add(listener);
  return () => {
    unauthorizedListeners.delete(listener);
  };
}

type Query = Record<string, string | number | boolean | undefined | null>;

export type RequestOptions = {
  query?: Query;
  body?: unknown;
  /** Do not try to refresh on 401 (used by the auth endpoints themselves). */
  noRefresh?: boolean;
  signal?: AbortSignal;
};

function buildUrl(path: string, query?: Query) {
  if (!query) return path;
  const params = new URLSearchParams();
  for (const [k, v] of Object.entries(query)) {
    if (v !== undefined && v !== null && v !== '') params.set(k, String(v));
  }
  const qs = params.toString();
  return qs ? `${path}?${qs}` : path;
}

async function send(method: string, path: string, opts: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`;
  try {
    return await fetch(buildUrl(path, opts.query), {
      method,
      headers,
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
      credentials: 'same-origin',
      signal: opts.signal,
    });
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e;
    throw new NetworkError();
  }
}

async function toError(res: Response): Promise<ApiError> {
  let code = '';
  let message = '';
  let fieldErrors: FieldError[] = [];
  try {
    const body = await res.json();
    code = body.code ?? '';
    message = body.message ?? '';
    fieldErrors = body.fieldErrors ?? [];
  } catch {
    // not JSON (proxy error page): keep the status only
  }
  return new ApiError(res.status, code, message, fieldErrors);
}

/** Get a new access token with the refresh cookie. Concurrent callers share one request. */
export function refreshAccessToken(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        let res = await send('POST', '/api/v1/auth/refresh', { noRefresh: true });
        if (res.status === 401 && sessionHint() === 'in') {
          // Refresh tokens are single-use. Another tab of the same browser may have just used the
          // cookie we sent; its response has put the new cookie in the shared jar, so try once more.
          await new Promise((r) => setTimeout(r, 400));
          res = await send('POST', '/api/v1/auth/refresh', { noRefresh: true });
        }
        if (!res.ok) {
          if (res.status === 401) setAccessToken(null);
          else accessToken = null;
          return false;
        }
        const body = await res.json();
        setAccessToken(body.accessToken);
        return true;
      } catch {
        return false;
      } finally {
        setTimeout(() => (refreshing = null), 0);
      }
    })();
  }
  return refreshing;
}

export async function request<T>(method: string, path: string, opts: RequestOptions = {}): Promise<T> {
  let res = await send(method, path, opts);
  if (res.status === 401 && !opts.noRefresh && accessToken !== null) {
    if (await refreshAccessToken()) {
      res = await send(method, path, opts);
    }
    if (res.status === 401) {
      accessToken = null;
      unauthorizedListeners.forEach((l) => l());
    }
  }
  if (!res.ok) throw await toError(res);
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

/** Download a file the API serves (e.g. a CSV) and save it under the given name. */
export async function downloadFile(path: string, filename: string): Promise<void> {
  let res = await send('GET', path, {});
  if (res.status === 401 && accessToken !== null && (await refreshAccessToken())) res = await send('GET', path, {});
  if (!res.ok) throw await toError(res);
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

export const api = {
  get: <T>(path: string, query?: Query, signal?: AbortSignal) => request<T>('GET', path, { query, signal }),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, { body }),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, { body }),
  patch: <T>(path: string, body?: unknown) => request<T>('PATCH', path, { body }),
  del: <T>(path: string) => request<T>('DELETE', path),
};
