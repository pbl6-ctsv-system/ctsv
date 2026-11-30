import {lazy,Suspense} from 'react';
import type {FeaturePageProps} from '../../shared/types/module';
import {ConfigurationWorkspace} from './configuration/ConfigurationWorkspace';
import {IntakeWorkspace} from './intake/IntakeWorkspace';
import {ReviewWorkspace} from './review/ReviewWorkspace';
const DecisionWorkspace=lazy(()=>import('./decisions/DecisionWorkspace').then(m=>({default:m.DecisionWorkspace})));
const SigningWorkspace=lazy(()=>import('./signing/SigningWorkspace').then(m=>({default:m.SigningWorkspace})));
const SigningAdminWorkspace=lazy(()=>import('./signing-admin/SigningAdminWorkspace').then(m=>({default:m.SigningAdminWorkspace})));
const CertificateWorkspace=lazy(()=>import('./signing-admin/CertificateWorkspace').then(m=>({default:m.CertificateWorkspace})));
const PublicationWorkspace=lazy(()=>import('./publication/PublicationWorkspace').then(m=>({default:m.PublicationWorkspace})));
const OwnResultsWorkspace=lazy(()=>import('./publication/OwnResultsWorkspace').then(m=>({default:m.OwnResultsWorkspace})));
const ReportsWorkspace=lazy(()=>import('./reports/ReportsWorkspace').then(m=>({default:m.ReportsWorkspace})));
const PolicyWorkspace=lazy(()=>import('./configuration/policies/PolicyWorkspace').then(m=>({default:m.PolicyWorkspace})));
const EvidenceWorkspace=lazy(()=>import('./evidence/EvidenceWorkspace').then(m=>({default:m.EvidenceWorkspace})));
export function ConfigurationPage({client,view}:FeaturePageProps) {
 if(view==='evidence'||view==='own-evidence')return <Suspense fallback={<p role="status">Đang mở quản lý minh chứng…</p>}><EvidenceWorkspace client={client} own={view==='own-evidence'}/></Suspense>;
 if(view==='policies')return <Suspense fallback={<p role="status">Đang mở chính sách…</p>}><PolicyWorkspace client={client}/></Suspense>;
 if(view==='statistics'||view==='result-reports')return <Suspense fallback={<p role="status">Đang mở báo cáo…</p>}><ReportsWorkspace client={client} leadership={view==='result-reports'}/></Suspense>;
 if(view==='publication')return <Suspense fallback={<p role="status">Đang mở công bố…</p>}><PublicationWorkspace client={client}/></Suspense>;
 if(view==='own-results')return <Suspense fallback={<p role="status">Đang mở kết quả…</p>}><OwnResultsWorkspace client={client}/></Suspense>;
 if(view==='signing-support')return <Suspense fallback={<p role="status">Đang mở quản trị sự cố…</p>}><SigningAdminWorkspace client={client}/></Suspense>;
 if(view==='signing-certificates')return <Suspense fallback={<p role="status">Đang mở quản lý chứng thư…</p>}><CertificateWorkspace client={client}/></Suspense>;
 if(view==='signing')return <Suspense fallback={<p role="status">Đang mở tài liệu ký số…</p>}><SigningWorkspace client={client}/></Suspense>;
 if(view==='decisions')return <Suspense fallback={<p role="status">Đang mở Hội đồng và quyết định…</p>}><DecisionWorkspace client={client}/></Suspense>;
 if(['evaluations','benefits','own-benefits'].includes(view))return <ReviewWorkspace client={client} view={view}/>;
 if(view==='applications'||view==='staff-applications'||view==='inbox') return <IntakeWorkspace client={client} mode={view}/>;
 return <ConfigurationWorkspace client={client} mode={view==='policies'?'policies':'rounds'} manager={view!=='public-rounds'}/>;
}
