import type {FormField} from '../../forms/types';
import type {Evidence,Link} from '../student/types';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {Icon} from '../../../../shared/ui/Icon';
import styles from './SponsoredProfile.module.css';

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
export function SubmittedAnswers({fields,values,files,onDownload,downloadLabel='Tải minh chứng hiện tại',disabled=false}:{fields:FormField[];values:Record<string,unknown>;files:Link[];onDownload:(file:Evidence)=>void;downloadLabel?:string;disabled?:boolean}){
 const documents=(links:Link[])=>links.length?<ul className={styles.documents}>{links.map(({file})=><li key={file.id}><Icon name="file" size={20}/><div><strong>{file.fileName}</strong><span>PDF · {Math.max(1,Math.ceil(Number(file.size)/1024)).toLocaleString('vi-VN')} KB</span></div><Button icon="download" variant="secondary" disabled={disabled} onClick={()=>onDownload(file)}>{downloadLabel}</Button></li>)}</ul>:<p className={styles.missing}>Chưa có minh chứng đính kèm.</p>;
 const remaining=files.filter(l=>!fields.some(f=>f.code===l.fieldCode));
 return <section aria-label="Câu trả lời đã nộp" className={styles.answers}>
  <dl className={styles.answerGrid}>{fields.map(field=><div key={field.code} className={field.type==='FILE'||field.type==='TEXTAREA'?styles.full:undefined}><dt>{field.label}</dt><dd>{field.type==='FILE'?documents(files.filter(l=>l.fieldCode===field.code)):<span className={styles.value}>{answer(field,values[field.code])}</span>}</dd></div>)}</dl>
  {!!remaining.length&&<div><h4>Minh chứng đính kèm khác</h4>{documents(remaining)}</div>}
 </section>;
}
