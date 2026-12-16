import {useEffect,useMemo,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import type {MySchedule,MySchedulePermissions,MySchedulePage,MyScheduleFilters,ScheduleMode} from '../types/my-schedules';
import {mySchedulesApi} from '../api/my-schedules';
import {handoverLabel,minutesHref,scheduleLocation,scheduleModes} from '../model/my-schedule.mjs';
import {roundDate,roundError} from '../model/round.mjs';
import {Badge,Banner,Button,Card,FilterBar,Pager,StateView,Table} from '../ui';
import styles from './MySchedules.module.css';

export function MyScheduleTable({items,permissions}:{items:MySchedule[];permissions:MySchedulePermissions}){
 return <Table caption="Lịch sinh hoạt đã phát hành" rows={items} rowKey={r=>r.lichHopId} columns={[
  {key:'round',label:'Đợt / Lớp',render:r=><div className={styles.cell}><strong>{r.tenDot}</strong><span>{r.tenLop} · {r.tenKhoa}</span><small>{r.tenHocKy||r.maHocKy} · {r.namHoc}</small><Badge tone="success">Đã phát hành</Badge></div>},
  {key:'time',label:'Ngày / Tiết',render:r=><div className={styles.cell+' '+styles.time}><strong>{roundDate(r.ngayHop)}</strong><span>Tiết {r.tietDau}–{r.tietCuoi}</span></div>},
  {key:'location',label:'Hình thức / Phòng',render:r=><div className={styles.cell}>{r.hinhThuc==='OFFLINE'&&<span>Trực tiếp</span>}<strong>{scheduleLocation(r)}</strong></div>},
  {key:'teacher',label:'GVCN chủ trì',render:r=><div className={styles.cell}><strong>{r.tenGiaoVien}</strong>{handoverLabel(r)&&<span className={styles.badge}><Badge tone={r.loaiHienThiGvcn==='DANG_PHU_TRACH'?'neutral':'history'}>{handoverLabel(r)}</Badge></span>}</div>},
  ...(permissions.bienBanLop?[{key:'minutes',label:'Biên bản',render:(r:MySchedule)=>{const href=minutesHref(r,permissions);return href?<a className={styles.link} href={href}>{r.cheDoBanGiao||r.loaiHienThiGvcn==='LICH_SU_DA_PHU_TRACH'?'Xem biên bản':'Mở biên bản'}</a>:'—';}}]:[]),
 ]}/>;
}
function urlFilters():MyScheduleFilters{const q=new URLSearchParams(location.search);return {dotId:q.get('dot')||q.get('dotId')||undefined,maHocKy:q.get('maHocKy')||undefined,cheDo:'TAT_CA'};}
export function MySchedulesPage({client}:FeaturePageProps){
 const api=useMemo(()=>mySchedulesApi(client),[client]);
 const [filters,setFilters]=useState<MyScheduleFilters>(urlFilters),[page,setPage]=useState(0),[revision,setRevision]=useState(0),[permissions,setPermissions]=useState<MySchedulePermissions|null>(null),[data,setData]=useState<MySchedulePage|null>(null),[busy,setBusy]=useState(true),[error,setError]=useState(''),[denied,setDenied]=useState(false);
 useEffect(()=>{const pop=()=>{setFilters(urlFilters());setPage(0);};window.addEventListener('popstate',pop);return()=>window.removeEventListener('popstate',pop);},[]);
 useEffect(()=>{
  const abort=new AbortController();setBusy(true);setData(null);setPermissions(null);setError('');setDenied(false);
  void (async()=>{const rights=await api.permissions(abort.signal);if(abort.signal.aborted)return;if(!rights.xemLich){setDenied(true);return;}setPermissions(rights);const result=await api.list({...filters,cheDo:rights.vaiTro==='GVCN'?filters.cheDo:'TAT_CA'},page,abort.signal);if(!abort.signal.aborted)setData(result);})()
   .catch(e=>{if(!abort.signal.aborted){if(e.status===403||e.status===401){setDenied(true);setPermissions(null);setData(null);}else setError(roundError(e));}}).finally(()=>{if(!abort.signal.aborted)setBusy(false);});
  return()=>abort.abort();
 },[api,filters,page,revision]);
 function allRounds(){const url=new URL(location.href);url.searchParams.delete('dot');url.searchParams.delete('dotId');url.searchParams.delete('maHocKy');history.replaceState(null,'',url);setFilters({cheDo:filters.cheDo});setPage(0);}
 return <div className={'shcn-dut page-stack '+styles.page}><header className="page-heading"><div><p className="eyebrow">SINH HOẠT CHỦ NHIỆM</p><h1>Lịch sinh hoạt của tôi</h1><p>Xem lịch họp đã phát hành và giảng viên chủ trì của từng đợt.</p></div></header>
  {denied?<StateView state="forbidden"/>:<Card title="Lịch họp đã phát hành">
   <FilterBar className={styles.filters} onSubmit={e=>e.preventDefault()}>
    {permissions?.vaiTro==='GVCN'&&<div className={styles.chips} role="group" aria-label="Phạm vi lịch GVCN">{Object.entries(scheduleModes).map(([key,label])=><Button key={key} size="sm" variant={(filters.cheDo??'TAT_CA')===key?'primary':'secondary'} aria-pressed={(filters.cheDo??'TAT_CA')===key} disabled={busy} onClick={()=>{setFilters(v=>({...v,cheDo:key as ScheduleMode}));setPage(0);}}>{label}</Button>)}</div>}
    {(filters.dotId||filters.maHocKy)&&<Button disabled={busy} onClick={allRounds}>Xem tất cả đợt</Button>}
    <Button icon="refresh-cw" disabled={busy} onClick={()=>setRevision(v=>v+1)}>Cập nhật lịch</Button>
   </FilterBar>
   {busy?<StateView state="loading"/>:error?<StateView state="error" detail={error} onRetry={()=>setRevision(v=>v+1)}/>:data&&permissions&&<>
    {data.thongBao&&<Banner tone="warning" title={data.thongBao}/>}
    {data.items.length?<MyScheduleTable items={data.items} permissions={permissions}/>:<StateView state="empty" title="Chưa có lịch sinh hoạt phù hợp" detail={data.thongBao??(filters.cheDo&&filters.cheDo!=='TAT_CA'?'Thử chọn phạm vi lịch khác.':'Lịch sẽ xuất hiện khi đợt của lớp bạn được phát hành.')}/>}
    <Pager page={data.page} size={data.size} total={data.totalElements} onChange={setPage} disabled={busy} label="lịch họp"/>
   </>}
  </Card>}
 </div>;
}
