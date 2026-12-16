export type Domain = 'CATALOG_ORG' | 'PROFILES_CLASSES' | 'ACADEMIC_RESULTS' | 'FACILITIES';
export type ResourceStatus = 'SOURCE_UNOPENED' | 'UNINITIALIZED' | 'RUNNING' | 'READY' | 'TRANSIENT_ERROR' | 'ACTION_REQUIRED';
export type Mode = 'full' | 'incremental';
type RunStatus = 'RUNNING' | 'SUCCESS' | 'FAILED' | 'INTERRUPTED';
export type Scope = 'ALL' | 'CUSTOM';
export interface Resource {
  resource: string;
  domain: Domain;
  dagOrder: number;
  parents: string[];
  sourceOpened: boolean;
  status: ResourceStatus;
  readEligible: boolean;
  readIneligibleReason: string | null;
  dirty: boolean;
  checkpoint: { sourceEpoch: string; ctVersion: number | null; lastSuccessAt: string | null } | null;
  lastMode: Mode | null;
  presentCount: number;
  absentCount: number;
  lastError: { errorCode: string; errorDetail: string; occurredAt: string; groupId: string | null } | null;
  activeGroupId: string | null;
}
export interface Overview {
  source: { configured: boolean; active: boolean; sourceId: string | null; sourceCode: string | null; sourceName: string | null };
  readiness: {
    totalCount: number; readyCount: number; dirtyCount: number; missingCount: number;
    runningCount: number; errorCount: number; epochConsistent: boolean; sourceEpoch: string | null;
  };
  activeGroups: GroupSummary[];
  latestGroup: GroupSummary | null;
  resources: Resource[];
}
export interface GroupSummary {
  groupId: string;
  parentGroupId: string | null;
  scope: Scope;
  status: RunStatus | 'PARTIAL';
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  summary: {
    total: number; succeeded: number; failed: number; skipped: number;
    interrupted: number; pending: number; running: number;
  };
}
interface Result {
  resource: string;
  processedRows: number;
  finishedAt: string | null;
  errorCode: string | null;
  errorDetail: string | null;
}
interface Item extends Result {
  dagOrder: number;
  domain: Domain;
  status: RunStatus | 'PENDING' | 'SKIPPED';
  runId: string | null;
  startedAt: string | null;
}
export interface Group extends GroupSummary {
  reason: string;
  triggeredByUserId: string | null;
  triggeredByName: string | null;
  retryable: boolean;
  items: Item[];
}
export interface Run extends Result {
  runId: string;
  groupId: string | null;
  status: RunStatus;
  mode: Mode;
  startedAt: string;
  reconciliation?: {
    totalGroups: number; publishedGroups: number; negativeDueGroupCount: number;
    paidOnlyGroups: number; dueOnlyGroups: number;
    negativeDueGroups: { studentSourceId: string; semesterCode: string; due: string }[];
    negativeDueDetailsTruncated: boolean;
  } | null;
}
export interface History {
  items: Run[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
}
