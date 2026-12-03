import { useState } from 'react';
import { Badge, Tabs } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { GrantsTab } from './GrantsTab.tsx';
import { MatrixTab } from './MatrixTab.tsx';
import { KillSwitchTab } from './KillSwitchTab.tsx';
import { AuditTab } from './AuditTab.tsx';
import './authz-admin.css';
export function AuthzAdminPage(props:AdminProps) {
  const [tab,setTab]=useState('grants');
  return <div className="authz-admin page-stack">
    <header className="page-heading"><div><p className="eyebrow">NỀN TẢNG CTSV</p><h1>Quản trị phân quyền</h1><p>Cấp quyền đúng phạm vi, quản lý vai trò và theo dõi mọi thay đổi.</p></div><Badge icon="shield-check">Quản trị hệ thống</Badge></header>
    <Tabs label="Quản trị phân quyền 3 cấp" value={tab} onChange={setTab} items={[
      {id:'grants',label:'Cấp quyền cá nhân',content:tab==='grants'?<GrantsTab {...props}/>:null},
      {id:'matrix',label:'Ma trận vai trò',content:tab==='matrix'?<MatrixTab {...props}/>:null},
      {id:'switches',label:'Tắt / Bật khẩn cấp',content:tab==='switches'?<KillSwitchTab {...props}/>:null},
      {id:'audit',label:'Nhật ký',content:tab==='audit'?<AuditTab {...props}/>:null},
    ]}/>
  </div>;
}
