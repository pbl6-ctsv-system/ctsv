import {useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {allowNavigation} from '../../../../shared/hooks/useDirtyGuard';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {KetQuaCongBoPage} from '../../pages/KetQuaCongBoPage';
import {StudentApplicationsPage} from './StudentApplicationsPage';
import styles from '../Notices.module.css';

export function StudentScholarshipsPage({client,permissions}:{client:AuthClient;permissions:readonly string[]}){
 const tt=permissions.includes('hocbong.taitro.self.read'),kkht=permissions.includes('hocbong.kkht.result.read');
 const [tab,setTab]=useState<'tt'|'kkht'>(tt?'tt':'kkht');
 function choose(next:'tt'|'kkht'){if(allowNavigation('/ca-nhan/hoc-bong/'+tab,'/ca-nhan/hoc-bong/'+next))setTab(next);}
 return <div className={styles.page}><div className={styles.actions}>{tt&&<Button variant={tab==='tt'?'primary':'secondary'} onClick={()=>choose('tt')}>Học bổng Tài trợ</Button>}{kkht&&<Button variant={tab==='kkht'?'primary':'secondary'} onClick={()=>choose('kkht')}>Kết quả KKHT đã công bố</Button>}</div>{tab==='tt'&&tt?<StudentApplicationsPage client={client} canInteract={permissions.includes('hocbong.taitro.self.interact')}/>:kkht?<KetQuaCongBoPage client={client}/>:<p>Bạn chưa có quyền xem học bổng cá nhân.</p>}</div>;
}
