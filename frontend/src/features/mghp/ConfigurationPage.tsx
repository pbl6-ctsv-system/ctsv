import {lazy,Suspense} from 'react';
import type {FeaturePageProps} from '../../shared/types/module';
import {SplitWorkspace} from '../../shared/ui/kit';
import managementStyles from './configuration/ManagementLayout.module.css';
import {ManagementWorkspace} from './components/ManagementWorkspace';
import {mghpAccess} from './api/authz-client.mjs';
import {ConfigurationWorkspace} from './configuration/ConfigurationWorkspace';
import {IntakeWorkspace} from './intake/IntakeWorkspace';
import {ReviewWorkspace} from './review/ReviewWorkspace';
import {ApplicationExportWorkspace} from './reports/ApplicationExportWorkspace';
const DecisionWorkspace=lazy(()=>import('./decisions/DecisionWorkspace').then(m=>({default:m.DecisionWorkspace})));
const SigningWorkspace=lazy(()=>import('./signing/SigningWorkspace').then(m=>({default:m.SigningWorkspace})));
const SigningAdminWorkspace=lazy(()=>import('./signing-admin/SigningAdminWorkspace').then(m=>({default:m.SigningAdminWorkspace})));
const PublicationWorkspace=lazy(()=>import('./publication/PublicationWorkspace').then(m=>({default:m.PublicationWorkspace})));
const OwnResultsWorkspace=lazy(()=>import('./publication/OwnResultsWorkspace').then(m=>({default:m.OwnResultsWorkspace})));
const ReportsWorkspace=lazy(()=>import('./reports/ReportsWorkspace').then(m=>({default:m.ReportsWorkspace})));
const PolicyWorkspace=lazy(()=>import('./configuration/policies/PolicyWorkspace').then(m=>({default:m.PolicyWorkspace})));
const EvidenceWorkspace=lazy(()=>import('./evidence/EvidenceWorkspace').then(m=>({default:m.EvidenceWorkspace})));
const BackpayWorkspace=lazy(()=>import('./backpay/BackpayWorkspace').then(m=>({default:m.BackpayWorkspace})));
type RoundPageOptions={embedded?:boolean;roundId?:string;onOpenRound?:(id:string)=>void};
export function ConfigurationPage({client,view,embedded,...roundOptions}:FeaturePageProps&RoundPageOptions) {
 const managed=['staff-applications','evaluations','benefits','evidence','decisions','signing','publication','backpay','statistics','result-reports','export-applications'].includes(view)||(view==='inbox'&&!mghpAccess(client).student);
 const content=<ConfigurationContent client={client} view={view} embedded={embedded} {...roundOptions}/>;
 return !embedded&&managed?<ManagementWorkspace view={view}>{content}</ManagementWorkspace>:content;
}
function ConfigurationContent({client,view,embedded,roundId,onOpenRound}:FeaturePageProps&RoundPageOptions) {
 if(view==='export-applications')return <ApplicationExportWorkspace client={client}/>;
 if(view==='backpay')return <Suspense fallback={<p role="status">Đang mở truy lĩnh học phí…</p>}><BackpayWorkspace client={client}/></Suspense>;
 if(view==='evidence'||view==='own-evidence')return <Suspense fallback={<p role="status">Đang mở quản lý minh chứng…</p>}><EvidenceWorkspace client={client} own={view==='own-evidence'}/></Suspense>;
 if(view==='policies')return <SplitWorkspace wide="full"><div className={managementStyles.canvas}><Suspense fallback={<p role="status">Đang mở chính sách…</p>}><PolicyWorkspace client={client}/></Suspense></div></SplitWorkspace>;
 if(view==='statistics'||view==='result-reports')return <Suspense fallback={<p role="status">Đang mở báo cáo…</p>}><ReportsWorkspace client={client} leadership={view==='result-reports'}/></Suspense>;
 if(view==='publication')return <Suspense fallback={<p role="status">Đang mở công bố…</p>}><PublicationWorkspace client={client}/></Suspense>;
 if(view==='own-results')return <Suspense fallback={<p role="status">Đang mở kết quả…</p>}><OwnResultsWorkspace client={client}/></Suspense>;
 if(view==='signing-support')return <Suspense fallback={<p role="status">Đang mở quản trị sự cố…</p>}><SigningAdminWorkspace client={client}/></Suspense>;
 if(view==='signing')return <Suspense fallback={<p role="status">Đang mở tài liệu ký số…</p>}><SigningWorkspace client={client}/></Suspense>;
 if(view==='decisions')return <Suspense fallback={<p role="status">Đang mở Hội đồng và quyết định…</p>}><DecisionWorkspace client={client}/></Suspense>;
 if(['evaluations','benefits','own-benefits'].includes(view))return <ReviewWorkspace client={client} view={view}/>;
 if(view==='applications'||view==='staff-applications'||view==='inbox') return <IntakeWorkspace client={client} mode={view}/>;
 if(view!=='public-rounds'){const rounds=<ConfigurationWorkspace client={client} mode="rounds" manager roundId={roundId} onOpenRound={onOpenRound} embedded={embedded}/>;return embedded?rounds:<SplitWorkspace wide="full"><div className={managementStyles.canvas}>{rounds}</div></SplitWorkspace>;}
 return <ConfigurationWorkspace client={client} mode="rounds" manager={false}/>;
}
