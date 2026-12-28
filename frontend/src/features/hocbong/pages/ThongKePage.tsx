import {HocBongSortHeader} from '../components/HocBongSortHeader';
import {nextOrder,type TableOrder} from '../components/table-order.mjs';
import {useContext,useEffect,useId,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import type {StatsCatalogue,StatsFilters,StatsReport,StatsGroup} from '../types/statistics';
import {readStatsCatalogue,readStatsPage} from '../api/statistics';
import {exactDecimal} from '../api/data-presentation.mjs';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongPagination} from '../components/HocBongPagination';
import {StatisticsCharts} from '../components/StatisticsCharts';
import {StatisticsExcelExport} from '../components/statistics/StatisticsExcelExport';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import palette from '../HocBongWorkspace.module.css';
import styles from './ThongKePage.module.css';

const empty=(academicYear:string):StatsFilters=>({academicYear,semesterId:null,roundId:null,cohortId:null,facultyId:null,groupId:null,programmeId:null});
const distinct=<T,>(items:T[],key:(x:T)=>string)=>[...new Map(items.map(x=>[key(x),x])).values()];
function message(error:unknown){return error instanceof ApiError?error.message+(error.status===400?' Hãy thu hẹp học kỳ hoặc đợt và kiểm tra bộ lọc.':''):error instanceof Error?error.message:'Chưa tải được thống kê. Vui lòng thử lại.';}
export function ThongKePage({client}:FeaturePageProps){
 const canRead=useContext(HocBongPermissions).includes('hocbong.kkht.round.read');
 const cached=useRef<{catalogue:StatsCatalogue;filters:StatsFilters;report:StatsReport}|null>(null);
 const [order,setOrder]=useState<TableOrder>(null);
 const [expandedFilters,setExpandedFilters]=useState(false),advancedFiltersId=useId();
 const [year,setYear]=useState<string|undefined>(),[catalogue,setCatalogue]=useState<StatsCatalogue|null>(null),[filters,setFilters]=useState<StatsFilters>(empty('')),[report,setReport]=useState<StatsReport|null>(null);
 const [tick,setTick]=useState(0),[error,setError]=useState(''),[denied,setDenied]=useState(false),[catalogueLoading,setCatalogueLoading]=useState(false),[loading,setLoading]=useState(false),[page,setPage]=useState(0),[years,setYears]=useState<string[]>([]);
 useEffect(()=>client.onSessionEnded(()=>{cached.current=null;setDenied(true);setReport(null);setCatalogue(null);}),[client]);
 useEffect(()=>{
  if(!canRead||denied){setReport(null);setCatalogue(null);setYears([]);return;}
  const a=new AbortController();setReport(null);setCatalogue(null);setError('');setCatalogueLoading(true);
  void readStatsCatalogue(client,year,a.signal).then(value=>{if(a.signal.aborted)return;setCatalogue(value);setYears(value.academicYears);setFilters(old=>value.academicYear===old.academicYear?old:empty(value.academicYear??''));}).catch(e=>{if(!a.signal.aborted){setError(message(e));if(e instanceof ApiError&&[401,403].includes(e.status))setDenied(true);}}).finally(()=>{if(!a.signal.aborted)setCatalogueLoading(false);});
  return()=>a.abort();
 },[client,year,tick,canRead,denied]);
 useEffect(()=>{
  if(!canRead||denied||!catalogue||!filters.academicYear||catalogue.academicYear!==filters.academicYear){cached.current=null;setLoading(false);return;}
  const a=new AbortController();setError('');setLoading(true);
  const previous=cached.current?.filters===filters&&cached.current.catalogue===catalogue?cached.current.report:null;
  if(!previous)setReport(null);
  void readStatsPage(client,filters,page,order,previous,a.signal).then(value=>{
   if(a.signal.aborted)return;
   if(page>0&&!value.groups.length){setPage(0);return;}
   cached.current={catalogue,filters,report:value};setReport(value);
  }).catch(e=>{if(!a.signal.aborted){cached.current=null;
   if(previous&&e instanceof ApiError&&e.status===409){setReport(null);setPage(0);setTick(n=>n+1);return;}
   setError(message(e));setReport(null);if(e instanceof ApiError&&[401,403].includes(e.status)){setDenied(true);setCatalogue(null);}}}).finally(()=>{if(!a.signal.aborted)setLoading(false);});
  return()=>a.abort();
 },[client,catalogue,filters,canRead,denied,page,order]);
 const rounds=(catalogue?.rounds??[]).filter(r=>!filters.semesterId||r.semester.id===filters.semesterId);
 const allGroups=rounds.filter(r=>!filters.roundId||r.id===filters.roundId).flatMap(r=>r.groups);
 const cohorts=distinct(allGroups,g=>g.cohortId),facultyGroups=allGroups.filter(g=>!filters.cohortId||g.cohortId===filters.cohortId),faculties=distinct(facultyGroups.filter(g=>g.facultyId!==null),g=>g.facultyId!);
 const groups=distinct(facultyGroups.filter(g=>!filters.facultyId||g.facultyId===filters.facultyId),g=>g.id),programmes=distinct(groups.filter(g=>!filters.groupId||g.id===filters.groupId).flatMap(g=>g.programmes),p=>p.id);
 function change(key:keyof StatsFilters,value:string){setReport(null);setError('');setPage(0);setFilters(old=>{
  const v=value||null;
  if(key==='semesterId')return {...empty(old.academicYear),semesterId:v};
  if(key==='roundId')return {...empty(old.academicYear),semesterId:old.semesterId,roundId:v};
  if(key==='cohortId')return {...old,cohortId:v,facultyId:null,groupId:null,programmeId:null};
  if(key==='facultyId')return {...old,facultyId:v,groupId:null,programmeId:null};
  if(key==='groupId')return {...old,groupId:v,programmeId:null};
  return {...old,[key]:v};
 });}
 function clearFilters(){setReport(null);setError('');setPage(0);setFilters(empty(filters.academicYear));}
 const advancedFilterCount=[filters.cohortId,filters.facultyId,filters.groupId,filters.programmeId].filter(v=>v!==null).length;
 const select=(label:string,key:keyof StatsFilters,items:{id:string;name:string}[])=> <label className={key==='roundId'?styles.roundField:key==='semesterId'?styles.semesterField:undefined}>{label}<select aria-label={label} value={filters[key]??''} onChange={e=>change(key,e.target.value)}><option value="">Tất cả</option>{items.map(x=><option key={x.id} value={x.id}>{x.name}</option>)}</select></label>;
 const label=(g:StatsGroup)=>`${g.cohortCode??'Khóa #'+g.cohortId} · ${g.facultyName??'Khoa #'+(g.facultyId??'—')} · ${g.name??'Nhóm #'+g.id}`;
 const totalGroups=report?.ranking?.length??0;
 const selectedPage=Math.min(page,Math.max(0,Math.ceil(totalGroups/20)-1));
 return <div className={`${palette.workspace} ${styles.page}`}>
  <header className={styles.header} data-hb-page-header><div><h1>Thống kê KKHT</h1><p>Theo học kỳ, đợt xét và nhóm CTĐT.</p></div><Button icon="reload" variant="secondary" disabled={loading||catalogueLoading||denied||!canRead} onClick={()=>setTick(n=>n+1)}>Tải lại thống kê</Button></header>
  {!canRead||denied?<Alert>Bạn chưa có quyền xem thống kê KKHT. Hãy tải lại quyền hoặc đăng nhập lại.</Alert>:<>
   <section className={styles.filters} data-hb-filter-toolbar aria-label="Bộ lọc thống kê KKHT">
    <div className={styles.primaryFilters}>
     <label className={styles.yearField}>Năm học<select aria-label="Năm học" value={year??catalogue?.academicYear??''} disabled={catalogueLoading} onChange={e=>{setReport(null);setPage(0);setFilters(empty(e.target.value));setYear(e.target.value);}}><option value="" disabled>Chọn năm học</option>{years.map(y=><option key={y} value={y}>{y}</option>)}</select></label>
     {catalogue&&<>{select('Học kỳ','semesterId',distinct(catalogue.rounds.map(r=>r.semester),s=>s.id).map(s=>({id:s.id,name:s.name??s.code})))}{select('Đợt xét','roundId',rounds.map(r=>({id:r.id,name:r.name})))}</>}
     <div className={styles.filterActions}>
      <Button icon="next" className={styles.filterToggle} variant="secondary" aria-expanded={expandedFilters} aria-controls={advancedFiltersId} disabled={!catalogue} onClick={()=>setExpandedFilters(v=>!v)}>{expandedFilters?'Thu gọn bộ lọc':'Bộ lọc khác'}{advancedFilterCount>0?` (${advancedFilterCount})`:''}</Button>
      <Button icon="filterClear" variant="secondary" disabled={!catalogue||catalogueLoading||!Object.entries(filters).some(([key,value])=>key!=='academicYear'&&value!==null)} onClick={clearFilters}>Xóa bộ lọc</Button>
     </div>
    </div>
    <div id={advancedFiltersId} className={styles.secondaryFilters} hidden={!expandedFilters}>
     {catalogue&&<>{select('Khóa','cohortId',cohorts.map(g=>({id:g.cohortId,name:g.cohortCode??'Khóa #'+g.cohortId})))}{select('Khoa','facultyId',faculties.map(g=>({id:g.facultyId!,name:g.facultyName??g.facultyId!})))}{select('Nhóm CTĐT','groupId',groups.map(g=>({id:g.id,name:label(g)})))}{select('CTĐT','programmeId',programmes.map(p=>({id:p.id,name:p.name??p.code??'CTĐT #'+p.id})))}</>}
    </div>
   </section>
   {error&&<Alert>{error}</Alert>}
   {(loading||catalogueLoading)&&<p role="status">Đang tải thống kê từ máy chủ…</p>}
   {!catalogueLoading&&catalogue&&!catalogue.academicYear&&<p>Chưa có đợt xét KKHT để thống kê.</p>}
   {report&&<>
    <p className={styles.notice}>Kết quả và tiền chính thức lấy từ phiên Hội đồng đã được Phó phòng xác nhận. Số liệu Đạt/Không đạt/Không xét lấy đúng lần xét đi kèm.</p>
    <section className={styles.cards} aria-label="Tổng hợp thống kê">
     <div><span>Sinh viên được cấp</span><strong>{report.totals.recipientCount}</strong><small>Số người khác nhau trong bộ lọc</small></div>
     <div><span>Lượt cấp học bổng</span><strong>{report.totals.awardCount}</strong><small>Một sinh viên có thể nhận ở nhiều kỳ</small></div>
     <div><span>Tổng tiền cấp</span><strong>{exactDecimal(report.totals.finalAmount)} <small>VND</small></strong></div>
     <div><span>Đợt đã xác nhận / tổng đợt</span><strong>{report.progress.confirmedRoundCount} / {report.progress.roundCount}</strong><small>{report.progress.assessedRoundCount} đã chạy xét · {report.progress.publishedRoundCount} đã công bố</small></div>
    </section>
    <section className={styles.resultsSummary} aria-label="Kết quả xét và Hội đồng"><p>{report.totals.studentCount} sinh viên · {report.totals.assessmentCount} lượt xét: <strong>{report.totals.eligibleCount} Đạt</strong> · {report.totals.failedCount} Không đạt · {report.totals.notAssessedCount} Không xét.</p><p>Hội đồng: {report.totals.awardCount} Cấp · {report.totals.notGrantedCount} Không cấp. Được cấp loại A: {report.totals.levelA} · B: {report.totals.levelB} · C: {report.totals.levelC}.</p></section>
    {report.progress.confirmedRoundCount===0&&<p>Chưa có kết quả đã xác nhận phù hợp. Các đợt chưa xác nhận chỉ được tính trong phần tiến độ.</p>}
    <StatisticsCharts report={report}/>
    <section aria-label="Quỹ và kết quả theo nhóm" className={styles.details}>
     <div className={styles.detailsHeader}><h2>Chi tiết theo nhóm và học kỳ</h2><StatisticsExcelExport client={client} report={report} order={order}/></div><p>Quỹ là của toàn nhóm CTĐT, kể cả khi lọc một CTĐT thành viên. Tiền cấp theo bộ lọc được trình bày riêng với tiền cấp toàn nhóm.</p>
     {report.semesters.length>1&&<p>Quỹ được tách theo từng kỳ; không cộng lặp số dư chuyển kỳ thành ngân sách cả năm.</p>}
     {!report.groups.length?<p>Không có dữ liệu nhóm đã xác nhận phù hợp.</p>:<>
      <div className={styles.table} role="region" aria-label="Bảng thống kê nhóm CTĐT" tabIndex={0}><table><thead><tr>{['Học kỳ','Đợt','Nhóm CTĐT'].map(h=><th key={h} scope="col">{h}</th>)}{[['recipients','SV được cấp'],['awards','Lượt cấp'],['amount','Tiền cấp theo bộ lọc'],['openingBalance','Số dư đầu kỳ'],['tuitionPaid','Thực nộp tính quỹ'],['generatedFund','Quỹ phát sinh'],['budget','Ngân sách nhóm'],['grantedAmount','Tiền cấp toàn nhóm'],['remaining','Còn lại toàn nhóm']].map(([key,label])=><HocBongSortHeader key={key} label={label} column={key} order={order} onSort={key=>{setOrder(old=>nextOrder(old,key));setPage(0);}}/>)}</tr></thead><tbody>{(loading?[]:report.groups).map(g=><tr key={g.semester.id+':'+g.roundId+':'+g.group.id}><td>{g.semester.code}</td><td>{report.rounds.find(r=>r.round.id===g.roundId)?.round.number}</td><th scope="row">{label(g.group)}</th><td>{g.counts.recipientCount}</td><td>{g.counts.awardCount}</td><td data-hb-numeric>{exactDecimal(g.counts.finalAmount)}</td>{(['openingBalance','tuitionPaid','generatedFund','budget','grantedAmount','remaining'] as const).map(k=><td key={k} className={k==='remaining'&&g.funds.remaining.startsWith('-')?styles.negative:undefined}>{exactDecimal(g.funds[k])}{k==='remaining'&&g.funds.remaining.startsWith('-')&&<small>Vượt quỹ</small>}</td>)}</tr>)}</tbody></table></div>
      <p className={styles.hint}>Đơn vị tiền: VND. Học phí thực nộp và số dư giữ nguyên dấu theo căn cứ đã lưu.</p><HocBongPagination page={selectedPage} total={totalGroups} size={20} label="Phân trang thống kê nhóm" onChange={setPage}/>
     </>}
    </section>
   </>}
  </>}
 </div>;
}
