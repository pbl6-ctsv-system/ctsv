import type { AuthClient } from '../../../shared/types/api';
import type { AssignmentClassroom, AssignmentFaculty, AssignmentOverview } from '../api/assignments';
import { AssignmentWorkspace } from './AssignmentWorkspace';

export interface AssignmentProps {
  readOnly?: boolean;
  client: AuthClient;
  overview: AssignmentOverview;
  active: boolean;
  overlay: boolean;
  focusClass?: string;
  onClassFocused: () => void;
  focusIssues: number;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onInspectorOpenChange: (open: boolean) => void;
  onUpdated: (saved: AssignmentClassroom | AssignmentFaculty, message?: string) => void;
  onForbidden: (error: Error) => void;
  onReload: () => void;
}

export function AssignmentsTab(props: AssignmentProps) {
  return <AssignmentWorkspace key={props.overview.status} {...props} />;
}
