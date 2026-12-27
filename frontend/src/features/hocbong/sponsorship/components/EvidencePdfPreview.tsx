import {useMemo} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {PdfViewer} from '../../../../shared/ui/pdf';
import {HocBongDialog} from '../../components/HocBongDialog';
import type {Evidence} from '../student/types';
import {base} from '../supplements/api';
import styles from '../../components/CouncilPdfPreview.module.css';

export function EvidencePdfPreview({client,file,management,onClose,returnFocus}:{client:AuthClient;file:Evidence;management:boolean;onClose:()=>void;returnFocus:HTMLElement|null}){
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{
  if(path!=='/api/ctsv/tep/'+file.id+'/noi-dung')throw Error('PDF không thuộc minh chứng đang xem.');
  const headers=new Headers(init?.headers);headers.set('Accept','application/pdf');
  return client.request(base(management)+(management?'/ho-so/tep/':'/tep/')+file.id+'/noi-dung',{...init,headers:Object.fromEntries(headers.entries())});
 }}),[client,file.id,management]);
 return <HocBongDialog title="Xem PDF minh chứng" size="wide" fillHeight onClose={onClose} returnFocus={returnFocus}>
  <p className={styles.fileName}>{file.fileName}</p><div className={styles.preview}><PdfViewer fillContainer compact client={pdfClient} fileId={file.id} title="Minh chứng hồ sơ" fileName={file.fileName} expectedSha256={file.sha256}/></div>
 </HocBongDialog>;
}
