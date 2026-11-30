// Names for the generated API types (schema.ts is generated from docs/openapi.yaml: npm run gen:api).
import type { components } from './schema';

type S = components['schemas'];

export type InstanceStatus = S['InstanceStatus'];
export type EndReason = S['EndReason'];
export type NodeStatus = S['NodeStatus'];
export type Role = S['Role'];
export type UserStatus = S['UserStatus'];
export type EventType = S['EventType'];
export type ComputeMode = S['ComputeMode'];
export type ImageKind = S['ImageKind'];
export type CreditType = S['CreditType'];
export type TierColor = NonNullable<S['TierRef']['color']>;
export type Severity = NonNullable<S['NotificationRow']['severity']>;

export type Me = S['MeResponse'];
export type LoginResponse = S['LoginResponse'];
export type SignupResponse = S['SignupResponse'];
export type TwoFactorStatus = S['TwoFactorStatus'];
export type TwoFactorSetup = S['TwoFactorSetup'];
export type RecoveryCodes = S['RecoveryCodes'];
export type ClientConfig = S['ClientConfigResponse'];
export type InstanceSummary = S['InstanceSummary'];
export type InstanceDetail = S['InstanceDetail'];
export type GpuMemoryUsage = S['GpuMemoryUsage'];
export type NotebookLink = S['NotebookLink'];
export type Roster = S['RosterResponse'];
export type RosterEntryRow = S['RosterEntryRow'];
export type RosterRequest = S['RosterRequest'];
export type InstanceConnection = S['InstanceConnection'];
export type TierCard = S['TierCard'];
export type TierList = S['TierListResponse'];
export type ImageSummary = S['ImageSummary'];
export type SshKey = S['SshKeyResponse'];
export type Home = S['HomeResponse'];
export type CreditSummary = S['CreditSummary'];
export type CreditTransaction = S['CreditTransactionRow'];
export type NotificationRow = S['NotificationRow'];
export type NotificationPage = S['NotificationPage'];

export type AdminUser = S['AdminUserResponse'];
export type AdminInstance = S['AdminInstanceRow'];
export type AdminTier = S['AdminTierResponse'];
export type AdminEvent = S['AdminEventRow'];
export type AdminCreditTransaction = S['AdminCreditTransactionRow'];
export type NodeResponse = S['NodeResponse'];
export type NodeGpu = S['NodeGpu'];
export type GpuCard = S['GpuCard'];
export type GpuCapacity = S['GpuCapacity'];
export type GpuSlice = S['GpuSlice'];
export type ImageResponse = S['ImageResponse'];
export type Lab = S['LabResponse'];

export type Page<T> = { content?: T[]; page?: number; size?: number; totalElements?: number; totalPages?: number };
export type UsageReport = S['UsageReport'];
export type InstanceUsage = S['InstanceUsage'];
export type ServiceStatus = S['ServiceStatus'];
export type Notice = S['NoticeResponse'];
export type NoticeKind = S['NoticeKind'];
export type NoticeStage = S['NoticeStage'];
export type Incident = S['IncidentResponse'];
export type OutageCause = S['OutageCause'];
export type StatusHistory = S['StatusHistory'];
export type StatusComponent = S['StatusComponent'];
export type StatusDay = S['StatusDay'];
