// Data hooks for the user console. Query keys are grouped so that a mutation can refresh what it changed.
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  api,
  type ClientConfig,
  type CreditSummary,
  type CreditTransaction,
  type Home,
  type ImageSummary,
  type InstanceDetail,
  type InstanceSummary,
  type NotificationPage,
  type Page,
  type SshKey,
  type TierList,
  downloadedKeys,
  isActive,
} from '@caps/shared';

export type Scope = 'active' | 'latest' | 'all';

const TRANSITIONAL = new Set(['REQUESTED', 'PROVISIONING', 'STOPPING']);

export function useInstances(scope: Scope, page = 0) {
  return useQuery({
    queryKey: ['instances', scope, page],
    queryFn: ({ signal }) => api.get<Page<InstanceSummary>>('/api/v1/instances', { scope, page, size: 20 }, signal),
    // Poll fast while something is starting or stopping, slowly otherwise
    refetchInterval: (q) => (q.state.data?.content?.some((i) => TRANSITIONAL.has(i.status ?? '')) ? 2500 : 15000),
  });
}

export function useInstance(id: number) {
  return useQuery({
    queryKey: ['instance', id],
    queryFn: ({ signal }) => api.get<InstanceDetail>(`/api/v1/instances/${id}`, undefined, signal),
    refetchInterval: (q) => (TRANSITIONAL.has(q.state.data?.status ?? '') ? 2000 : isActive(q.state.data?.status) ? 10000 : false),
  });
}

export function useTiers() {
  return useQuery({ queryKey: ['tiers'], queryFn: () => api.get<TierList>('/api/v1/tiers'), refetchInterval: 15000 });
}

export function useImages() {
  return useQuery({ queryKey: ['images'], queryFn: () => api.get<ImageSummary[]>('/api/v1/images'), staleTime: 60000 });
}

export function useConfig() {
  return useQuery({ queryKey: ['config'], queryFn: () => api.get<ClientConfig>('/api/v1/config'), staleTime: 300000 });
}

export function useCredits() {
  return useQuery({ queryKey: ['credits'], queryFn: () => api.get<CreditSummary>('/api/v1/users/me/credits'), refetchInterval: 30000 });
}

export function useCreditTransactions(page: number) {
  return useQuery({
    queryKey: ['credits', 'transactions', page],
    queryFn: () => api.get<Page<CreditTransaction>>('/api/v1/users/me/credits/transactions', { page, size: 20 }),
  });
}

export function useSshKeys() {
  return useQuery({ queryKey: ['ssh-keys'], queryFn: () => api.get<SshKey[]>('/api/v1/users/me/ssh-keys') });
}

/**
 * Where and how to ssh in: the address, and the command for a user name. A key that was made in this browser was
 * saved as a file, so the command names that file (`ssh -i "laptop.pem" …`), on every page alike.
 */
export function useSshTarget() {
  const config = useConfig();
  const keys = useSshKeys();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';
  const registered = keys.data ?? [];
  const mine = downloadedKeys().find((k) => registered.some((r) => r.name === k.name));
  return {
    host,
    registered,
    keyFile: mine?.file,
    command: (user: string) => (mine ? `ssh -i "${mine.file}" ${user}@${host}` : `ssh ${user}@${host}`),
  };
}

/**
 * Whether a software image can still be chosen. An administrator may stop offering an image; a stopped instance
 * that used it cannot start again as it was. (While the list is loading the answer is yes: the server decides.)
 */
export function useImageOffered() {
  const images = useImages();
  return (id?: number | null) => !images.data || id == null || images.data.some((i) => i.id === id);
}

export function useHomes() {
  return useQuery({ queryKey: ['homes'], queryFn: () => api.get<Home[]>('/api/v1/users/me/homes'), refetchInterval: 20000 });
}

export function useNotifications(page = 0, unreadOnly = false) {
  return useQuery({
    queryKey: ['notifications', page, unreadOnly],
    queryFn: () => api.get<NotificationPage>('/api/v1/notifications', { page, size: 20, unreadOnly }),
    refetchInterval: 30000,
  });
}

/** Refresh everything that depends on instances after a change. */
export function useRefreshInstances() {
  const qc = useQueryClient();
  return () => {
    qc.invalidateQueries({ queryKey: ['instances'] });
    qc.invalidateQueries({ queryKey: ['instance'] });
    qc.invalidateQueries({ queryKey: ['tiers'] });
    qc.invalidateQueries({ queryKey: ['credits'] });
    qc.invalidateQueries({ queryKey: ['homes'] });
  };
}

export function useStopInstance() {
  const refresh = useRefreshInstances();
  return useMutation({
    mutationFn: (id: number) => api.del<InstanceSummary>(`/api/v1/instances/${id}`),
    onSuccess: refresh,
  });
}

/** Start again what a stopped instance was: same name (so the same home), same choice, same image. */
export function useStartAgain() {
  const refresh = useRefreshInstances();
  return useMutation({
    mutationFn: (i: { name?: string | null; tierId?: number; imageId?: number }) =>
      api.post<InstanceDetail>('/api/v1/instances', { tierId: i.tierId, imageId: i.imageId ?? null, name: i.name || null }),
    onSuccess: refresh,
  });
}
