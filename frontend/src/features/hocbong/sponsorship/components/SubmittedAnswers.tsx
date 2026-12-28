import type {FormField} from '../../forms/types';
import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import type {Evidence,Link} from '../student/types';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {Icon} from '../../../../shared/ui/Icon';
import styles from './SponsoredProfile.module.css';
import {EvidencePdfPreview} from './EvidencePdfPreview';

function answer(field:FormField,value:unknown):string{
 if(value===null||value===undefined||value===''||Array.isArray(value)&&!value.length)return 'Chưa cung cấp';
 if(field.type==='CHECKBOX')return value===true?'Có':'Không';
 const label=(item:unknown)=>field.options.find(o=>o.value===item)?.label??String(item);
 if(Array.isArray(value))return value.map(label).join(', ');
 if(field.type==='SELECT')return label(value);
 if(field.type==='DATE'&&typeof value==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(value))return value.split('-').reverse().join('/');
 return typeof value==='string'||typeof value==='number'?String(value):'Chưa cung cấp';
}

/** Read submitted values as a document; editing continues to use the existing FormRenderer. */
export function SubmittedAnswers({client,management=false,fields,values,files,onDownload,downloadLabel='Tải minh chứng hiện tại',disabled=false}:{client:AuthClient;management?:boolean;fields:FormField[];values:Record<string,unknown>;files:Link[];onDownload:(file:Evidence)=>void;downloadLabel?:string;disabled?:boolean}){
 const [preview,setPreview]=useState<Evidence|null>(null),trigger=useRef<HTMLElement|null>(null);
 useEffect(()=>client.onSessionEnded(()=>setPreview(null)),[client]);
 function closePreview(){setPreview(null);requestAnimationFrame(()=>{if(trigger.current?.isConnected)trigger.current.focus({preventScroll:true});});}
 const documents=(links:Link[])=>links.length?<ul className={styles.documents}>{links.map(({file})=><li key={file.id}><Icon name="file" size={20}/><div><strong>{file.fileName}</strong><span>PDF · {Math.max(1,Math.ceil(Number(file.size)/1024)).toLocaleString('vi-VN')} KB</span></div><nav className={styles.documentActions} aria-label={'Thao tác minh chứng '+file.fileName}><Button icon="fileText" iconOnly variant="secondary" aria-label={'Xem PDF '+file.fileName} disabled={disabled} onClick={event=>{trigger.current=event.currentTarget;setPreview(file);}}>Xem PDF</Button><Button icon="download" iconOnly variant="secondary" aria-label={downloadLabel} hint={downloadLabel+' — '+file.fileName} disabled={disabled} onClick={()=>onDownload(file)}>{downloadLabel}</Button></nav></li>)}</ul>:<p className={styles.missing}>Chưa có minh chứng đính kèm.</p>;
 const byField=new Map<string,Link[]>(),remaining:Link[]=[];
 for(const field of fields)byField.set(field.code,[]);
 for(const link of files)(byField.get(link.fieldCode)??remaining).push(link);
 return <section aria-label="Câu trả lời đã nộp" className={styles.answers}>
  <dl className={styles.answerGrid}>{fields.map(field=><div key={field.code} className={field.type==='FILE'||field.type==='TEXTAREA'?styles.full:undefined}><dt>{field.label}</dt><dd>{field.type==='FILE'?documents(byField.get(field.code)??[]):<span className={styles.value}>{answer(field,values[field.code])}</span>}</dd></div>)}</dl>
  {!!remaining.length&&<div><h4>Minh chứng đính kèm khác</h4>{documents(remaining)}</div>}
  {preview&&files.some(l=>l.file.id===preview.id)&&<EvidencePdfPreview client={client} management={management} file={preview} returnFocus={trigger.current} onClose={closePreview}/>}
 </section>;
}
