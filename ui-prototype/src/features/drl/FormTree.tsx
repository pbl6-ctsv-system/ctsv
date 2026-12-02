import { useState } from 'react';
import { Badge, Button, Table, Tabs } from '../../shared/ui/index.tsx';
import { points } from './api.tsx';
import type { FormVersion } from './types.ts';
const roman=['I','II','III','IV','V'];
export function FormTree({form}:{form:FormVersion}) {
  const [tab,setTab]=useState('tree'),[selected,setSelected]=useState(form.groups[0]?.groupId),[guides,setGuides]=useState(false);
  const group=form.groups.find(g=>g.groupId===selected)??form.groups[0];
  return <div className="dr-tree"><Tabs label="Nội dung biểu mẫu" value={tab} onChange={setTab} items={[
    {id:'tree',label:'Cây tiêu chí',content:<div className="dr-tree-layout"><aside className="dr-group-picker" aria-label="Nhóm tiêu chí">{form.groups.map((g,i)=><button key={g.groupId} className="dr-group-option" aria-pressed={g.groupId===group?.groupId} aria-label={`Xem nhóm ${i+1}`} onClick={()=>setSelected(g.groupId)}><span className="dr-group-roman">{roman[i]??i+1}</span><span><strong>{g.title}</strong><small>{g.criteria.filter(r=>r.lineType==='SCORE').length} tiêu chí chấm · {g.criteria.filter(r=>r.lineType==='GUIDANCE').length} hướng dẫn</small></span><b>{points(g.maxScore)}</b></button>)}</aside>
      <section className="dr-group-content">{group&&<><header className="dr-section-heading"><div><h3>{group.title}</h3><p>Trần nhóm {points(group.maxScore)} điểm</p></div><Button size="sm" variant="ghost" aria-expanded={guides} onClick={()=>setGuides(v=>!v)}>{guides?'Ẩn hướng dẫn':'Hiện hướng dẫn'}</Button></header>{group.criteria.filter(r=>r.lineType==='SCORE').map(row=><article className="dr-score" key={row.criterionId}><header><span className="dr-outline">{row.outline??row.order}</span><div><code>{row.code}</code><p>{row.content}</p></div><Badge icon="target">{`${points(row.maxScore!)} điểm`}</Badge></header>{guides&&<ul className="dr-guidance-list">{group.criteria.filter(r=>r.lineType==='GUIDANCE'&&r.parentCriterionId===row.criterionId).map(guide=><li className="dr-guidance" key={guide.criterionId}><span>Hướng dẫn · {guide.code}</span><p>{guide.content}</p></li>)}</ul>}</article>)}</>}</section></div>},
    {id:'ratings',label:'Ngưỡng xếp loại',content:<div className="dr-ratings"><Table caption="Ngưỡng xếp loại của phiên bản đã niêm phong" rows={form.ratings} rowKey={r=>r.ratingId} columns={[{key:'score',label:'Điểm tối thiểu',render:r=><strong>{points(r.minimumScore)}</strong>},{key:'label',label:'Xếp loại',render:r=>r.label}]}/><p className="dr-note dr-padded">Chọn ngưỡng lớn nhất không vượt điểm cuối. Bộ ngưỡng gắn với đúng phiên bản biểu mẫu.</p></div>},
  ]}/></div>;
}
