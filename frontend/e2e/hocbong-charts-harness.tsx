import React from 'react';
import {createRoot} from 'react-dom/client';
import {HocBongViewport} from '../src/features/hocbong/HocBongWorkspace';
import {GroupedBarChart} from '../src/features/hocbong/components/statistics/GroupedBarChart';
import {GroupRankingChart} from '../src/features/hocbong/components/statistics/GroupRankingChart';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';

const narrow=new URL(location.href).searchParams.has('narrow');
const rows=narrow?[17,12,11,8,7].map((value,i)=>({id:String(i+1),label:'T_ĐT · Học kỳ '+(i+1)+' năm học 2025-2026',value:String(value)})):Array.from({length:12},(_,i)=>({id:String(i+1),label:'Nhóm CTĐT '+(i+1),value:String(120-i*5)}));
createRoot(document.getElementById('root')!).render(<HocBongViewport><h1>Thống kê học bổng — dữ liệu kiểm thử</h1><GroupedBarChart title="Quỹ và tiền cấp" unit="VND" points={[{id:'1',label:'Học kỳ I'},{id:'2',label:'Học kỳ II'}]} series={[{id:'fund',label:'Quỹ phát sinh',values:['100','140']},{id:'paid',label:'Tiền cấp',values:['80','120']}]}/><GroupRankingChart rows={rows} unit="sinh viên" academicYear="2025–2026"/></HocBongViewport>);
