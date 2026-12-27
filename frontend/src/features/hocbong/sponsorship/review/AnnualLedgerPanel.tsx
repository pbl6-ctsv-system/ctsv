import {HocBongSortHeader} from '../../components/HocBongSortHeader';
import {orderRows,nextOrder,compareDecimal,type TableOrder} from '../../components/table-order.mjs';
import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {studentError} from '../student/student-model.mjs';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {DataTable} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {getAnnualLedger} from './api';
import type {AnnualLedger,Candidate,LedgerEntry} from './types';
import styles from '../../components/HocBongPageLayout.module.css';

const money=(v:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(v))+' VND';
const date=(v:string)=>new Date(v).toLocaleString('vi-VN');

function LedgerEntries({entries,label}:{entries:LedgerEntry[];label:string}){
 const [order,setOrder]=useState<TableOrder<'date'|'amount'>>(null);
 const visible=orderRows(entries,order,(e,key)=>key==='amount'?e.amount:Date.parse(e.recordedAt),compareDecimal);
 if(!entries.length)return <p className={styles.muted}>Chưa có khoản đã ghi sổ phù hợp. Không cộng học bổng đang xét vào tổng này.</p>;
 return <DataTable responsiveCards={false} ariaLabel={label}><thead><tr><th>Học bổng</th><HocBongSortHeader label="Ghi sổ lúc" column="date" order={order} onSort={key=>setOrder(old=>nextOrder(old,key))}/><HocBongSortHeader label="Số tiền" column="amount" order={order} onSort={key=>setOrder(old=>nextOrder(old,key))}/><th>Loại ghi sổ</th></tr></thead><tbody>{visible.map(entry=><tr key={entry.id}>
  <td data-label="Học bổng">{entry.title}</td><td data-label="Ghi sổ lúc">{date(entry.recordedAt)}</td><td data-label="Số tiền">{money(entry.amount)}</td>
  <td data-label="Loại ghi sổ">{entry.adjustmentForId?'Điều chỉnh':'Khoản cấp'}{entry.adjustmentReason&&<p className={styles.muted}>{entry.adjustmentReason}</p>}</td>
 </tr>)}</tbody></DataTable>;
}

export function CapturedLedger({candidate}:{candidate:Candidate}){
 const basis=candidate.ledgerBasis;
 if(candidate.ledgerStatus!=='ASSESSED'||!basis||basis.status!=='ASSESSED')return <p className={styles.status}>Phiên cũ chưa kiểm tra tổng học bổng đã nhận trong năm. Căn cứ cũ được giữ nguyên.</p>;
 return <details className={styles.disclosure}><summary>Căn cứ tổng năm tại lần xét · Phiên {candidate.version}</summary><div className={styles.readSection}>
  <dl className={styles.summaryFacts}><div><dt>Tổng đã nhận tại mốc xét</dt><dd>{money(basis.total)}</dd></div><div><dt>Ngưỡng đã dùng</dt><dd>{money(candidate.threshold)}</dd></div><div><dt>Năm học</dt><dd>{basis.academicYear}</dd></div></dl>
  <p>Chốt căn cứ lúc {date(basis.asOf)}. Các khoản phát sinh sau mốc này không làm đổi phiên đã lưu.</p>
  <LedgerEntries entries={basis.entries} label={'Căn cứ tổng năm phiên '+candidate.version}/>
 </div></details>;
}

export function AnnualLedgerPanel({client,id,etag,submissionNumber,captured,autoLoad=false,onReadyChange,onConflict,onAccessLost}:{client:AuthClient;id:string;etag:string;submissionNumber:number;captured?:Candidate;autoLoad?:boolean;onReadyChange?:(ready:boolean)=>void;onConflict?:()=>void;onAccessLost:(message:string)=>void}){
 const owner=client.accountId(),generation=client.sessionGeneration?.();
 const [requested,setRequested]=useState(autoLoad),[refresh,setRefresh]=useState(0),[data,setData]=useState<AnnualLedger|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(false);
 useEffect(()=>{
  if(!requested)return;
  const c=new AbortController();let active=true;
  const live=()=>active&&owner===client.accountId()&&generation===client.sessionGeneration?.();
  setLoading(true);setData(null);setError('');onReadyChange?.(false);
  getAnnualLedger(client,id,c.signal).then(v=>{
   if(!live())return;
   if(v.etag!==etag||v.submissionNumber!==submissionNumber){onConflict?.();throw new Error('Hồ sơ đã thay đổi. Đối chiếu lại hồ sơ trước khi lập kết quả dự kiến.');}
   setData(v);onReadyChange?.(true);
  }).catch(e=>{if(!live())return;if(e instanceof ApiError&&[401,403].includes(e.status))onAccessLost('Phiên làm việc hoặc quyền xem hồ sơ đã thay đổi.');else setError(e instanceof ApiError?e.code==='LEDGER_INTEGRITY_FAILED'?'Căn cứ sổ học bổng chưa hợp lệ. Cần kiểm tra các khoản và điều chỉnh.':e.code==='LEDGER_AMOUNT_OVERFLOW'?'Tổng học bổng vượt giới hạn lưu trữ. Cần kiểm tra sổ trước khi xét.':studentError(e):e instanceof Error?e.message:'Không đọc được tổng học bổng trong năm.');}).finally(()=>{if(live())setLoading(false);});
  const off=client.onSessionEnded?.(()=>{active=false;c.abort();setData(null);onReadyChange?.(false);onAccessLost('Phiên làm việc đã kết thúc.');});
  return()=>{active=false;c.abort();off?.();onReadyChange?.(false);};
 },[client,owner,generation,id,etag,submissionNumber,requested,refresh,onReadyChange,onConflict]);
 const changed=data&&captured?.ledgerStatus==='ASSESSED'&&captured.receivedYearTotal!==null&&captured.receivedYearTotal!==data.total;
 return <section className={styles.readSection} aria-label="Tổng học bổng tài trợ trong năm"><h3>Tổng học bổng Tài trợ trong năm</h3>
  {!requested&&<Button variant="secondary" onClick={()=>setRequested(true)}>Xem tổng năm hiện tại</Button>}
  {loading&&<p role="status">Đang kiểm tra sổ học bổng đã nhận…</p>}
  {error&&<Alert>{error}</Alert>}{error&&<Button variant="secondary" disabled={loading} onClick={()=>setRefresh(v=>v+1)}>Thử tải lại tổng năm</Button>}
  {data&&<><dl className={styles.summaryFacts}><div><dt>Tổng đã nhận hiện tại</dt><dd>{money(data.total)}</dd></div><div><dt>Ngưỡng xét</dt><dd>{money(data.threshold)}</dd></div><div><dt>Năm học</dt><dd>{data.academicYear}</dd></div></dl>
   <p className={styles.muted}>Số liệu lúc {date(data.asOf)}; gồm các khoản đã ghi sổ và điều chỉnh, không cộng học bổng đang xét.</p>
   {data.reachesThreshold&&<p className={styles.pending}>Tổng đã nhận đạt ngưỡng. Nếu đề xuất Trúng tuyển, hồ sơ sẽ được gắn nhãn Chờ Hội đồng xem xét; không tự từ chối hồ sơ.</p>}
   {changed&&<p className={styles.pending}>Tổng hiện tại đã khác tổng {money(captured!.receivedYearTotal!)} tại phiên dự kiến đã lưu. Có thể lập phiên dự kiến mới; căn cứ phiên cũ được giữ nguyên.</p>}
   <details className={styles.disclosure}><summary>Các khoản trong tổng hiện tại ({data.entries.length})</summary><LedgerEntries entries={data.entries} label="Các khoản trong tổng năm hiện tại"/></details>
   <Button variant="secondary" disabled={loading} onClick={()=>setRefresh(v=>v+1)}>Cập nhật tổng năm</Button>
  </>}
 </section>;
}
