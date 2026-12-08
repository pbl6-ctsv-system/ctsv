import {useState} from 'react';
import {Input,Icon} from '../../shared/ui/index.tsx';
export interface FacultyOption {id:string;label:string;description?:string;count?:number;missing?:number}
export function FacultyNavigation({items,value,onChange,all=false,disabled=false,loading=false}:{items:FacultyOption[];value:string;onChange:(id:string)=>void;all?:boolean;disabled?:boolean;loading?:boolean}) {
  const [search,setSearch]=useState('');
  const normalize=(text:string)=>text.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{Diacritic}/gu,'').replaceAll('đ','d');
  const shown=items.filter(item=>normalize(item.label).includes(normalize(search)));
  return <aside className="dr-faculty-nav">
    <div className="dr-faculty-nav-heading"><h3>Danh sách Khoa</h3><span>{items.length}</span></div>
    {items.length>4&&<Input label="Tìm Khoa" type="search" placeholder="Tên Khoa…" value={search} onChange={e=>setSearch(e.target.value)}/>}
    <nav aria-label="Chọn Khoa" className="dr-faculty-options">
      {all&&<button type="button" aria-pressed={value===''} disabled={disabled} onClick={()=>onChange('')}><Icon name="layers"/><span><strong>Tất cả Khoa</strong><small>Toàn bộ danh sách xét</small></span></button>}
      {shown.map(item=><button type="button" key={item.id} aria-pressed={value===item.id} disabled={disabled} onClick={()=>onChange(item.id)}>
        <span><strong>{item.label}</strong>{item.description&&<small>{item.description}</small>}{!!item.missing&&<small className="dr-missing-label">{item.missing} vị trí cần bổ sung</small>}</span>
        {item.count!==undefined&&<b>{item.count}</b>}
      </button>)}
      {!shown.length&&<p className="dr-note" role={loading?'status':undefined}>{loading?'Đang tải Khoa…':'Chưa có Khoa phù hợp.'}</p>}
    </nav>
  </aside>;
}
