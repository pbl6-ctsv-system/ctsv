import {useEffect,useId,useRef} from 'react';
import type {ReactNode} from 'react';
import {PdfViewer} from '../pdf';
import type {PdfViewerProps} from '../pdf';
import styles from './SigningUi.module.css';

/** Presentation only: each module owns authorization, consent context and commands. */
export function PdfSigningWorkspace({pdf,notice,sidebar}:{pdf:PdfViewerProps;notice?:ReactNode;sidebar:ReactNode}){
 return <section className={styles.workspace} aria-label="Tài liệu và ký số">
  <div className={styles.document}>{notice}<PdfViewer {...pdf}/></div>
  <aside className={styles.sidebar} aria-label="Thông tin ký số">{sidebar}</aside>
 </section>;
}

export function SigningPanel({title,children}:{title:string;children:ReactNode}){
 return <section className={styles.panel}><h2>{title}</h2>{children}</section>;
}

export type SigningProgressStep={id:string;order:number;label:string;signer?:string;description:string;state:'completed'|'current'|'waiting'};
export function SigningProgress({steps}:{steps:SigningProgressStep[]}){
 return <ol className={styles.steps} aria-label="Các bước ký">{steps.map(s=><li key={s.id} className={styles[s.state]} aria-current={s.state==='current'?'step':undefined}>
  <b aria-hidden="true">{s.order}</b><div><strong>{s.label}</strong>{s.signer&&<span>{s.signer}</span>}<small>{s.description}</small></div>
 </li>)}</ol>;
}

export function SigningDialog({title,busy,onClose,children,className}:{title:string;busy:boolean;onClose:()=>void;children:ReactNode;className?:string}){
 const ref=useRef<HTMLDialogElement>(null),id=useId();
 useEffect(()=>{const d=ref.current;d?.showModal();return()=>d?.close();},[]);
 return <dialog ref={ref} className={className??styles.dialog} aria-labelledby={id} aria-busy={busy}
  onCancel={e=>{e.preventDefault();if(!busy)onClose();}}><h2 id={id}>{title}</h2>{children}</dialog>;
}

export function SigningConfirmation({title='Xác nhận ký số',busy,disabled=false,onClose,onConfirm,children,acknowledgment,error,confirmLabel='Xác nhận ký'}:{
 title?:string;busy:boolean;disabled?:boolean;onClose:()=>void;onConfirm:()=>void;children:ReactNode;
 acknowledgment?:{label:string;checked:boolean;onChange:(checked:boolean)=>void};error?:string;confirmLabel?:string;
}){
 return <SigningDialog title={title} busy={busy} onClose={onClose}>
  <div className={styles.confirmation}>{children}
   {acknowledgment&&<label className={styles.check}><input type="checkbox" checked={acknowledgment.checked} disabled={busy||disabled} onChange={e=>acknowledgment.onChange(e.target.checked)}/>{acknowledgment.label}</label>}
   {error&&<p className={styles.error} role="alert">{error}</p>}
   <div className={styles.actions}><button type="button" className={styles.button} disabled={busy} onClick={onClose}>Kiểm tra lại</button>
    <button type="button" className={`${styles.button} ${styles.primary}`} disabled={busy||disabled||!!acknowledgment&&!acknowledgment.checked} onClick={onConfirm}>{busy?'Đang ghi nhận…':confirmLabel}</button></div>
  </div>
 </SigningDialog>;
}
