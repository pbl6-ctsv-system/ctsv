import {useEffect,useRef,useState} from 'react';
import {Icon} from '../../shared/ui/Icon';
import {searchNavigation} from './role-ui.mjs';
import styles from './WorkspaceTools.module.css';
type Entry={id:string;label:string;path:string;section:string;group:string};
export function FunctionSearch({entries,onNavigate}:{entries:Entry[];onNavigate:(path:string)=>void}){
 const [open,setOpen]=useState(false),[q,setQ]=useState('');const dialog=useRef<HTMLDialogElement>(null),input=useRef<HTMLInputElement>(null);
 useEffect(()=>{const key=(e:KeyboardEvent)=>{const target=e.target as HTMLElement;if(e.key==='/'&&!e.altKey&&!e.ctrlKey&&!e.metaKey&&!target.closest('input,textarea,select,[contenteditable=true]')&&!document.querySelector('dialog[open]')){e.preventDefault();setOpen(true);}};document.addEventListener('keydown',key);return()=>document.removeEventListener('keydown',key);},[]);
 useEffect(()=>{if(open){setQ('');dialog.current?.showModal();input.current?.focus();}else dialog.current?.close();},[open]);
 const rows=searchNavigation(entries,q);
 return <><button className={styles.searchTrigger} aria-label="Tìm chức năng" onClick={()=>setOpen(true)}><Icon name="search"/><span>Tìm chức năng</span><kbd aria-hidden="true">/</kbd></button><dialog ref={dialog} className={styles.searchDialog} aria-labelledby="function-search-title" onCancel={()=>setOpen(false)}><div className={styles.dialogHead}><h2 id="function-search-title">Tìm chức năng</h2><button className={styles.iconButton} aria-label="Đóng tìm kiếm" onClick={()=>setOpen(false)}><Icon name="close"/></button></div><label className={styles.searchField}><Icon name="search"/><input ref={input} value={q} onChange={e=>setQ(e.target.value)} aria-label="Tên chức năng" placeholder="Nhập tên chức năng, có hoặc không dấu…"/></label><div className={styles.searchResults}>{rows.map((entry:Entry)=><button className={styles.searchResult} key={entry.id} onClick={()=>{setOpen(false);onNavigate(entry.path);}}><Icon name="file"/><span><strong>{entry.label}</strong><small>{entry.section}{entry.group?' · '+entry.group:''}</small></span><Icon name="arrow"/></button>)}{!rows.length&&<p className={styles.empty}>Không có chức năng phù hợp với quyền hiện tại.</p>}</div><p className={styles.searchHint}>Esc để đóng · Chỉ hiển thị chức năng bạn được sử dụng.</p></dialog></>;
}
