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
  type InstanceSettings,
  type InstanceSummary,
  type LabUsageRow,
  type MyLab,
  type NotificationPage,
  type Page,
  type SshKey,
  type SshKeyPolicy,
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

/** For how many days a key can be used after it is added (0 = no limit) */
export function useSshKeyPolicy() {
  return useQuery({ queryKey: ['ssh-key-policy'], queryFn: () => api.get<SshKeyPolicy>('/api/v1/users/me/ssh-keys/policy'), staleTime: 300000 });
}

/** A key past its expiry is still listed, but no longer opens a connection */
export function keyExpired(k: SshKey, now = Date.now()): boolean {
  return !!k.expiresAt && Date.parse(k.expiresAt) <= now;
}

/** Whole days until a key expires (0 on its last day); null for a key without an expiry */
export function keyDaysLeft(k: SshKey, now = Date.now()): number | null {
  return k.expiresAt ? Math.max(0, Math.floor((Date.parse(k.expiresAt) - now) / 86400000)) : null;
}

/**
 * Where and how to ssh in: the address, and the command for a user name. A key that was made in this browser was
 * saved as a file, so the command names that file (`ssh -i "laptop.pem" …`), on every page alike.
 */
/**
 * What an SSH command needs. `only` is the instance's own choice of keys (its settings): when given, only those
 * keys open the instance, so only they are named.
 */
export function useSshTarget(only?: number[] | null) {
  const config = useConfig();
  const keys = useSshKeys();
  const host = config.data?.accessHost ?? 'dongguk-gpu.com';
  // Keys that still open a connection; expired ones are listed on the SSH keys page only
  const usable = (keys.data ?? []).filter((k) => !keyExpired(k));
  const registered = only ? usable.filter((k) => only.includes(k.id!)) : usable;
  const mine = downloadedKeys().find((k) => registered.some((r) => r.name === k.name));
  return {
    host,
    registered,
    /** The instance accepts only chosen keys, and none of them can be used any more */
    chosenGone: !!only && registered.length === 0,
    /** Keys exist, but every one of them has expired */
    expiredOnly: (keys.data?.length ?? 0) > 0 && registered.length === 0,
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

/** The settings of an instance name. 0 hours turns the automatic stop off; allSshKeys undoes a choice of keys. */
export function useUpdateInstanceSettings(id: number) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: { memo?: string; deleteProtected?: boolean; autoStopHours?: number; jupyter?: boolean; allSshKeys?: boolean; sshKeyIds?: number[]; resetSystem?: boolean; imageId?: number; env?: { name: string; value: string }[]; payPersonal?: boolean }) => api.patch<InstanceSettings>(`/api/v1/instances/${id}/settings`, body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['instance', id] });
      qc.invalidateQueries({ queryKey: ['instances'] });
      qc.invalidateQueries({ queryKey: ['homes'] });
    },
  });
}

/** Delete an instance name with its home. */
export function useDeleteHome() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (name: string) => api.del(`/api/v1/users/me/homes/${encodeURIComponent(name)}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['homes'] });
      qc.invalidateQueries({ queryKey: ['instances'] });
      qc.invalidateQueries({ queryKey: ['instance'] });
    },
  });
}

/** Start again what a stopped instance was: same name (so the same home), same choice, same image. */
export function useStartAgain() {
  const refresh = useRefreshInstances();
  return useMutation({
    mutationFn: (i: { name?: string | null; tierId?: number; imageId?: number; payer?: 'PERSONAL' | 'LAB'; payerOnce?: boolean }) =>
      api.post<InstanceDetail>('/api/v1/instances', { tierId: i.tierId, imageId: i.imageId ?? null, name: i.name || null, payer: i.payer, payerOnce: i.payerOnce }),
    onSuccess: refresh,
  });
}

/**
 * My lab: its credits for this week, its heads, my limit and use, and the invitations I received. For a head also the
 * members and the invitations the lab sent. Without a lab only the received invitations mean anything.
 */
export function useMyLab() {
  return useQuery({ queryKey: ['lab'], queryFn: () => api.get<MyLab>('/api/v1/labs/mine'), refetchInterval: 60000 });
}

/** Usage settled against the lab's credits, newest first: all of it for a head, one's own for a member */
export function useLabUsage(page: number, enabled: boolean) {
  return useQuery({
    queryKey: ['lab', 'usage', page],
    queryFn: () => api.get<Page<LabUsageRow>>('/api/v1/labs/mine/usage', { page, size: 10 }),
    enabled,
  });
}
