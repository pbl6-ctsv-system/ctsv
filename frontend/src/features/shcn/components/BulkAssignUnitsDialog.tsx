import {useEffect,useRef} from 'react';
import type {ProcessingUnit,Recommendation} from '../types/recommendations';
import {Banner,Button,Modal} from '../ui';
import {UnitMultiSelect} from './UnitMultiSelect';
export function RecommendationDialogError({error}:{error:string}){const ref=useRef<HTMLDivElement>(null);useEffect(()=>{if(error)ref.current?.scrollIntoView({block:'nearest'});},[error]);return error?<div ref={ref}><Banner tone="danger" title="Chưa hoàn tất thao tác">{error}</Banner></div>:null;}
export function BulkAssignUnitsDialog({rows,units,value,onChange,busy,error,valid,onClose,onSave}:{rows:Recommendation[];units:ProcessingUnit[];value:string[];onChange:(codes:string[])=>void;busy:boolean;error:string;valid:boolean;onClose:()=>void;onSave:()=>void}){
 return <Modal open title="Gán đơn vị hàng loạt" busy={busy} onClose={onClose} footer={<><Button disabled={busy} onClick={onClose}>Đóng</Button><Button variant="primary" loading={busy} disabled={!valid} onClick={onSave}>{value.length?'Gán đơn vị':'Gỡ gán đơn vị'}</Button></>}>
  <p>Áp dụng cùng danh sách đơn vị cho {rows.length} kiến nghị đã chọn.</p><RecommendationDialogError error={error}/><UnitMultiSelect units={units} value={value} disabled={busy||!valid} onChange={onChange}/>
 </Modal>;
}
