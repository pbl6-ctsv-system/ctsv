import {useState} from 'react';
import type {ProcessingUnit} from '../types/recommendations';
import {unitGroups} from '../model/recommendations.mjs';
import {Input} from '../ui';
import styles from '../pages/Recommendations.module.css';

export function UnitMultiSelect({units,value,onChange,disabled=false,label='Đơn vị xử lý'}:{units:ProcessingUnit[];value:string[];onChange:(value:string[])=>void;disabled?:boolean;label?:string}){
 const [query,setQuery]=useState('');const groups=unitGroups(units,query);
 return <fieldset className={styles.unitPicker} disabled={disabled}><legend>{label}</legend>
  <div className={styles.tags}>{value.map(code=><span className={styles.tag} key={code}>{units.find(u=>u.ma===code)?.ten??code}<button type="button" aria-label={'Bỏ '+(units.find(u=>u.ma===code)?.ten??code)} onClick={()=>onChange(value.filter(c=>c!==code))}>×</button></span>)}</div>
  <Input label="Tìm đơn vị" placeholder="Tên hoặc mã đơn vị, có dấu hoặc không dấu" value={query} onChange={e=>setQuery(e.target.value)}/>
  <div className={styles.unitOptions}>{groups.map((group:{id:string;label:string;items:ProcessingUnit[]})=><section key={group.id} aria-label={group.label}><h4>{group.label}</h4>{group.items.map(unit=><label className={styles.option} key={unit.ma}><input type="checkbox" checked={value.includes(unit.ma)} disabled={disabled||!value.includes(unit.ma)&&value.length>=10} onChange={()=>onChange(value.includes(unit.ma)?value.filter(c=>c!==unit.ma):[...value,unit.ma])}/><span>{unit.ten}</span></label>)}</section>)}{groups.every((g:{items:ProcessingUnit[]})=>!g.items.length)&&<p>Không tìm thấy đơn vị phù hợp.</p>}</div>
  <small>Tối đa 10 đơn vị. Bỏ hết lựa chọn để gỡ gán đơn vị.</small>
 </fieldset>;
}
