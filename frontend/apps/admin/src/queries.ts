// Data hooks for the admin console.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  api,
  type AdminCreditTransaction,
  type CreditSummary,
  type AdminEvent,
  type AdminInstance,
  type AdminTier,
  type AdminUser,
  type GpuCard,
  type Home,
  type Incident,
  type ImageResponse,
  type Lab,
  type Notice,
  type NodeResponse,
  type NodeUpdateSettings,
  type Page,
  type RunnerRelease,
} from "@caps/shared";

export const useNodes = () =>
  useQuery({
    queryKey: ["nodes"],
    queryFn: () => api.get<NodeResponse[]>("/api/v1/admin/nodes"),
    refetchInterval: 10000,
  });

export const useNodeUpdates = () =>
  useQuery({
    queryKey: ["node-updates"],
    queryFn: () => api.get<NodeUpdateSettings>("/api/v1/admin/node-updates"),
  });

/** The repository's releases, read by the backend from GitHub (it keeps the list for five minutes). */
export const useRunnerReleases = () =>
  useQuery({
    queryKey: ["runner-releases"],
    queryFn: () =>
      api.get<RunnerRelease[]>("/api/v1/admin/node-updates/releases"),
    staleTime: 60000,
    retry: false,
  });

export const useGpus = (nodeId?: number) =>
  useQuery({
    queryKey: ["gpus", nodeId ?? "all"],
    queryFn: () => api.get<GpuCard[]>("/api/v1/admin/gpus", { nodeId }),
    refetchInterval: 10000,
  });

export const useTiers = () =>
  useQuery({
    queryKey: ["tiers"],
    queryFn: () => api.get<AdminTier[]>("/api/v1/admin/tiers"),
  });

export const useImages = () =>
  useQuery({
    queryKey: ["images"],
    queryFn: () => api.get<ImageResponse[]>("/api/v1/admin/images"),
  });

export const useLabs = () =>
  useQuery({
    queryKey: ["labs"],
    queryFn: () => api.get<Lab[]>("/api/v1/admin/labs"),
  });

// Whether the credit rule is on (an account with no credits left cannot start an instance). The setting is the same
// for every account, so the administrator's own credit summary tells it.
export const useCreditRule = () =>
  useQuery({
    queryKey: ["credit-rule"],
    queryFn: () => api.get<CreditSummary>("/api/v1/users/me/credits"),
    staleTime: 300000,
    select: (c) => !!c.enforced,
  });

export const useHomes = () =>
  useQuery({
    queryKey: ["homes"],
    queryFn: () => api.get<Home[]>("/api/v1/admin/homes"),
    refetchInterval: 20000,
  });

export type InstanceFilter = {
  status?: string;
  nodeId?: number;
  userId?: number;
  tierId?: number;
  page: number;
};
export const useInstances = (f: InstanceFilter) =>
  useQuery({
    queryKey: ["instances", f],
    queryFn: () =>
      api.get<Page<AdminInstance>>("/api/v1/admin/instances", {
        ...f,
        size: 25,
      }),
    refetchInterval: 5000,
  });

export type UserFilter = {
  q?: string;
  status?: string;
  role?: string;
  labId?: number;
  page: number;
};
export const useUsers = (f: UserFilter) =>
  useQuery({
    queryKey: ["users", f],
    queryFn: () =>
      api.get<Page<AdminUser>>("/api/v1/admin/users", { ...f, size: 25 }),
    refetchInterval: 20000,
  });

export type EventFilter = {
  type?: string;
  severity?: string;
  nodeId?: number;
  page: number;
};
export const useEvents = (f: EventFilter) =>
  useQuery({
    queryKey: ["events", f],
    queryFn: () =>
      api.get<Page<AdminEvent>>("/api/v1/admin/events", { ...f, size: 30 }),
    refetchInterval: 15000,
  });

export type CreditFilter = { q?: string; type?: string; page: number };
export const useCreditTransactions = (f: CreditFilter) =>
  useQuery({
    queryKey: ["credits", f],
    queryFn: () =>
      api.get<Page<AdminCreditTransaction>>(
        "/api/v1/admin/credits/transactions",
        { ...f, size: 25 },
      ),
  });

export function useInvalidate() {
  const qc = useQueryClient();
  return (...keys: string[]) =>
    keys.forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
}

export const useNotices = () =>
  useQuery({
    queryKey: ["notices"],
    queryFn: () => api.get<Notice[]>("/api/v1/admin/notices"),
    refetchInterval: 30000,
  });

/** Server outages and backend restarts. attention: unacknowledged or ongoing only (the overview) */
export const useIncidents = (attention: boolean) =>
  useQuery({
    queryKey: ["incidents", attention],
    queryFn: () =>
      api.get<Incident[]>("/api/v1/admin/incidents", { attention }),
    refetchInterval: 15000,
  });
