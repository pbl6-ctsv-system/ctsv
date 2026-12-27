import {useMemo,useState,type CSSProperties} from 'react';
import {exactDecimal} from '../../api/data-presentation.mjs';
import {HocBongButton as Button} from '../HocBongButton';
import {colorIndex,rankRows,unitsDecimal,type RankingRow} from './chart-model.mjs';
import base from './StatisticsCharts.module.css';
import styles from './GroupRankingChart.module.css';

const colors=['#075794','#1b6b5a','#9c4a05','#6e49a3','#9d3858','#476c23','#3e6285','#7c512e'];
export function GroupRankingChart({rows,unit,academicYear}:{rows:RankingRow[];unit:string;academicYear:string}){
 const [page,setPage]=useState(0),ranked=useMemo(()=>rankRows(rows),[rows]);
 const last=Math.max(0,Math.ceil(ranked.length/8)-1),current=Math.min(page,last),start=current*8,visible=ranked.slice(start,start+8),maximum=ranked[0]?.units??0n;
 return <figure className={`${base.chart} ${styles.chart}`} aria-label="So sánh các nhóm CTĐT">
  <figcaption><div><h3>So sánh các nhóm CTĐT</h3><p>Từng nhóm và học kỳ trong phạm vi đang chọn, xếp theo giá trị giảm dần.</p></div><span className={base.unit}>{unit}</span></figcaption>
  {!ranked.length?<p className={base.hint}>Chưa có kết quả đã xác nhận phù hợp.</p>:<>
   <div className={styles.list} data-hb-ranking-list aria-hidden="true">{visible.map((row,index)=>{
    const percent=maximum>0n?Number(row.units*10000n/maximum)/100:0;
    return <div key={row.id} className={styles.row} data-hb-ranking-id={row.id}><span className={styles.rank}>{start+index+1}</span><div className={styles.track} title={row.label} style={{'--bar-size':percent+'%','--bar-color':colors[colorIndex(row.id)]} as CSSProperties}><div className={styles.bar}><span className={styles.label} title={row.label}>{row.label}</span></div></div><span className={styles.value} title={exactDecimal(unitsDecimal(row.units))+' '+unit}>{exactDecimal(unitsDecimal(row.units))}</span></div>;
   })}</div>
   {academicYear&&<p className={styles.yearLabel} aria-hidden="true">{academicYear}</p>}
   {ranked.length>8&&<div className={base.paging}><Button variant="secondary" icon="previous" disabled={current===0} onClick={()=>setPage(current-1)}>Trước</Button><span>{start+1}–{Math.min(start+8,ranked.length)} / {ranked.length} nhóm/kỳ</span><Button variant="secondary" icon="next" disabled={current===last} onClick={()=>setPage(current+1)}>Sau</Button></div>}
  </>}
  <div className={base.srOnly}><table aria-label="Xếp hạng nhóm CTĐT theo bộ lọc"><caption>Số liệu chính xác trong phạm vi {academicYear}</caption><thead><tr><th scope="col">Hạng</th><th scope="col">Nhóm CTĐT / học kỳ</th><th scope="col">Giá trị ({unit})</th></tr></thead><tbody>{ranked.map((row,i)=><tr key={row.id}><td>{i+1}</td><th scope="row">{row.label}</th><td>{exactDecimal(unitsDecimal(row.units))}</td></tr>)}</tbody></table></div>
 </figure>;
}
