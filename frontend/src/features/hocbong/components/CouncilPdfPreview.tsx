import {useEffect,useMemo,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {PdfViewer} from '../../../shared/ui/pdf';
import type {HbPdfVersion} from '../api/council-documents';
import {HocBongDialog} from './HocBongDialog';
import styles from './CouncilPdfPreview.module.css';

/** Keep the parent dialog mounted while this preview is open. */
export function useCouncilPdfPreview(){
 const [version,setVersion]=useState<HbPdfVersion|null>(null);
 const origin=useRef<{trigger:HTMLElement;region:HTMLElement|null;top:number}|null>(null),alive=useRef(false);
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;};},[]);
 function open(value:HbPdfVersion,trigger:HTMLElement){
  const region=trigger.closest<HTMLElement>('[role="region"]');
  origin.current={trigger,region,top:region?.scrollTop??0};setVersion(value);
 }
 function close(){
  setVersion(null);requestAnimationFrame(()=>{
   const previous=origin.current;if(!alive.current||!previous||!previous.trigger.closest('dialog')?.open)return;
   previous.trigger.focus({preventScroll:true});if(previous.region)previous.region.scrollTop=previous.top;
  });
 }
 return{version,open,close,clear:()=>setVersion(null),returnFocus:origin.current?.trigger};
}

export function CouncilPdfPreview({client,version,onClose,returnFocus}:{client:AuthClient;version:HbPdfVersion;onClose:()=>void;returnFocus?:HTMLElement|null}){
 const file=version.file;
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{
  if(path!=='/api/ctsv/tep/'+file.id+'/noi-dung')throw Error('Đường dẫn PDF không hợp lệ.');
  const headers=new Headers(init?.headers);headers.set('Accept','application/pdf');
  return client.request('/api/ctsv/hoc-bong/tep/'+file.id+'/noi-dung',{...init,headers});
 }}),[client,file.id]);
 return <HocBongDialog size="wide" fillHeight title={'Biên bản Hội đồng · Phiên PDF '+version.number} onClose={onClose} returnFocus={returnFocus}>
  <p className={styles.fileName}>{file.fileName}</p>
  <div className={styles.preview}><PdfViewer fillContainer client={pdfClient} fileId={file.id} title="Biên bản Hội đồng" fileName={file.fileName} expectedSha256={file.sha256} compact/></div>
 </HocBongDialog>;
}
