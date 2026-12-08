import {useEffect,useRef} from 'react';
import {Button} from '../../../shared/ui/Button';
import {pageWindow} from './page-window.mjs';
import styles from './HocBongPagination.module.css';
export function HocBongPagination({page,total,size=20,busy=false,label,onChange}:{page:number;total:number;size?:number;busy?:boolean;label:string;onChange:(page:number)=>void}){
 const nav=useRef<HTMLElement>(null),fromPager=useRef(false),view=pageWindow(page,total,size);
 function choose(next:number){fromPager.current=true;onChange(next);}
 useEffect(()=>{if(busy||!fromPager.current)return;fromPager.current=false;const active=document.activeElement;if(active===document.body||nav.current?.contains(active))nav.current?.querySelector<HTMLButtonElement>('[aria-current="page"]')?.focus();},[page,busy]);
 return <nav ref={nav} className={styles.pagination} aria-label={label} aria-busy={busy}>
  <span className={styles.count}>{page>view.lastPage?'Trang đang chọn không còn dữ liệu. Hãy chọn lại trang.':`Trang ${page+1} / ${view.lastPage+1}`}</span>
  <div className={styles.pages}>
   {page>0&&<Button variant="secondary" className={styles.edge} disabled={busy} onClick={()=>choose(0)}>« Trang đầu</Button>}
   {view.hasBefore&&<span className={styles.ellipsis} aria-label="Các trang trước">…</span>}
   {view.pages.map(number=><Button key={number} variant="secondary" aria-label={'Trang '+number} aria-current={number===page+1?'page':undefined} disabled={busy} onClick={()=>choose(number-1)}>{number}</Button>)}
   {view.hasAfter&&<span className={styles.ellipsis} aria-label="Các trang sau">…</span>}
   {page<view.lastPage&&<Button variant="secondary" className={styles.edge} disabled={busy||view.limited} title={view.limited?'Trang cuối vượt giới hạn truy vấn. Hãy thu hẹp bộ lọc.':undefined} onClick={()=>choose(view.lastPage)}>Trang cuối »</Button>}
  </div>
  {view.limited&&<span className={styles.limit}>Danh sách vượt giới hạn 5.001 trang. Hãy thu hẹp bộ lọc để xem trang cuối.</span>}
 </nav>;
}
