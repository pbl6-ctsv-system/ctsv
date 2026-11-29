import {useEffect,useRef} from 'react';import type {ReactNode} from 'react';
import {Button} from '../../../../shared/ui/Button';
import styles from './RoundArchive.module.css';
export type Item=Record<string,any>;
export function Modal({title,onClose,children}:{title:string;onClose:()=>void;children:ReactNode}){
 const ref=useRef<HTMLDialogElement>(null);useEffect(()=>{const d=ref.current;d?.showModal();return()=>d?.close();},[]);
 return <dialog ref={ref} className={styles.modal} aria-label={title} onCancel={onClose}><div className={styles.modalHeader}><h2>{title}</h2><Button variant="secondary" onClick={onClose}>Đóng</Button></div>{children}</dialog>;
}
export function Pager({page,total,size=10,onChange}:{page:number;total:number;size?:number;onChange:(page:number)=>void}){return <div className={styles.actions}><span>{total} mục · Trang {page+1}/{Math.max(1,Math.ceil(total/size))}</span><Button variant="secondary" disabled={page===0} onClick={()=>onChange(page-1)}>Trang trước</Button><Button variant="secondary" disabled={(page+1)*size>=total} onClick={()=>onChange(page+1)}>Trang sau</Button></div>;}
export function Empty({children='Chưa ghi nhận dữ liệu.'}:{children?:ReactNode}){return <p className={styles.empty}>{children}</p>;}
