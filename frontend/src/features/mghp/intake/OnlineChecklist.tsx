import {useEffect,useState} from 'react';
import {dateTime} from '../presentation.mjs';
import {checklistSourceKey} from './checklist-model.mjs';
import css from './OnlineChecklist.module.css';

export type OnlineChecklistView={applicationId:string;submissionId:string;policyVersionId:string;policyCode:string;definitionVersion:string;items:{key:string;label:string;notes:string[]}[];checkedKeys:string[];snapshotId:string|null;status:'draft'|'approved';actorUserId:string|null;recordedAt:string|null;complete:boolean};
export function OnlineChecklist({value,editable,busy,onSave,onDirtyChange}:{value:OnlineChecklistView;editable:boolean;busy:boolean;onSave:(keys:string[])=>Promise<boolean>;onDirtyChange:(dirty:boolean)=>void}){
 const [keys,setKeys]=useState(value.checkedKeys),[failed,setFailed]=useState(false);const sourceKey=checklistSourceKey(value);
 useEffect(()=>{setKeys(value.checkedKeys);setFailed(false);onDirtyChange(false);},[sourceKey,value.snapshotId,onDirtyChange]);
 async function save(next:string[]){setKeys(next);setFailed(false);onDirtyChange(true);const ok=await onSave(next);setFailed(!ok);if(ok)onDirtyChange(false);}
 return <section className={css.section} aria-labelledby={'online-checklist-'+value.applicationId}>
  <div className={css.heading}><div><h3 id={'online-checklist-'+value.applicationId}>Điều kiện duyệt hồ sơ · {value.policyCode}</h3><p>Xác nhận cho hồ sơ này. Chuyển sang PDF khác không thay đổi các mục đã tích.</p></div><span>{keys.length} / {value.items.length} điều kiện</span></div>
  <div>{value.items.map(item=><label className={css.item} key={item.key}><input type="checkbox" checked={keys.includes(item.key)} disabled={busy||!editable} onChange={e=>void save(e.currentTarget.checked?[...keys,item.key]:keys.filter(k=>k!==item.key))}/><span>{item.label}{item.notes.length>0&&<ul>{item.notes.map(note=><li key={note}>{note}</li>)}</ul>}</span></label>)}</div>
  <p className={css.note} role="status">{busy?'Đang lưu xác nhận…':failed?'Thay đổi chưa lưu. Hãy thử lại hoặc đọc lại hồ sơ nếu nguồn đã thay đổi.':value.recordedAt?(value.status==='approved'?'Đã duyệt V1':'Đã lưu')+' · '+dateTime(value.recordedAt)+' · Tài khoản CTSV #'+value.actorUserId:'Chưa xác nhận điều kiện nào.'}</p>
  {failed&&editable&&<button type="button" disabled={busy} onClick={()=>void save(keys)}>Thử lưu lại điều kiện</button>}
 </section>;
}
