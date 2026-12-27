import {HocBongSuggestions} from './HocBongSuggestions';
import {useEffect,useId,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {HocBongButton as Button} from './HocBongButton';
import {listRules,readRule} from '../api/rules';
import type {ConfigurationSelection,RoundConfiguration,RoundDetail} from '../types/round';
import type {RuleDetail,RuleV2} from '../types/rule';
import styles from './RuleConfiguration.module.css';

export const emptyConfiguration=():ConfigurationSelection=>({ruleVersionId:null,applyGraduationEligibility:null,programTypeFilter:null});
export function configurationReady(value:ConfigurationSelection,rule:RuleV2|null):value is RoundConfiguration{
 return !!rule&&rule.id===value.ruleVersionId&&typeof value.applyGraduationEligibility==='boolean'&&value.programTypeFilter!==null
  &&(!value.applyGraduationEligibility||rule.conditions.some(c=>c.type==='GRADUATION_ELIGIBLE'))
  &&(value.programTypeFilter==='KHONG_LOC'||rule.conditions.some(c=>c.type==='PROGRAM_TYPE'));
}
const decimal=(value:string)=>value.replace(/0+$/,'').replace(/\.$/,'').replace('.',',');
const date=(value:string)=>value.split('-').reverse().join('/');
export function RuleSummary({rule}:{rule:RuleDetail}){
 return <section className={styles.summary} aria-label="Nội dung phiên quy tắc">
  <h3>{rule.formatVersion===2?`Quyết định ${rule.decisionNumber} · Phiên ${rule.version}`:`Mẫu quy tắc cũ · Phiên ${rule.version}`}</h3>
  <p>{rule.legalBasis}</p><p className={styles.hint}>Hiệu lực từ {date(rule.effectiveFrom)}{rule.effectiveTo?` đến ${date(rule.effectiveTo)}`:''}. </p>
  {rule.formatVersion===1?<p>Đây là quy tắc lịch sử, chỉ để đối chiếu. Chọn một phiên quy tắc hiện hành khi cấu hình lại đợt.</p>:<>
   <ul>{rule.conditions.map(c=><li key={c.type}>{c.type==='ACADEMIC_AVERAGE_MIN'?`Điểm trung bình học bổng từ ${decimal(c.minimum)} trở lên`:c.type==='CONDUCT_SCORE_MIN'?`Điểm rèn luyện từ ${c.minimum} trở lên`:c.type==='COURSE_FINAL_GRADE_MIN'?`Mọi điểm tổng kết học phần từ ${decimal(c.minimum)} trở lên, gồm học lại`:c.type==='GRADUATION_ELIGIBLE'?'Có điều kiện đủ điều kiện tốt nghiệp, áp dụng theo lựa chọn của đợt':'Có điều kiện loại CTĐT, áp dụng theo lựa chọn của đợt'}</li>)}</ul>
   {rule.conditions.length===0&&<p>Phiên này đã bỏ các điều kiện kiểm tra đầu vào; ngưỡng A/B/C bên dưới vẫn được giữ.</p>}
  </>}
  <div className={styles.tableScroll} role="region" aria-label="Ngưỡng học bổng A B C" tabIndex={0}><table><caption>Ngưỡng phân loại học bổng</caption><thead><tr><th scope="col">Mức</th><th scope="col">Điểm HB tối thiểu</th><th scope="col">ĐRL tối thiểu</th><th scope="col">Hệ số học phí</th></tr></thead><tbody>{(['A','B','C'] as const).map(name=><tr key={name}><th scope="row">{name}</th><td>{decimal(rule.levels[name].academicAverageMin)}</td><td>{rule.levels[name].conductScoreMin}</td><td>{decimal(rule.levels[name].tuitionMultiplier)}</td></tr>)}</tbody></table></div>
  {rule.formatVersion===2&&<p className={styles.hint}>Chọn mức cao nhất đáp ứng cả điểm HB và ĐRL. Lần xét mới tính tiền từ học phí phải nộp, làm tròn đến đồng ở kết quả cuối.{rule.calculation.tuitionBasis==='ACTUAL_PAID_TUITION'&&' Công thức lưu ở phiên quy tắc này dùng học phí đã nộp cho các lần xét cũ.'}</p>}
 </section>;
}
type Props={client:AuthClient;value:ConfigurationSelection;onChange:(value:ConfigurationSelection)=>void;onRule:(rule:RuleV2|null)=>void;onForbidden:()=>void;disabled?:boolean;refresh?:number;autoDefaults?:boolean};
export function RuleConfiguration({client,value,onChange,onRule,onForbidden,disabled=false,refresh=0,autoDefaults=false}:Props){
 const quickId=useId();
 const [page,setPage]=useState(0),[more,setMore]=useState(false);
 const pinned=useRef(value.ruleVersionId);pinned.current=value.ruleVersionId;
 const [items,setItems]=useState<RuleV2[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState(''),[reload,setReload]=useState(0),[choice,setChoice]=useState('');
 useEffect(()=>setPage(0),[client,reload,refresh]);
 const callbacks=useRef({onRule,onForbidden});callbacks.current={onRule,onForbidden};
 // Defaults are applied once to a blank editor, never over a saved or manually changed selection.
 const defaultPending=useRef(autoDefaults&&value.ruleVersionId===null&&value.applyGraduationEligibility===null&&value.programTypeFilter===null);
 useEffect(()=>{
  const abort=new AbortController();setLoading(true);setError('');if(!page)setItems([]);callbacks.current.onRule(null);
  void listRules(client,page,100,abort.signal).then(async result=>{
   const rows=[...result.items];
   if(!page&&pinned.current&&!rows.some(r=>r.id===pinned.current)){
    const saved=await readRule(client,pinned.current,abort.signal);
    if(saved.formatVersion===2)rows.push(saved);
   }
   // Version 1 is on the last page in descending version order.
   if(!page&&defaultPending.current&&result.totalElements>100&&!rows.some(r=>r.version===1)){
    const last=await listRules(client,Math.ceil(result.totalElements/100)-1,100,abort.signal);
    rows.push(...last.items.filter(r=>r.version===1));
   }
   if(abort.signal.aborted)return;
   setMore((page+1)*100<result.totalElements);
   setItems(previous=>Array.from(new Map([...(page?previous:[]),...rows].map(r=>[r.id,r])).values()).sort((a,b)=>b.version-a.version));
  })
   .catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setError(errorMessage(e));}})
   .finally(()=>{if(!abort.signal.aborted)setLoading(false);});
  return()=>abort.abort();
 },[client,reload,refresh,page]);
 const selected=items.find(r=>r.id===value.ruleVersionId)??null,decision=selected?.decisionNumber??choice;
 useEffect(()=>{
  if(loading||error||disabled||!defaultPending.current)return;
  defaultPending.current=false;
  if(value.ruleVersionId!==null||value.applyGraduationEligibility!==null||value.programTypeFilter!==null)return;
  const preferred=items.find(r=>r.decisionNumber==='1414/QĐ-ĐHBK'&&r.version===1);
  if(preferred)onChange({ruleVersionId:preferred.id,applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'});
 },[loading,error,disabled,items,value,onChange]);
 useEffect(()=>{callbacks.current.onRule(loading?null:selected);},[loading,selected]);
 const graduation=selected?.conditions.some(c=>c.type==='GRADUATION_ELIGIBLE')??false,program=selected?.conditions.some(c=>c.type==='PROGRAM_TYPE')??false;
 return <fieldset className={styles.configuration} disabled={disabled}>
  <legend>Cấu hình áp dụng</legend>
  <p>Chọn quy tắc áp dụng cho đợt xét.</p>
  {loading&&<p role="status">Đang tải phiên quy tắc…</p>}{error&&<Alert>{error}</Alert>}
  <div><Button icon="reload" variant="secondary" disabled={disabled||loading} onClick={()=>setReload(n=>n+1)}>Tải lại phiên quy tắc</Button>{more&&<Button variant="secondary" disabled={disabled||loading||!!error} onClick={()=>setPage(p=>p+1)}>Tải thêm phiên quy tắc</Button>}</div>
  {!loading&&!error&&items.length===0&&<p role="status">Chưa có phiên quy tắc hiện hành. Cần chuẩn bị phiên quy tắc trước khi tạo hoặc cấu hình lại đợt.</p>}
  <div className={styles.controls}>
   <label>Quyết định<select aria-label="Quyết định" disabled={loading||!items.length} value={decision} onChange={e=>{setChoice(e.target.value);onChange({...value,ruleVersionId:null});}}><option value="">Chọn quyết định</option>{[...new Set(items.map(r=>r.decisionNumber))].map(n=><option key={n} value={n}>{n}</option>)}</select></label>
   <label>Phiên quy tắc<select aria-label="Phiên quy tắc" disabled={loading||!decision} value={value.ruleVersionId??''} onChange={e=>onChange({...value,ruleVersionId:e.target.value||null})}><option value="">Chọn phiên quy tắc</option>{items.filter(r=>r.decisionNumber===decision).map(r=><option key={r.id} value={r.id}>Phiên {r.version} · {r.status==='used'?'Đã áp dụng':'Chưa áp dụng'}</option>)}</select></label>
   <label>Điều kiện tốt nghiệp<select id={quickId+'-graduation'} aria-label="Điều kiện tốt nghiệp" disabled={!selected||loading} value={value.applyGraduationEligibility===null?'':String(value.applyGraduationEligibility)} onChange={e=>onChange({...value,applyGraduationEligibility:e.target.value===''?null:e.target.value==='true'})}><option value="">Chọn cách áp dụng</option><option value="true" disabled={!graduation}>Áp dụng</option><option value="false">Không áp dụng</option></select></label>
   <label>Lọc loại CTĐT<select id={quickId+'-program'} aria-label="Lọc loại CTĐT" disabled={!selected||loading} value={value.programTypeFilter??''} onChange={e=>onChange({...value,programTypeFilter:e.target.value===''?null:e.target.value as ConfigurationSelection['programTypeFilter']})}><option value="">Chọn cách lọc</option><option value="CN" disabled={!program}>Cử nhân (CN)</option><option value="KS" disabled={!program}>Kỹ sư (KS)</option><option value="KHONG_LOC">Không lọc</option></select></label>
  </div>
  {!loading&&value.ruleVersionId&&!selected&&<p>Phiên đã chọn không còn trong danh mục. Hãy đối chiếu và chọn lại; hệ thống giữ các lựa chọn khác của bạn.</p>}
  <HocBongSuggestions focusTargetId={id=>quickId+'-'+id} label="Lựa chọn phù hợp với phiên quy tắc" disabled={disabled||loading||!selected} choices={[
   ...selected&&!graduation&&value.applyGraduationEligibility===null?[{id:'graduation',label:'Tốt nghiệp: Không áp dụng'}]:[],
   ...selected&&!program&&value.programTypeFilter===null?[{id:'program',label:'Loại CTĐT: Không lọc'}]:[]
  ]} onChoose={id=>{if(disabled||loading||!selected)return;if(id==='graduation'&&!graduation&&value.applyGraduationEligibility===null)onChange({...value,applyGraduationEligibility:false});if(id==='program'&&!program&&value.programTypeFilter===null)onChange({...value,programTypeFilter:'KHONG_LOC'});}}/>
  {selected&&<RuleSummary rule={selected}/>}
  {selected&&!graduation&&<p className={styles.hint}>Phiên này không có điều kiện tốt nghiệp; chỉ chọn Không áp dụng.</p>}
  {selected&&!program&&<p className={styles.hint}>Phiên này không có điều kiện loại CTĐT; chỉ chọn Không lọc.</p>}
  {selected&&(!graduation&&value.applyGraduationEligibility===true||!program&&value.programTypeFilter!==null&&value.programTypeFilter!=='KHONG_LOC')&&<p role="status">Lựa chọn hiện tại không phù hợp với phiên đã chọn. Hãy điều chỉnh hai lựa chọn trước khi lưu.</p>}
 </fieldset>;
}
export function AppliedConfiguration({client,round,onForbidden}:{client:AuthClient;round:Pick<RoundDetail,'ruleVersionId'|'inputRevision'|'applyGraduationEligibility'|'programTypeFilter'>;onForbidden:()=>void}){
 const [data,setData]=useState<RuleDetail|null>(null),[loading,setLoading]=useState(false),[error,setError]=useState(''),[reload,setReload]=useState(0);
 const callbacks=useRef(onForbidden);callbacks.current=onForbidden;
 useEffect(()=>{
  const abort=new AbortController();setData(null);setError('');setLoading(!!round.ruleVersionId);
  if(round.ruleVersionId)void readRule(client,round.ruleVersionId,abort.signal).then(r=>{if(!abort.signal.aborted)setData(r);}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current();setError(errorMessage(e));}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});
  return()=>abort.abort();
 },[client,round.ruleVersionId,reload]);
 return <section className={styles.configuration} aria-label="Cấu hình đã lưu"><h3>Cấu hình đã lưu</h3>
  {round.inputRevision===0&&<p>Đợt cũ chưa có đầy đủ lựa chọn áp dụng. Hệ thống không tự gán cấu hình mới.</p>}
  <dl className={styles.facts}><div><dt>Điều kiện tốt nghiệp</dt><dd>{round.applyGraduationEligibility===null?'Chưa chọn':round.applyGraduationEligibility?'Áp dụng':'Không áp dụng'}</dd></div><div><dt>Lọc loại CTĐT</dt><dd>{round.programTypeFilter===null?'Chưa chọn':round.programTypeFilter==='KHONG_LOC'?'Không lọc':round.programTypeFilter==='CN'?'Cử nhân (CN)':'Kỹ sư (KS)'}</dd></div></dl>
  {!round.ruleVersionId&&<p>Chưa chọn phiên quy tắc.</p>}{loading&&<p role="status">Đang đọc quy tắc đã lưu…</p>}
  {error&&<><Alert>{error}</Alert><Button icon="reload" variant="secondary" onClick={()=>setReload(n=>n+1)}>Tải lại quy tắc đã lưu</Button></>}{data&&<RuleSummary rule={data}/>}
 </section>;
}
