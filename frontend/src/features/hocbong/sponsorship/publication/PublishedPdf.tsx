import {useMemo} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {ModalDialog} from '../../../../shared/ui/kit/ModalDialog';
import {PdfViewer} from '../../../../shared/ui/pdf';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {PUBLICATION_BASE,SELF_RESULTS,type Publication} from './api';
export function PublishedPdf({client,value,management=false,onClose}:{client:AuthClient;value:Publication;management?:boolean;onClose:()=>void}){
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{if(path!=='/api/ctsv/tep/'+value.file.id+'/noi-dung')throw Error('PDF không thuộc bản công bố đang xem.');const headers=new Headers(init?.headers);headers.set('Accept','application/pdf');return client.request((management?PUBLICATION_BASE+'/da-cong-bo':SELF_RESULTS)+'/'+value.id+'/noi-dung',{...init,headers});}}),[client,value,management]);
 return <ModalDialog title="Danh sách HB Tài trợ đã công bố" size="xl" onClose={onClose} footer={<Button variant="secondary" onClick={onClose}>Đóng</Button>}><p>{value.title} · {value.academicYear}</p><PdfViewer client={pdfClient} fileId={value.file.id} fileName={value.file.fileName} expectedSha256={value.file.sha256} title="Danh sách nhận HB Tài trợ đã ký"/></ModalDialog>;
}
