export type Scope = 'DRL' | 'ALL' | 'SINGLE';
export type Scenario = 'RECOVERY' | 'EPOCH_CHANGED' | 'INTERRUPTED';
export type RunStatus = 'RUNNING' | 'SUCCESS' | 'FAILED' | 'INTERRUPTED';
export type ItemStatus = RunStatus | 'WAITING' | 'SKIPPED';
export type GroupStatus = RunStatus | 'PARTIAL';
export interface ResourceDefinition { resourceCode: string; label: string; category: 'DRL_CORE' | 'DRL_PARENT' | 'OTHER'; dependsOn: string[] }
export interface SyncIssue { code: string; message: string; remedy: string; stage: 'PRE_RUN' | 'RUN'; at: string; groupId: string }
export interface ResourceView extends ResourceDefinition {
  status: ItemStatus | 'NOT_RUN'; resourceStatus: 'RUNNING' | 'READY' | 'NOT_INITIALIZED' | 'TEMPORARY_ERROR' | 'ACTION_REQUIRED'; ready: boolean; readCondition: string; mode: 'full' | 'incremental' | null;
  lastSuccessAt: string | null; presentCount: number; absentCount: number; issue: SyncIssue | null; allowedActions: string[];
}
export interface PlanRow extends ResourceDefinition { mode: 'full' | 'incremental' }
export interface SyncPlan { scope: Scope; resourceCode?: string; retryOfGroupId?: string; resources: PlanRow[]; planToken: string; allowedActions: string[]; blockingReasons: string[] }
export interface GroupItem { resourceCode: string; status: ItemStatus; runId: string | null; issue: SyncIssue | null; mode: 'full' | 'incremental' }
export interface SyncGroup { groupId: string; sourceSystem: 'DAO_TAO_DEMO'; startedByUserId: string; mode: 'auto'; scope: Scope; retryOfGroupId: string | null; status: GroupStatus; startedAt: string; endedAt: string | null; items: GroupItem[]; allowedActions: string[] }
export interface HistoryEntry { id: string; kind: 'EXPORT_RUN' | 'PRE_RUN' | 'SKIPPED' | 'NOT_STARTED'; groupId: string; resourceCode: string; runId: string | null; status: RunStatus | 'SKIPPED'; mode: 'full' | 'incremental'; recordCount: number; startedAt: string; endedAt: string | null; issue: SyncIssue | null }
export interface HistoryPage { items: HistoryEntry[]; page: { number: number; size: number; totalElements: number; totalPages: number }; allowedActions: string[]; meta: {moduleCode:'CTSV'} }
export interface SyncOverview { resources: ResourceView[]; groups: SyncGroup[]; readiness: { ready: boolean; completed: number; total: number; reason: string }; allowedActions: string[]; scenario: Scenario; persistence: string }

