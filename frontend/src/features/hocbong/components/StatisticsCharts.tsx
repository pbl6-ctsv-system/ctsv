import {useState} from 'react';
import {chartRatio,chartScale,statsUnits} from '../api/statistics-math.mjs';
import {exactDecimal} from '../api/data-presentation.mjs';
import type {StatsReport} from '../types/statistics';
import {HocBongButton as Button} from './HocBongButton';
import styles from '../pages/ThongKePage.module.css';

type Series={label:string;values:string[]};
type Point={id:string;label:string};
const short=(s:string)=>s.length>22?s.slice(0,20)+'…':s;
function Bars({title,points,series,unit,stacked=false,horizontal=false}:{title:string;points:Point[];series:Series[];unit:string;stacked?:boolean;horizontal?:boolean}){
 const [offset,setOffset]=useState(0),[tip,setTip]=useState('');
 const start=Math.min(offset,Math.max(0,Math.floor((points.length-1)/10)*10)),visible=points.slice(start,start+10),values=series.flatMap(s=>s.values.slice(start,start+10));
 const scale=stacked?chartScale(visible.map((_,i)=>series.reduce((sum,s)=>sum+BigInt(s.values[start+i]),0n).toString())):chartScale(values);
 const negative=values.some(v=>statsUnits(v)<0n),width=horizontal?800:Math.max(600,visible.length*95),height=horizontal?Math.max(170,visible.length*42+45):290;
 const base=horizontal?(negative?440:220):(negative?120:235),span=horizontal?(negative?300:540):(negative?105:210);
 const label=(i:number,j:number)=>`${visible[i].label} · ${series[j].label}: ${exactDecimal(series[j].values[start+i])} ${unit}`;
 return <figure className={styles.chart} aria-label={title}>
  <figcaption><h3>{title}</h3><span>{unit}</span></figcaption>
  <ul className={styles.legend}>{series.map((s,i)=><li key={s.label}><i className={styles['series'+i]}/>{s.label}</li>)}</ul>
  {!points.length?<p>Chưa có kết quả đã xác nhận phù hợp.</p>:<>
   <div className={styles.chartScroll}><svg viewBox={`0 0 ${width} ${height}`} style={{minWidth:horizontal?650:550}} role="group" aria-label={title}>
    <line x1={horizontal?base:35} y1={horizontal?10:base} x2={horizontal?base:width-10} y2={horizontal?height-25:base} className={styles.axis}/>
    {visible.map((p,i)=>{
     let sum=0;const x=45+i*(width-55)/visible.length;
     return <g key={p.id}>
      <text x={horizontal?12:x+(width-55)/visible.length/2} y={horizontal?30+i*42:258} textAnchor={horizontal?'start':'middle'} className={styles.axisLabel}>{short(p.label)}<title>{p.label}</title></text>
      {series.map((s,j)=>{
       const value=s.values[start+i],length=chartRatio(value,scale)*span,below=statsUnits(value)<0n;
       const rect=horizontal?{x:below?base-length:base,y:18+i*42+j*12,width:length,height:10}:
        stacked?{x:x+12,y:base-sum-length,width:Math.max(10,(width-55)/visible.length-24),height:length}:
        {x:x+8+j*Math.max(9,((width-55)/visible.length-16)/series.length),y:below?base:base-length,width:Math.max(7,((width-55)/visible.length-20)/series.length),height:length};
       sum+=length;
       return <rect key={s.label} {...rect} tabIndex={0} role="img" aria-label={label(i,j)} className={styles['series'+j]}
        onMouseEnter={()=>setTip(label(i,j))} onMouseLeave={()=>setTip('')} onFocus={()=>setTip(label(i,j))} onBlur={()=>setTip('')}><title>{label(i,j)}</title></rect>;
      })}
     </g>;
    })}
   </svg></div>
   <p className={styles.tooltip} role="status">{tip||'Di chuột hoặc nhấn Tab vào cột/thanh để xem số chính xác.'}</p>
   {points.length>10&&<div className={styles.chartPaging}><Button variant="secondary" disabled={start===0} onClick={()=>{setOffset(start-10);setTip('');}}>Trước</Button><span>{start+1}–{Math.min(start+10,points.length)} / {points.length}</span><Button variant="secondary" disabled={start+10>=points.length} onClick={()=>{setOffset(start+10);setTip('');}}>Sau</Button></div>}
  </>}
 </figure>;
}
export function StatisticsCharts({report}:{report:StatsReport}){
 const [compare,setCompare]=useState('semester'),[metric,setMetric]=useState('money');
 const buckets=compare==='semester'?report.semesters.map(s=>({id:s.semester.id,label:s.semester.name??s.semester.code,funds:s.funds,counts:s.counts})):
  report.rounds.filter(r=>r.counts&&r.funds).map(r=>({id:r.round.id,label:`${r.round.semester.code} · Đợt ${r.round.number}`,funds:r.funds!,counts:r.counts!}));
 const points=buckets.map(b=>({id:b.id,label:b.label}));
 return <section aria-label="Biểu đồ thống kê KKHT" className={styles.charts}>
  <div className={styles.chartControls}><label>So sánh theo<select aria-label="So sánh theo" value={compare} onChange={e=>setCompare(e.target.value)}><option value="semester">Học kỳ</option><option value="round">Đợt xét</option></select></label></div>
  <Bars key={'money'+compare+JSON.stringify(report.filters)} title="Quỹ phát sinh và tiền cấp" points={points} unit="VND" series={[{label:'Quỹ phát sinh toàn nhóm',values:buckets.map(b=>b.funds.generatedFund)},{label:'Tiền cấp theo bộ lọc',values:buckets.map(b=>b.counts.finalAmount)}]}/>
  <Bars key={'results'+compare+JSON.stringify(report.filters)} title="Kết quả chạy xét" points={points} unit="lượt sinh viên" stacked series={[{label:'Đạt',values:buckets.map(b=>String(b.counts.eligibleCount))},{label:'Không đạt',values:buckets.map(b=>String(b.counts.failedCount))},{label:'Không xét',values:buckets.map(b=>String(b.counts.notAssessedCount))}]}/>
  <div className={styles.chartControls}><label>So sánh các nhóm theo<select aria-label="So sánh các nhóm theo" value={metric} onChange={e=>setMetric(e.target.value)}><option value="money">Tiền cấp học bổng</option><option value="students">Số sinh viên được cấp</option></select></label></div>
  <Bars key={'groups'+metric+JSON.stringify(report.filters)} title="So sánh các nhóm CTĐT" horizontal points={report.groups.map(g=>({id:g.semester.id+':'+g.group.id,label:`${g.group.name??'Nhóm #'+g.group.id} · ${g.semester.code}`}))} unit={metric==='money'?'VND':'sinh viên'} series={[{label:metric==='money'?'Tiền cấp theo bộ lọc':'Sinh viên được cấp',values:report.groups.map(g=>metric==='money'?g.counts.finalAmount:String(g.counts.recipientCount))}]}/>
 </section>;
}
