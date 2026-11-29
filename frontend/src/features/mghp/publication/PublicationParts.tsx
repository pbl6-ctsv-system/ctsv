import {useEffect,useId,useRef} from 'react';import type {ReactNode} from 'react';
import {dateTime} from '../presentation.mjs';import {shortDate,rateLabel} from './model.mjs';
import type {Page,PublishedResult} from './types';import styles from './Publication.module.css';
export function Dialog({title,children,onClose,wide=false,busy=false}:{title:string;children:ReactNode;onClose:()=>void;wide?:boolean;busy?:boolean}){
 const ref=useRef<HTMLDialogElement>(null),id=useId();useEffect(()=>{ref.current?.showModal();return()=>ref.current?.close();},[]);
 return <dialog ref={ref} className={styles.dialog+(wide?' '+styles.wide:'')} aria-labelledby={id} onCancel={e=>{e.preventDefault();if(!busy)onClose();}}><div className={styles.dialogHead}><h2 id={id}>{title}</h2><button className={styles.outline} aria-label="Đóng hộp thoại" disabled={busy} onClick={onClose}>Đóng</button></div>{children}</dialog>;
}
export function Pager({data,onPage,busy}:{data:Page<unknown>;onPage:(page:number)=>void;busy:boolean}){
 return data.totalElements>data.size?<nav className={styles.pager} aria-label="Phân trang"><button className={styles.outline} disabled={busy||data.page===0} onClick={()=>onPage(data.page-1)}>Trang trước</button><span>Trang {data.page+1} · {data.totalElements} mục</span><button className={styles.outline} disabled={busy||!data.hasMore} onClick={()=>onPage(data.page+1)}>Trang sau</button></nav>:null;
}
export function ResultFacts({result:r}:{result:PublishedResult}){
 return <><div className={styles.row}><div><h3>{r.policyCode} · {r.policyName}</h3><p>{r.semesterName??r.semesterCode}{r.year?' · '+r.year:''}</p></div><span className={styles.rate}>{rateLabel(r.rate)}</span></div><div className={styles.range}><strong>Thời gian được hưởng</strong>{r.periods.map((p,i)=><p key={i}>{shortDate(p.from)} – {shortDate(p.to)}</p>)}</div><dl className={styles.facts}><div><dt>Số quyết định</dt><dd>{r.decisionNumber??r.decisionCode}</dd></div><div><dt>Ngày quyết định</dt><dd>{shortDate(r.decisionDate)}</dd></div><div><dt>Công bố lúc</dt><dd>{dateTime(r.publishedAt)}</dd></div><div><dt>Phiên bản kết quả</dt><dd>{r.revision} · {r.current?'Hiện hành':'Lịch sử'}</dd></div></dl>{r.publicNote&&<div className={styles.note}><h3>Thông tin công khai</h3><p>{r.publicNote}</p></div>}</>;
}
