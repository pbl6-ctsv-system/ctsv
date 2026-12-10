import {useEffect,useMemo,useRef,useState,type ReactNode} from 'react';
import type {AuthClient} from '../../shared/types/api';
import type {navigationSections} from '../navigation/modules.mjs';
import {Icon} from '../../shared/ui/Icon';
import {FunctionSearch} from '../navigation/FunctionSearch';
import {NotificationBell} from '../navigation/NotificationBell';
import {SidebarCollapsedContext} from '../navigation/SidebarState';
import {flattenNavigation,workspacePresentation,breadcrumbFor} from '../navigation/role-ui.mjs';
import dutLogo from '../../shared/assets/dut-logo.png';
import styles from './AppShell.module.css';
import controls from '../../shared/ui/Controls.module.css';
import {PageBreadcrumbProvider,useCurrentBreadcrumbs,type PageCrumb} from '../../shared/ui/PageBreadcrumbs';
type Props={username?:string;busy:boolean;onLogout:()=>Promise<void>;navigation?:ReactNode;children:ReactNode;sections?:ReturnType<typeof navigationSections>;path?:string;onNavigate?:(path:string)=>void;client?:AuthClient;skin?:boolean};
export function AppShell(props:Props){return <PageBreadcrumbProvider><WorkspaceShell {...props}/></PageBreadcrumbProvider>;}
function WorkspaceShell({username,busy,onLogout,navigation,children,sections=[],path='/',onNavigate,client,skin=true}:Props){
 const [collapsed,setCollapsed]=useState(()=>{try{return localStorage.getItem('ctsv.ui.sidebar-collapsed')==='true';}catch{return false;}});
 const scroll=useRef<HTMLDivElement>(null),entries=useMemo(()=>flattenNavigation(sections),[sections]),space=workspacePresentation(entries),custom=useCurrentBreadcrumbs(path),crumbs:PageCrumb[]=custom??breadcrumbFor(entries,path).map((label:string)=>({label}));
 const trailKey=JSON.stringify(crumbs.map(c=>[c.label,c.href]));
 useEffect(()=>{scroll.current?.scrollTo({top:0});},[path,trailKey]);
 function toggle(){setCollapsed(v=>{try{localStorage.setItem('ctsv.ui.sidebar-collapsed',String(!v));}catch{}return !v;});}
 if(!username)return <div className={styles.guest}><header>Cổng công tác sinh viên</header><main id="ctsv-main" tabIndex={-1} className={controls.controls}>{children}</main></div>;
 return <div className={styles.shell} data-sidebar-collapsed={collapsed}>
  <a className={styles.skip} href="#ctsv-main">Đến nội dung chính</a>
  <aside className={styles.sidebar} aria-label="Không gian làm việc">
   <a className={styles.brand} href="/" onClick={e=>{if(onNavigate&&!e.ctrlKey&&!e.metaKey){e.preventDefault();onNavigate('/');}}}><img src={dutLogo} alt="DUT"/><span><strong>DUT</strong><small>Công tác Sinh viên</small></span></a>
   <div className={styles.context}><Icon name={space.kind==='admin'?'shield':space.kind==='student'?'book':'grid'}/><div><small>KHÔNG GIAN LÀM VIỆC</small><strong>{space.space}</strong></div></div>
   <div className={styles.navScroll}><SidebarCollapsedContext value={collapsed}>{navigation}</SidebarCollapsedContext></div>
   <div className={styles.dock}><span className={styles.avatar}>{username.replace(/^dev\./,'').slice(0,2).toUpperCase()}</span><span><strong>{username}</strong><small>{space.label}</small></span></div>
  </aside>
  <section className={styles.workspace}>
   <header className={styles.topbar}><div className={styles.headerLeft}><button className={styles.iconButton} onClick={toggle} aria-label={collapsed?'Mở rộng menu':'Thu gọn menu'} aria-expanded={!collapsed}><Icon name="menu"/></button><nav className={styles.breadcrumb} aria-label="Đường dẫn"><a href="/" onClick={e=>{if(onNavigate&&!e.ctrlKey&&!e.metaKey){e.preventDefault();onNavigate('/');}}}>Cổng CTSV</a>{crumbs.map((c,i)=><span key={i}><Icon name="chevron"/>{c.href&&i<crumbs.length-1?<a href={c.href} onClick={e=>{if(c.onSelect&&!e.ctrlKey&&!e.metaKey&&!e.shiftKey&&!e.altKey){e.preventDefault();c.onSelect();}}}>{c.label}</a>:<span aria-current={i===crumbs.length-1?'page':undefined}>{c.label}</span>}</span>)}</nav></div>
    <div className={styles.headerRight}>{onNavigate&&<FunctionSearch entries={entries} onNavigate={onNavigate}/>}<span className={styles.divider}/>{client&&entries.some(e=>e.path==='/thong-bao')&&<NotificationBell client={client}/>}<div className={styles.profile}><span className={styles.avatar}>{username.replace(/^dev\./,'').slice(0,2).toUpperCase()}</span><span><strong>{username}</strong><small>{space.label}</small></span></div><button className={styles.iconButton} onClick={()=>void onLogout()} disabled={busy} aria-label="Đăng xuất" title="Đăng xuất"><Icon name="logout"/></button></div>
   </header>
   <div className={styles.scrollArea} ref={scroll}><main id="ctsv-main" tabIndex={-1} data-content-skin={skin?'dut':'legacy'} className={`${styles.content} ${controls.controls}`}>{children}</main><footer className={styles.footer}><span>Trường Đại học Bách khoa · Đại học Đà Nẵng</span><span>Phòng Công tác Sinh viên</span></footer></div>
  </section>
 </div>;
}
