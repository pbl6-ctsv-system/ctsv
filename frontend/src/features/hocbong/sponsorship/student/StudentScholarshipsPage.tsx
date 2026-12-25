import {useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {allowNavigation} from '../../../../shared/hooks/useDirtyGuard';
import {KetQuaCongBoPage} from '../../pages/KetQuaCongBoPage';
import {StudentApplicationsPage} from './StudentApplicationsPage';
import styles from '../../components/HocBongPageLayout.module.css';
import {EditorialTabs} from '../../../../shared/ui/kit/FilterBar';
import {HocBongViewport} from '../../HocBongWorkspace';

export function StudentScholarshipsPage({client,permissions}:{client:AuthClient;permissions:readonly string[]}){
 const tt=permissions.includes('hocbong.taitro.self.read'),kkht=permissions.includes('hocbong.kkht.result.read');
 const [tab,setTab]=useState<'tt'|'kkht'>(tt?'tt':'kkht');
 function choose(next:'tt'|'kkht'){if(allowNavigation('/ca-nhan/hoc-bong/'+tab,'/ca-nhan/hoc-bong/'+next))setTab(next);}
 const content=<div className={styles.studentHub}><EditorialTabs baseId="hb-scholarship-kind" ariaLabel="Loại học bổng" tabs={[...(tt?[{id:'tt' as const,label:'Học bổng Tài trợ'}]:[]),...(kkht?[{id:'kkht' as const,label:'Kết quả KKHT đã công bố'}]:[])]} activeTab={tab} onSelect={choose}/><div id={'hb-scholarship-kind-panel-'+tab} role="tabpanel" aria-labelledby={'hb-scholarship-kind-tab-'+tab}>{tab==='tt'&&tt?<StudentApplicationsPage client={client} canInteract={permissions.includes('hocbong.taitro.self.interact')}/>:kkht?<KetQuaCongBoPage client={client}/>:<p>Bạn chưa có quyền xem học bổng cá nhân.</p>}</div></div>;
 return tab==='tt'?<HocBongViewport>{content}</HocBongViewport>:content;
}
