import type { FeaturePageProps } from '../../shared/types/module';
import { FacultyAssignmentsPage } from './pages/FacultyAssignmentsPage';
import { RoundsPage } from './pages/RoundsPage';
import { ConsolidatedAssignmentsPage } from './pages/ConsolidatedAssignmentsPage';
import { MySchedulesPage } from './pages/MySchedulesPage';
import { ClassMinutesPage } from './pages/ClassMinutesPage';
import { FacultyReportsPage } from './pages/FacultyReportsPage';
import { RecommendationsPage } from './pages/RecommendationsPage';
export function ShcnWorkspace(props: FeaturePageProps) {
  if (props.view === 'recommendations') return <RecommendationsPage {...props} />;
  if (props.view === 'faculty-reports') return <FacultyReportsPage {...props} />;
  if (props.view === 'class-minutes') return <ClassMinutesPage {...props} />;
  if (props.view === 'my-schedules') return <MySchedulesPage {...props} />;
  if (props.view === 'consolidated-assignments') return <ConsolidatedAssignmentsPage {...props} />;
  return props.view === 'rounds' ? <RoundsPage {...props} /> : <FacultyAssignmentsPage {...props} />;
}
