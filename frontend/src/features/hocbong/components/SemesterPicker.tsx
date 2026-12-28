import {useEffect,useId,useLayoutEffect,useRef,useState,type KeyboardEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {HocBongButton as Button} from './HocBongButton';
import {listSemesters} from '../api/grouped-rounds';
import type {Semester,Page} from '../types/grouped-round';
import styles from './CreateRoundForm.module.css';
import combo from './SourceSemesterPicker.module.css';
import {semesterLabel} from './semester-label.mjs';

const reasons:Record<string,string>={
 SOURCE_NOT_PRESENT:'Học kỳ không còn hiện diện ở nguồn Đào tạo.',
 SUMMER_MERGED_INTO_SEMESTER_2:'Học kỳ hè không tạo đợt riêng; chọn học kỳ 2.',
 SOURCE_DATES_UNVERIFIED:'Thông tin học kỳ nguồn chưa hợp lệ.',
 SEMESTER_MAPPING_REQUIRED:'Chưa xác định được năm học hoặc học kỳ học bổng.',
 SEMESTER_MAPPING_CONFLICT:'Thông tin học kỳ đang có mâu thuẫn ánh xạ.',
};
export const sourceReason=(source:Semester)=>reasons[source.unavailableReason??'']??'Học kỳ này chưa đủ điều kiện để tạo đợt.';
type Props={client:AuthClient;value:Semester|null;onChange:(source:Semester|null)=>void;
 disabled:boolean;refresh:number;error?:string;compact?:boolean;floatingOptions?:boolean;onBusy:(busy:boolean)=>void;onForbidden:()=>void};
type State={key:string;data:Page<Semester>|null;error:string};

export function SemesterPicker({client,value,onChange,disabled,refresh,error,compact=false,floatingOptions=false,onBusy,onForbidden}:Props){
 const [input,setInput]=useState(''),[open,setOpen]=useState(false),[page,setPage]=useState(0),[revision,setRevision]=useState(0);
 const [activeId,setActiveId]=useState<string|null>(null);
 const inputRef=useRef<HTMLInputElement>(null),listRef=useRef<HTMLDivElement>(null),popupRef=useRef<HTMLDivElement>(null);
 useLayoutEffect(()=>{
  const popup=popupRef.current,input=inputRef.current;if(!floatingOptions||!open||disabled||!popup||!input)return;
  function place(){
   if(!input||!popup)return;const rect=input.getBoundingClientRect(),edge=12,gap=6,below=Math.max(0,innerHeight-rect.bottom-gap-edge),above=Math.max(0,rect.top-gap-edge);
   popup.style.width=Math.min(rect.width,innerWidth-edge*2)+'px';popup.style.maxHeight=Math.max(0,Math.min(360,Math.max(below,above)))+'px';
   const height=popup.getBoundingClientRect().height,down=below>=height||below>=above;
   popup.style.left=Math.max(edge,Math.min(rect.left,innerWidth-popup.getBoundingClientRect().width-edge))+'px';popup.style.top=Math.max(edge,Math.min(down?rect.bottom+gap:rect.top-height-gap,innerHeight-height-edge))+'px';
  }
  popup.showPopover?.();place();const observer=new ResizeObserver(place);observer.observe(popup);observer.observe(input);
  window.addEventListener('resize',place);window.addEventListener('scroll',place,true);
  return()=>{observer.disconnect();window.removeEventListener('resize',place);window.removeEventListener('scroll',place,true);if(popup.matches(':popover-open'))popup.hidePopover();};
 },[floatingOptions,open,disabled]);
 const id=useId(),listId=id+'-options',hintId=id+'-hint',errorId=id+'-error';
 const [state,setState]=useState<State|null>(null);
 const [composing,setComposing]=useState(false);
 const typed=useRef(false);
 const query=input.trim();
 const key=JSON.stringify([query,page,revision,refresh]);
 const current=state?.key===key?state:null;
 const selectedId=value?.id;
 useEffect(()=>{
  if(!open||disabled||composing)return;
  const abort=new AbortController();
  onBusy(true);setState(null);
  const timer=window.setTimeout(()=>{void listSemesters(client,{q:query,page,size:20},abort.signal).then(data=>{
   if(abort.signal.aborted)return;
   setState({key,data,error:''});
  }).catch(error=>{
   if(abort.signal.aborted)return;
   if(error instanceof ApiError&&error.status===403)onForbidden();
   setState({key,data:null,error:error instanceof DOMException&&error.name==='TimeoutError'?'Tải học kỳ quá lâu. Vui lòng thử lại.':errorMessage(error)});
  }).finally(()=>{if(!abort.signal.aborted)onBusy(false);});},typed.current&&query?300:0);
  return()=>{window.clearTimeout(timer);abort.abort();onBusy(false);};
 },[client,query,page,revision,refresh,key,onBusy,onForbidden,open,disabled,composing]);
 const data=current?.data;
 const pages=data?Math.max(1,Math.ceil(data.totalElements/data.size)):1;
 const active=data?.items.find(item=>item.id===activeId&&item.selectable);
 const optionId=(sourceId:string)=>listId+'-'+sourceId;
 useEffect(()=>{
  if(!open&&document.activeElement===inputRef.current)inputRef.current?.select();
 },[open,selectedId]);
 useEffect(()=>{
  if(open&&activeId)listRef.current?.querySelector('[data-active="true"]')?.scrollIntoView({block:'nearest'});
 },[open,activeId]);
 function show(){if(!open){typed.current=false;setComposing(false);setInput('');setPage(0);setActiveId(null);setOpen(true);}}
 function select(item:Semester){
  if(disabled||!item.selectable)return;
  inputRef.current?.focus();setOpen(false);setInput('');setActiveId(null);onChange(item);
 }
 function navigate(event:KeyboardEvent<HTMLInputElement>){
  if(event.nativeEvent.isComposing)return;
  if(event.key==='Escape'){if(open){event.preventDefault();event.stopPropagation();setOpen(false);setActiveId(null);}return;}
  if(event.key==='Enter'){event.preventDefault();if(open&&active)select(active);return;}
  if(event.key!=='ArrowDown'&&event.key!=='ArrowUp')return;
  event.preventDefault();if(!open){show();return;}
  const items=data?.items.filter(item=>item.selectable)??[];
  if(!items.length)return;
  const index=items.findIndex(item=>item.id===activeId);
  const next=index<0?(event.key==='ArrowDown'?0:items.length-1):(index+(event.key==='ArrowDown'?1:-1)+items.length)%items.length;
  setActiveId(items[next].id);
 }
 return <fieldset className={`${styles.picker} ${compact?styles.compactPicker:''}`} disabled={disabled} aria-label={compact?'Học kỳ xét':undefined} aria-describedby={error?errorId:undefined}>
  {!compact&&<><legend>Học kỳ xét</legend></>}
  <div className={`${combo.combobox} ${floatingOptions?combo.floatingOptions:''}`} onBlur={event=>{if(!event.currentTarget.contains(event.relatedTarget)){setOpen(false);setActiveId(null);}}}>
   <label htmlFor={id}>Tìm học kỳ</label>
   <div className={combo.control}>
   <input data-hb-search ref={inputRef} id={id} role="combobox" aria-autocomplete="list" aria-expanded={open&&!disabled} aria-controls={open&&!disabled?listId:undefined}
    aria-activedescendant={open&&active?optionId(active.id):undefined} aria-describedby={hintId} aria-invalid={!!error}
    autoComplete="off" value={open?input:value?semesterLabel(value):''} maxLength={256} placeholder="Nhập tên học kỳ"
    onFocus={show} onClick={show} onCompositionStart={()=>setComposing(true)} onCompositionEnd={()=>setComposing(false)} onChange={event=>{typed.current=true;setInput(event.target.value);setPage(0);setActiveId(null);setOpen(true);}} onKeyDown={e=>{if(!e.nativeEvent.isComposing&&!composing)navigate(e);}}/>
   {open&&!disabled&&<div ref={popupRef} popover={floatingOptions?'manual':undefined} className={combo.dropdown}>
    {!current&&<p role="status" className={combo.message}>Đang tìm học kỳ…</p>}
    {current?.error&&<div className={combo.message}><Alert>{current.error}</Alert><Button icon="reload" variant="secondary" onClick={()=>{inputRef.current?.focus();setActiveId(null);setRevision(value=>value+1);}}>Thử lại tìm học kỳ</Button></div>}
    {data&&<p role="status" className={combo.message}>{data.totalElements===0?'Không có học kỳ phù hợp.':`${data.totalElements} học kỳ phù hợp`}</p>}
    <div ref={listRef} id={listId} role="listbox" aria-label="Học kỳ phù hợp" aria-busy={!current} className={combo.options}>
     {data?.items.map(item=><div id={optionId(item.id)} key={item.id} role="option"
      aria-selected={selectedId===item.id} aria-disabled={!item.selectable} data-active={active?.id===item.id}
      className={combo.option} onMouseDown={event=>event.preventDefault()} onClick={()=>select(item)}>
      <span className={combo.optionName}>{semesterLabel(item)}</span>
      <span className={styles.hint}>{item.selectable?`${item.academicYear} · Học kỳ ${item.semesterOrder}`:sourceReason(item)}</span>
     </div>)}
    </div>
    {data&&pages>1&&<div className={combo.paging}>
     <span>Trang {data.page+1}/{pages}</span>
     <div className={combo.pagingActions}>
      <Button icon="previous" variant="secondary" aria-label="Trang học kỳ trước" title="Trang học kỳ trước" disabled={data.page===0} onClick={()=>{inputRef.current?.focus();setActiveId(null);typed.current=false;setPage(value=>value-1);}}/>
      <Button icon="next" variant="secondary" aria-label="Trang học kỳ sau" title="Trang học kỳ sau" disabled={data.page+1>=pages||(data.page+1)*data.size>100000} onClick={()=>{inputRef.current?.focus();setActiveId(null);typed.current=false;setPage(value=>value+1);}}/>
     </div>
    </div>}
   </div>}
   </div>
   <p id={hintId} className={`${styles.hint} ${compact?styles.visuallyHidden:''}`}>Gõ tên rồi chọn học kỳ trong danh sách.</p>
   </div>
  <p className={compact?styles.visuallyHidden:styles.selected} aria-live="polite">{value?`Học kỳ đã chọn: ${semesterLabel(value)}`:'Chưa chọn học kỳ.'}</p>
  {error&&<p id={errorId} className={styles.fieldError}>{error}</p>}
 </fieldset>;
}
