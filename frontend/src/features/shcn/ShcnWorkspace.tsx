import type {FeaturePageProps} from '../../shared/types/module';
import {FacultyAssignmentsPage} from './pages/FacultyAssignmentsPage';
import {RoundsPage} from './pages/RoundsPage';
import {ConsolidatedAssignmentsPage} from './pages/ConsolidatedAssignmentsPage';
export function ShcnWorkspace(props:FeaturePageProps){if(props.view==='consolidated-assignments')return <ConsolidatedAssignmentsPage {...props}/>;return props.view==='rounds'?<RoundsPage {...props}/>:<FacultyAssignmentsPage {...props}/>;}
