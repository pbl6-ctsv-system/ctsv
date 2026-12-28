import {useState} from 'react';
import type {StatsReport} from '../types/statistics';
import {GroupedBarChart} from './statistics/GroupedBarChart';
import {GroupRankingChart} from './statistics/GroupRankingChart';
import styles from '../pages/ThongKePage.module.css';

export function StatisticsCharts({report}:{report:StatsReport}){
 const [compare,setCompare]=useState('semester'),[metric,setMetric]=useState('money');
 const buckets=compare==='semester'?report.semesters.map(s=>({id:s.semester.id,label:s.semester.name??s.semester.code,funds:s.funds,counts:s.counts})):
  report.rounds.filter(r=>r.counts&&r.funds).map(r=>({id:r.round.id,label:`${r.round.semester.code} · Đợt ${r.round.number}`,funds:r.funds!,counts:r.counts!}));
 const points=buckets.map(b=>({id:b.id,label:b.label}));
 const labels=new Map(report.rounds.flatMap(({round})=>round.groups.map(group=>[round.id+':'+group.id,{group,semester:round.semester}] as const)));
 const all=report.ranking??report.groups.map(g=>({roundId:g.roundId,groupId:g.group.id,finalAmount:g.counts.finalAmount,recipientCount:g.counts.recipientCount}));
 const ranking=all.map(row=>{
  const {group,semester}=labels.get(row.roundId+':'+row.groupId)!;
  return {id:semester.id+':'+group.id,label:(group.name??'Nhóm #'+group.id)+(report.semesters.length>1?' · '+(semester.name??semester.code):''),value:metric==='money'?row.finalAmount:String(row.recipientCount)};
 });
 const filterKey=JSON.stringify(report.filters);
 return <section aria-label="Biểu đồ thống kê KKHT" className={styles.charts}>
  <div className={styles.chartControls}><label>So sánh theo<select aria-label="So sánh theo" value={compare} onChange={e=>setCompare(e.target.value)}><option value="semester">Học kỳ</option><option value="round">Đợt xét</option></select></label><label>So sánh các nhóm theo<select aria-label="So sánh các nhóm theo" value={metric} onChange={e=>setMetric(e.target.value)}><option value="money">Tiền cấp học bổng</option><option value="students">Số sinh viên được cấp</option></select></label></div>
  <GroupedBarChart key={'money'+compare+filterKey} title="Quỹ phát sinh và tiền cấp" points={points} unit="VND" series={[{id:'generated',label:'Quỹ phát sinh toàn nhóm',values:buckets.map(b=>b.funds.generatedFund)},{id:'granted',label:'Tiền cấp theo bộ lọc',values:buckets.map(b=>b.counts.finalAmount)}]}/>
  <GroupedBarChart key={'results'+compare+filterKey} title="Kết quả chạy xét" points={points} unit="lượt sinh viên" stacked series={[{id:'eligible',label:'Đạt',values:buckets.map(b=>String(b.counts.eligibleCount))},{id:'failed',label:'Không đạt',values:buckets.map(b=>String(b.counts.failedCount))},{id:'skipped',label:'Không xét',values:buckets.map(b=>String(b.counts.notAssessedCount))}]}/>
  <GroupRankingChart key={'groups'+metric+filterKey} rows={ranking} academicYear={report.filters.academicYear} unit={metric==='money'?'VND':'sinh viên'}/>
 </section>;
}
