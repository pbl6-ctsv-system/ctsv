import type {ReactNode} from 'react';
import {AcademicYearFilter} from '../sponsorship/components/AcademicYearFilter';
import {HocBongButton as Button} from './HocBongButton';
import styles from './HocBongListFilters.module.css';

export function HocBongListFilters({year,onYearChange,state='',onStateChange,states,stateLabel='Trạng thái ký',disabled=false,filtered,onReset,children,label='Bộ lọc danh sách'}:{year:string;onYearChange:(year:string)=>void;state?:string;onStateChange?:(state:string)=>void;states?:{value:string;label:string}[];stateLabel?:string;disabled?:boolean;filtered:boolean;onReset:()=>void;children?:ReactNode;label?:string}){
 return <section className={styles.bar} data-hb-filter-toolbar aria-label={label}>
  <AcademicYearFilter value={year} disabled={disabled} onChange={onYearChange}/>
  {states&&<label className={styles.field}>{stateLabel}<select aria-label={stateLabel} value={state} disabled={disabled} onChange={e=>onStateChange?.(e.target.value)}><option value="">Tất cả trạng thái</option>{states.map(option=><option key={option.value} value={option.value}>{option.label}</option>)}</select></label>}
  {children}
  <Button icon="filterClear" variant="secondary" disabled={disabled||!filtered} onClick={onReset}>Xóa bộ lọc</Button>
 </section>;
}
