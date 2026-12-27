import {useCallback,useEffect,useId,useLayoutEffect,useRef,useState,type CSSProperties} from 'react';
import {createPortal} from 'react-dom';
import {statsUnits} from '../../api/statistics-math.mjs';
import {exactDecimal} from '../../api/data-presentation.mjs';
import {HocBongButton as Button} from '../HocBongButton';
import {axisRatio,makeAxis,unitsDecimal,type ChartPoint,type ChartSeries} from './chart-model.mjs';
import {useChartWidth} from './useChartPreferences';
import styles from './StatisticsCharts.module.css';

function tickLabel(value:bigint,unit:string){
 const n=value<0n?-value:value,whole=1000000000000n;
 const digits=(n/whole).toString();
 if(n>0n&&(digits.length>(unit==='VND'?15:7)||n<100000000n)){
  const raw=n.toString(),exponent=raw.length-13,decimals=raw.slice(1,3).replace(/0+$/,'');
  return (value<0n?'-':'')+raw[0]+(decimals?','+decimals:'')+'×10^'+exponent;
 }
 const suffix=unit==='VND'?n>=1000000000n*whole?['tỷ',1000000000n]:n>=1000000n*whole?['tr.',1000000n]:n>=1000n*whole?['nghìn',1000n]:null:null;
 return suffix?exactDecimal(unitsDecimal(value/(suffix[1] as bigint)))+' '+suffix[0]:exactDecimal(unitsDecimal(value));
}
const shorten=(label:string,length:number)=>label.length>length?label.slice(0,length-1)+'…':label;

export function GroupedBarChart({title,points,series,unit,stacked=false}:{title:string;points:ChartPoint[];series:ChartSeries[];unit:string;stacked?:boolean}){
 const titleId=useId(),descriptionId=useId(),{ref,width}=useChartWidth();
 const [hidden,setHidden]=useState<string[]>([]),[page,setPage]=useState(0),[hover,setHover]=useState<number|null>(null),[focused,setFocused]=useState<number|null>(null);
 const tip=hover??focused,leaving=useRef<ReturnType<typeof setTimeout>|null>(null);
 function showTip(index:number){if(leaving.current)clearTimeout(leaving.current);setHover(index);}
 function leaveTip(){if(leaving.current)clearTimeout(leaving.current);leaving.current=setTimeout(()=>setHover(null),150);}
 function clearTip(){if(leaving.current)clearTimeout(leaving.current);setHover(null);setFocused(null);}
 useEffect(()=>()=>{if(leaving.current)clearTimeout(leaving.current);},[]);
 useEffect(()=>{if(tip===null)return;const dismiss=(event:KeyboardEvent)=>{if(event.key==='Escape')clearTip();};document.addEventListener('keydown',dismiss);return()=>document.removeEventListener('keydown',dismiss);},[tip]);
 const capacity=Math.max(2,Math.min(10,Math.floor((width-76)/80))),last=Math.max(0,Math.ceil(points.length/capacity)-1),currentPage=Math.min(page,last),start=currentPage*capacity,visible=points.slice(start,start+capacity);
 const active=series.filter(s=>!hidden.includes(s.id));
 const bounds=stacked?visible.flatMap((_,i)=>{
  const ns=series.map(s=>statsUnits(s.values[start+i]));
  return [unitsDecimal(ns.reduce((a,b)=>b>0n?a+b:a,0n)),unitsDecimal(ns.reduce((a,b)=>b<0n?a+b:a,0n))];
 }):series.flatMap(s=>s.values.slice(start,start+capacity));
 const axis=makeAxis(bounds),top=16,bottom=185,height=250,left=Math.min(88,Math.max(58,width*.11)),right=12,plotWidth=width-left-right;
 const y=(value:bigint)=>bottom-axisRatio(value,axis)*(bottom-top),band=plotWidth/Math.max(1,visible.length),barWidth=Math.min(42,(band-16)/Math.max(1,active.length));
 const tipIndex=tip!==null&&tip>=start&&tip<start+visible.length?tip:null;
 const tipText=tipIndex===null?'Di chuột hoặc nhấn Tab vào cột để xem tất cả giá trị.':`${points[tipIndex].label} · `+series.map(s=>`${s.label}: ${exactDecimal(s.values[tipIndex])} ${unit}${hidden.includes(s.id)?' (đang ẩn)':''}`).join(' · ');
 const tooltip=useRef<HTMLDivElement>(null),plotElement=useRef<HTMLDivElement>(null),tooltipId=useId();
 const bindPlot=useCallback((node:HTMLDivElement|null)=>{plotElement.current=node;ref(node);},[ref]);
 const [placement,setPlacement]=useState<CSSProperties>({visibility:'hidden'});
 useLayoutEffect(()=>{
  if(tipIndex===null)return;
  function place(){
   const plot=plotElement.current?.getBoundingClientRect(),panel=tooltip.current?.getBoundingClientRect();if(!plot||!panel)return;
   if(plot.bottom<=0||plot.top>=innerHeight){setPlacement({visibility:'hidden'});return;}
   const margin=8,gap=10,above=plot.top-gap-margin,below=innerHeight-plot.bottom-gap-margin;
   const naturalHeight=tooltip.current!.scrollHeight;
   const useAbove=above>=naturalHeight||above>below;
   const room=Math.max(0,useAbove?above:below),panelHeight=Math.min(naturalHeight,room);
   setPlacement({left:Math.max(margin,Math.min(innerWidth-panel.width-margin,plot.left+plot.width*(left+band*(tipIndex!-start+.5))/width-panel.width/2)),top:useAbove?plot.top-gap-panelHeight:plot.bottom+gap,maxHeight:room,visibility:room>0?'visible':'hidden'});
  }
  place();window.addEventListener('resize',place);window.addEventListener('scroll',place,true);
  return()=>{window.removeEventListener('resize',place);window.removeEventListener('scroll',place,true);};
 },[tipIndex,tipText,width,left,band,start,ref]);
 return <figure className={styles.chart} aria-label={title}>
  <figcaption><div><h3 id={titleId}>{title}</h3><p>{stacked?'Cơ cấu kết quả theo từng mốc':'Đối chiếu hai giá trị tại cùng một mốc'}</p></div><span className={styles.unit}>{unit}</span></figcaption>
  <div className={styles.legend} aria-label={'Chú giải '+title}>{series.map((s,i)=><button type="button" key={s.id} className={styles.legendButton} aria-pressed={!hidden.includes(s.id)} onClick={()=>{setHidden(old=>old.includes(s.id)?old.filter(id=>id!==s.id):[...old,s.id]);clearTip();}}><span className={styles.swatch} style={{background:`var(--chart-series-${i})`}} aria-hidden="true"/>{s.label}<svg width="13" height="13" viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">{hidden.includes(s.id)?<path d="m5 5 10 10M5 15 15 5"/>:<path d="m4 10 4 4 8-8"/>}</svg></button>)}</div>
  {!points.length?<p className={styles.hint}>Chưa có kết quả đã xác nhận phù hợp.</p>:<>
   <div ref={bindPlot} className={styles.plot} onMouseLeave={leaveTip}>
    <svg viewBox={`0 0 ${width} ${height}`} role="group" aria-labelledby={titleId} aria-describedby={descriptionId}>
     <desc id={descriptionId}>Trục dọc: {unit}. Các mốc từ {visible[0]?.label} đến {visible.at(-1)?.label}. Dùng chú giải để bật hoặc tắt từng chuỗi.</desc>
     <g aria-hidden="true">{axis.ticks.map(value=><g key={String(value)}><line x1={left} x2={width-right} y1={y(value)} y2={y(value)} className={value===0n?styles.baseline:styles.gridLine}/><text x={left-10} y={y(value)+4} textAnchor="end" className={styles.axisLabel}>{tickLabel(value,unit)}</text></g>)}</g>
     {visible.map((point,i)=>{
      let positive=0n,negative=0n;
      const center=left+band*(i+.5),groupWidth=active.length*barWidth;
      return <g key={point.id}>
       <text x={center} y={bottom+23} textAnchor="middle" className={styles.axisLabel}><title>{point.label}</title>{shorten(point.label,Math.max(7,Math.floor(band/6)))}</text>
       {active.map((s,j)=>{
        const value=statsUnits(s.values[start+i]),origin=stacked?(value<0n?negative:positive):0n;
        if(value<0n)negative+=value;else positive+=value;
        const from=stacked?origin:0n,to=from+value,a=y(from),b=y(to),index=series.indexOf(s);
        return <rect key={s.id} x={stacked?center-Math.min(36,band-20)/2:center-groupWidth/2+j*barWidth+2} y={Math.min(a,b)} width={stacked?Math.min(36,band-20):Math.max(4,barWidth-4)} height={Math.abs(a-b)} rx={stacked?2:5} fill={`var(--chart-series-${index})`} tabIndex={0} role="img" aria-describedby={tipIndex===start+i?tooltipId:undefined} aria-label={`${point.label} · ${s.label}: ${exactDecimal(s.values[start+i])} ${unit}`} onMouseEnter={()=>showTip(start+i)} onFocus={()=>setFocused(start+i)} onBlur={()=>setFocused(null)}/>;
       })}
      </g>;
     })}
     {!active.length&&<text x={left+plotWidth/2} y={top+(bottom-top)/2} textAnchor="middle" className={styles.axisLabel}>Bật chuỗi trong chú giải để xem biểu đồ</text>}
     <line x1={left} y1={top} x2={left} y2={bottom} className={styles.baseline}/>
    </svg>
    {tipIndex!==null&&createPortal(<div ref={tooltip} id={tooltipId} className={styles.floatingTooltip} role="tooltip" style={placement} onMouseEnter={()=>showTip(tipIndex)} onMouseLeave={leaveTip}><strong>{points[tipIndex].label}</strong>{series.map((s,i)=><div key={s.id}><span className={styles.swatch} style={{background:`var(--chart-series-${i})`}} aria-hidden="true"/><span>{s.label}{hidden.includes(s.id)?' (ẩn)':''}</span><b>{exactDecimal(s.values[tipIndex])} {unit}</b></div>)}</div>,document.body)}
   </div>
   <p className={styles.hint} role="status">{tipText}</p>
   {points.length>capacity&&<div className={styles.paging}><Button variant="secondary" icon="previous" disabled={currentPage===0} onClick={()=>{setPage(currentPage-1);clearTip();}}>Trước</Button><span>{start+1}–{Math.min(start+capacity,points.length)} / {points.length}</span><Button variant="secondary" icon="next" disabled={currentPage===last} onClick={()=>{setPage(currentPage+1);clearTip();}}>Sau</Button></div>}
  </>}
  <div className={styles.srOnly}><table><caption>{title} — dữ liệu chính xác, gồm cả chuỗi đang ẩn</caption><thead><tr><th scope="col">Học kỳ / đợt xét</th>{series.map(s=><th scope="col" key={s.id}>{s.label} ({unit})</th>)}</tr></thead><tbody>{points.map((p,i)=><tr key={p.id}><th scope="row">{p.label}</th>{series.map(s=><td key={s.id}>{exactDecimal(s.values[i])}</td>)}</tr>)}</tbody></table></div>
 </figure>;
}
