import {useId,type ReactNode} from 'react';
import type {FormField,FormIssue} from './types';
import styles from './Forms.module.css';

/** Presentation-only renderer. Submission consumers still authorize and validate exact form/files at backend. */
export function FormRenderer({fields,values,files,onChange,onFiles,issues=[],disabled=false,fileActions}:{
 fields:FormField[];values:Record<string,unknown>;files:Record<string,File[]>;
 onChange:(code:string,value:unknown)=>void;onFiles:(code:string,value:File[])=>void;issues?:FormIssue[];disabled?:boolean;fileActions?:(field:FormField)=>ReactNode;
}){
 const prefix=useId();
 return <div className={styles.renderer}>{fields.map((field,index)=>{
  const id=`${prefix}-${index}`,messages=issues.filter(i=>i.field===field.code),value=Object.hasOwn(values,field.code)?values[field.code]:undefined;
  const common={id,disabled,'aria-required':field.required,'aria-invalid':messages.length>0,'aria-describedby':`${id}-help ${id}-errors`};
  let control;
  if(field.type==='MULTISELECT')control=<fieldset disabled={disabled} className={styles.choices}><legend>{field.label}{field.required?' *':''}</legend>{field.options.map(option=><label key={option.value}><input type="checkbox" checked={Array.isArray(value)&&value.includes(option.value)} onChange={e=>onChange(field.code,e.target.checked?[...(Array.isArray(value)?value:[]),option.value]:(Array.isArray(value)?value:[]).filter(v=>v!==option.value))}/>{option.label}</label>)}</fieldset>;
  else if(field.type==='CHECKBOX')control=<label className={styles.check}><input {...common} type="checkbox" checked={value===true} onChange={e=>onChange(field.code,e.target.checked)}/>{field.label}{field.required?' *':''}</label>;
  else if(field.type==='FILE')control=<><input {...common} data-hb-file-input type="file" accept="application/pdf" multiple={Number(field.rules.maxFiles??1)>1} onChange={e=>onFiles(field.code,Array.from(e.target.files??[]))}/><small>PDF, tối đa 10 MB/tệp; tối đa {field.rules.maxFiles??1} tệp.</small>{!!files[field.code]?.length&&<ul>{files[field.code].map((file,i)=><li key={i}>{file.name}</li>)}</ul>}{fileActions?.(field)}</>;
  else if(field.type==='TEXTAREA')control=<textarea {...common} rows={4} maxLength={Number(field.rules.maxLength)} value={typeof value==='string'?value:''} onChange={e=>onChange(field.code,e.target.value)}/>;
  else if(field.type==='SELECT')control=<select {...common} value={typeof value==='string'?value:''} onChange={e=>onChange(field.code,e.target.value)}><option value="">Chọn một giá trị</option>{field.options.map(option=><option key={option.value} value={option.value}>{option.label}</option>)}</select>;
  else if(['TEXT','NUMBER','DATE','URL'].includes(field.type))control=<input {...common} type={field.type==='DATE'?'date':field.type==='URL'?'url':'text'} inputMode={field.type==='NUMBER'?'decimal':undefined} value={typeof value==='string'?value:''} maxLength={field.type==='TEXT'?Number(field.rules.maxLength):field.type==='URL'?2048:undefined} min={field.type==='DATE'?String(field.rules.minDate??''):undefined} max={field.type==='DATE'?String(field.rules.maxDate??''):undefined} onChange={e=>onChange(field.code,e.target.value)}/>;
  else return <p role="alert" key={id}>Loại trường chưa được hỗ trợ. Không thể sử dụng biểu mẫu này.</p>;
  return <div key={field.code} className={styles.answer}>
   {!['CHECKBOX','MULTISELECT'].includes(field.type)&&<label htmlFor={id}>{field.label}{field.required?' *':''}</label>}{control}
   <small id={`${id}-help`}>{field.help}</small><div id={`${id}-errors`}>{messages.map((issue,i)=><p className={styles.error} key={i}>{issue.message}</p>)}</div>
  </div>;
 })}</div>;
}
