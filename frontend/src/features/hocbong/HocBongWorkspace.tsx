import type {FeaturePageProps} from '../../shared/types/module';
import {KkhtRoundsPage} from './pages/KkhtRoundsPage';
import {QuyTacPage} from './quytac/QuyTacPage';
export function HocBongWorkspace(props:FeaturePageProps){
 return props.view==='rules'?<QuyTacPage {...props}/>:<KkhtRoundsPage {...props}/>;
}
