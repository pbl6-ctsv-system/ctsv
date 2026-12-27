import {useId,useLayoutEffect,useRef,useState,type KeyboardEvent} from 'react';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {FilterPopover,FilterGlyph} from './FilterPopover';
import {academicYear,yearWindow} from './report-filter-model.mjs';
import styles from './ReportFilters.module.css';

export function AcademicYearFilter({value,onChange,disabled=false}:{value:string;onChange:(year:string)=>void;disabled?:boolean}){
 const id=useId(),anchor=useRef<HTMLButtonElement>(null),options=useRef(new Map<number,HTMLButtonElement>());
 // The clock positions the picker only. The initial filter remains “all years”.
 const initial=()=>value?Number(value.slice(0,4)):new Date().getFullYear();
 const [open,setOpen]=useState(false),[active,setActive]=useState(initial),[windowStart,setWindowStart]=useState(()=>yearWindow(initial())[0]);
 const years=yearWindow(windowStart),last=years[years.length-1];
 useLayoutEffect(()=>{if(open)options.current.get(active)?.focus();},[open,active,windowStart]);
 function show(){const year=initial();setActive(year);setWindowStart(yearWindow(year)[0]);setOpen(true);}
 function choose(year:string){if(disabled)return;anchor.current?.focus();setOpen(false);onChange(year);}
 function move(delta:number){const year=Math.max(1,Math.min(9998,active+delta));setActive(year);setWindowStart(yearWindow(year)[0]);}
 function navigate(event:KeyboardEvent){const offset:Record<string,number>={ArrowLeft:-1,ArrowRight:1,ArrowUp:-3,ArrowDown:3};if(event.key in offset){event.preventDefault();move(offset[event.key]);}else if(event.key==='Home'||event.key==='End'){event.preventDefault();setActive(event.key==='Home'?years[0]:last);}}
 return <div className={`${styles.field} ${styles.year}`}><label htmlFor={id}>Năm học</label><button ref={anchor} id={id} type="button" className={styles.selectButton} disabled={disabled} aria-label={'Năm học: '+(value||'Tất cả năm học')} aria-haspopup="dialog" aria-expanded={open} aria-controls={open?id+'-popup':undefined} onClick={()=>open?setOpen(false):show()} onKeyDown={e=>{if(e.key==='ArrowDown'){e.preventDefault();show();}}}><span>{value||'Tất cả năm học'}</span><FilterGlyph kind="down"/></button>
  {open&&!disabled&&<FilterPopover id={id+'-popup'} label="Chọn năm học" anchor={anchor} onClose={()=>setOpen(false)} width={360}>
   <div className={styles.popoverHeader}><strong>{years[0]}–{last+1}</strong><div className={styles.yearNav}><Button variant="secondary" icon="previous" aria-label="Các năm học trước" disabled={years[0]===1} onClick={()=>{const next=Math.max(1,years[0]-12);setWindowStart(next);setActive(next);}}/><Button variant="secondary" icon="next" aria-label="Các năm học sau" disabled={last===9998} onClick={()=>{const next=Math.min(9987,years[0]+12);setWindowStart(next);setActive(next);}}/></div></div>
   <div className={styles.allYears}><button type="button" className={styles.option} onClick={()=>choose('')}>Tất cả năm học</button></div>
   <div className={styles.years} role="listbox" aria-label="Các năm học" onKeyDown={navigate}>{years.map(year=><button ref={node=>{if(node)options.current.set(year,node);else options.current.delete(year);}} key={year} type="button" role="option" aria-selected={value===academicYear(year)} tabIndex={active===year?0:-1} className={styles.option} onFocus={()=>setActive(year)} onClick={()=>choose(academicYear(year))}>{academicYear(year)}</button>)}</div>
  </FilterPopover>}
 </div>;
}
