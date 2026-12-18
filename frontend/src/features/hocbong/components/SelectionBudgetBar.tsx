import {useLayoutEffect,useRef,useState,type ReactNode} from 'react';
import {exactDecimal} from '../api/data-presentation.mjs';
import styles from './SelectionBudgetBar.module.css';

/** Only presents server preview totals. It never calculates awards or decides whether saving is allowed. */
export function SelectionBudgetBar({count,total,remaining,groupLabel,overBudget=0,pending=false,pendingText,onShowFunds,action}:{count?:number;total?:string|null;remaining?:string|null;groupLabel?:string;overBudget?:number;pending?:boolean;pendingText?:string;onShowFunds:()=>void;action?:ReactNode}){
 const bar=useRef<HTMLElement>(null),[top,setTop]=useState(0);
 useLayoutEffect(()=>{const root=bar.current?.closest('[data-hb-viewport]'),header=root?.querySelector('[data-hb-round-header]');if(!header)return;const measure=()=>setTop(header.getBoundingClientRect().height+8),observer=new ResizeObserver(measure);observer.observe(header);measure();return()=>observer.disconnect();},[]);
 return <aside ref={bar} className={styles.bar} style={{top}} aria-label="Tổng hợp lựa chọn đang thao tác" aria-busy={pending}>
  <div className={styles.values} role="status">{pending?<span>{pendingText??'Đang tính lại tổng lựa chọn…'}</span>:<><span><strong>{count??0}</strong> sinh viên</span><span>Tổng tiền <strong>{exactDecimal(total===undefined?'0':total)} VND</strong></span>{remaining!==undefined?<span>Còn lại{groupLabel?' · '+groupLabel:''}: <strong>{exactDecimal(remaining)} VND</strong>{remaining?.startsWith('-')&&<em> · Vượt quỹ</em>}</span>:<span>{total===null?'Chưa xác định đủ số dư quỹ':overBudget>0?<em>{overBudget} nhóm vượt quỹ</em>:'Không có nhóm vượt quỹ'}</span>}</>}</div>
  <div className={styles.actions}><button type="button" onClick={onShowFunds}>Xem quỹ nhóm</button>{action}</div>
 </aside>;
}
