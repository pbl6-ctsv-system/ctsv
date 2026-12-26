import { fmt } from '../shared/display';
import { useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { PaginationBar, SegmentedControl, SearchBox, NoticeBanner } from '../../../shared/ui/kit';
import { levels, type Bucket, type Statistics, type SemesterClass } from '../api/results';
import { DRL_PAGE_SIZES, foldVietnamese } from '../shared/drlUi';
import { ClassResultsDialog } from './ClassResultsDialog';
import table from '../progress/RoundProgress.module.css';
import lookup from '../rounds/AdjustmentTab.module.css';
import css from './Semester.module.css';

const modes=[{value:'faculty',label:'Theo Khoa'},{value:'class',label:'Theo lớp'}];
const percent=(b:Bucket)=>b.percentage===null?'—':b.percentage.replace('.',',')+'%';
const ordered=(buckets:Bucket[])=>levels.map(label=>buckets.find(b=>b.label===label)!);

export function SemesterStatistics({client,data,onLost}:{
  client:AuthClient; data:Statistics; onLost:()=>void;
}) {
  const [detail,show]=useState<SemesterClass>();
  const catalog=data.catalog.filter(c=>!data.roundId || c.roundId===data.roundId);
  const controls=useRef<HTMLDivElement>(null);
  const [mode,change]=useState('faculty');
  const [facultyId,select]=useState<string>();
  const [query,search]=useState('');
  const [ratio,setRatio]=useState(false);
  const [page,setPage]=useState(0);
  const [size,setSize]=useState(20);
  const units=new Map(catalog.map(c=>[c.facultyId,c.facultyName]));
  const names=new Map(catalog.map(c=>[c.facultyId+'-'+c.classId,c]));
  if(data.faculties.some(g=>!units.has(g.facultyId)) || data.classes.some(g=>!names.has(g.facultyId+'-'+g.classId)))
    return <NoticeBanner tone="info">Dữ liệu đã thay đổi. Hãy làm mới thống kê.</NoticeBanner>;
  const byClass=mode==='class';
  const termText=foldVietnamese(query.trim());
  const rows=(byClass?data.classes:data.faculties).map(g=>{
    const item=names.get(g.facultyId+'-'+g.classId);
    const name=item ? item.className || item.classCode : units.get(g.facultyId)!;
    return {...g,item,name};
  }).filter(({item,name,facultyId:unit})=>!item || ((!facultyId || facultyId===unit)
    && foldVietnamese(name+' '+item.classCode).includes(termText)))
    .sort((a,b)=>a.name.localeCompare(b.name,'vi',{numeric:true}));
  function switchTo(value:string,id?:string) {
    change(value);select(id);search('');setPage(0);
    if(id) controls.current?.scrollIntoView({block:'start'});
  }
  return <div className={css.stack}>
    <div className={table.bar}>
      <h2>Phân bố xếp loại</h2>
      <span className={css.summary}>{fmt(data.scopeTotal)} sinh viên · {data.classes.length} lớp · {data.faculties.length} Khoa · {new Set(catalog.map(c=>c.roundId)).size} đợt đã công bố</span>
    </div>
    <div role="group" aria-label="Phân bố xếp loại">
      {ordered(data.distribution).map(b=><div key={b.label} className={css.bucket}>
        <span>{b.label}</span><span className={css.track}><span style={{width:(b.percentage??0)+'%'}}/></span>
        <strong>{fmt(b.count)}</strong><span>{percent(b)}</span>
      </div>)}
    </div>
    <div ref={controls} className={table.controls+' '+css.heading}>
      <h2>Thống kê theo đơn vị</h2>
      <select aria-label="Hiển thị thống kê" value={ratio?'ratio':'count'} onChange={e=>setRatio(e.target.value==='ratio')}>
        <option value="count">Số lượng</option><option value="ratio">Tỷ lệ</option>
      </select>
      <SegmentedControl ariaLabel="Thống kê theo đơn vị" options={modes} value={mode} onChange={v=>switchTo(v)}/>
    </div>
    {byClass && <>
      <div className={lookup.toolbar}>
        <div className={lookup.find}><SearchBox label="Tìm mã lớp, tên lớp" placeholder="Tìm mã lớp, tên lớp..." value={query}
          onChange={v=>{search(v);setPage(0);}}/></div>
        <select aria-label="Khoa" value={facultyId??''} onChange={e=>{select(e.target.value);setPage(0);}}>
          <option value="">Tất cả Khoa</option>
          {[...units].map(([id,name])=><option key={id} value={id}>{name}</option>)}
        </select>
      </div>
      {(facultyId || query) && <div className={table.bar}>
        <span>{rows.length} lớp · {fmt(rows.reduce((n,g)=>n+g.total,0))} sinh viên</span>
        <button className={table.link} onClick={()=>switchTo('class')}>Xóa bộ lọc</button>
      </div>}
    </>}
    {!rows.length ? <p>Không có dữ liệu phù hợp.</p> :
      <div className={css.scroll} role="region" aria-label="Bảng thống kê theo đơn vị" tabIndex={0}><table className={table.table+' '+css.groups} aria-label="Thống kê theo đơn vị">
        <thead><tr><th>{byClass?'Lớp':'Khoa'}</th><th>Số SV</th>{levels.map(l=><th key={l}>{l}</th>)}{byClass && <th>Thao tác</th>}</tr></thead>
        <tbody>{(byClass ? rows.slice(page*size,(page+1)*size):rows).map(g=>{
          return <tr key={g.facultyId+'-'+g.classId}>
            <th scope="row">{byClass ? g.name :
              <button className={table.link} onClick={()=>switchTo('class',g.facultyId)}>{g.name}<span aria-hidden="true"> ›</span></button>}</th>
            <td>{fmt(g.total)}</td>
            {ordered(g.distribution).map(b=><td key={b.label}>{ratio?percent(b):fmt(b.count)}</td>)}
            {byClass && <td><button className={table.link} aria-label={'Xem chi tiết '+g.name}
              onClick={()=>show(g.item)}>Xem chi tiết</button></td>}
          </tr>;
        })}</tbody>
      </table></div>}
    {byClass && rows.length>0 && <PaginationBar page={{number:page,size,totalElements:rows.length,totalPages:Math.ceil(rows.length/size)}}
      pageSizeOptions={DRL_PAGE_SIZES} onPageChange={n=>{setPage(n);controls.current?.scrollIntoView();}}
      onPageSizeChange={n=>{setSize(n);setPage(0);controls.current?.scrollIntoView();}}/>}
    {detail && <ClassResultsDialog client={client} report={data} group={detail} onLost={onLost} close={()=>show(undefined)}/>}
    <small>Tỷ lệ được làm tròn đến một chữ số thập phân.</small>
  </div>;
}
