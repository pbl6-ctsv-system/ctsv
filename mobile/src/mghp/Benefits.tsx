import {useCallback,useState} from 'react';
import {Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {benefitDetail,benefitPage,percent,publicResults} from './benefits-data';

type Props=Omit<ScreenProps,'back'>;
const day=(value:string|null)=>value?value.split('-').reverse().join('/'):'Chưa xác định';
const labels:Record<string,string>={
  active:'Có hiệu lực',expired:'Hết hiệu lực',granted:'Được hưởng',adjusted:'Điều chỉnh',
  revoked:'Thu hồi',suspended:'Tạm dừng',review_observation:'Ghi nhận rà soát',
};
const status=(key:string)=>Object.hasOwn(labels,key)?labels[key]:key;
function Failure({client,denied,retry}:{client:Props['client'];denied?:boolean;retry:()=>void}){
  return denied?<Notice retry={()=>void client.access.load()}>Dữ liệu không còn khả dụng. Hãy cập nhật quyền truy cập.</Notice>
    :<Notice retry={retry}>Chưa tải được dữ liệu miễn giảm học phí.</Notice>;
}

function Results({client,rights}:Props){
  const state=useRead(useCallback(()=>publicResults(client.session),[client,rights]));
  if(state.failed)return <Failure client={client} denied={state.denied} retry={state.retry}/>;
  if(!state.value)return <Loading/>;
  return <>
    {!state.value.length&&<Text style={ui.body}>Chưa có kết quả miễn giảm học phí được công bố.</Text>}
    {state.value.map(r=><View key={r.benefitCode+'/'+r.revision} style={ui.panel}>
      <Text style={ui.muted}>{[r.semesterName||r.semesterCode,r.year,r.roundName].filter(Boolean).join(' · ')}</Text>
      <Text style={ui.title}>{r.current?'Hiện hành':'Lịch sử'} · Bản {r.revision}</Text>
      <Text style={ui.h2}>{[r.policyCode,r.policyName].filter(Boolean).join(' · ')||r.benefitCode}</Text>
      <Text style={ui.title}>{[r.operation&&status(r.operation),r.rate!==null&&percent(r.rate)].filter(Boolean).join(' · ')}</Text>
      {r.periods.map((p,i)=><Text key={i} style={ui.body}>{day(p.from)} – {day(p.to)} · {percent(p.rate)}</Text>)}
      <View style={ui.rule}/>
      <Text style={ui.body}>Quyết định {r.decisionNumber||r.decisionCode||'chưa có số'} · {day(r.decisionDate)}</Text>
      <Text style={ui.muted}>Công bố {dateTime(r.publishedAt)}</Text>
      {!!r.publicNote&&<Text style={ui.body}>{r.publicNote}</Text>}
    </View>)}
    <Button title="Cập nhật kết quả" secondary onPress={state.retry}/>
  </>;
}

function Detail({client,rights,id}:Props&{id:string}){
  const state=useRead(useCallback(()=>benefitDetail(client.session,id),[client,rights,id]));
  if(state.failed)return <Failure client={client} denied={state.denied} retry={state.retry}/>;
  const row=state.value;
  if(!row)return <Loading/>;
  return <>
    <View style={ui.panel}>
      <Text style={ui.h2}>{row.code}</Text>
      <Text style={ui.title}>{status(row.status)} · {percent(row.rate)}</Text>
      <Text style={ui.body}>Công nhận từ {day(row.recognizedFrom)} đến {day(row.recognizedUntil)}</Text>
      {!!row.revokedOn&&<Text style={ui.body}>Thu hồi từ {day(row.revokedOn)}</Text>}
      <Text style={ui.body}>Rà soát tiếp theo · {day(row.nextReviewOn)}</Text>
      <View style={ui.rule}/>
      <Text style={ui.title}>Lịch sử quyền hưởng</Text>
      {!row.events.length&&<Text style={ui.muted}>Chưa có lịch sử.</Text>}
      {row.events.map(e=><Text key={e.id} style={ui.body}>Bản {e.revision} · {status(e.type)} · {day(e.effectiveOn)}</Text>)}
    </View>
    <Button title="Cập nhật chi tiết" secondary onPress={state.retry}/>
  </>;
}

function Entitlements({client,rights}:Props){
  const [page,go]=useState(0);
  const [id,open]=useState<string>();
  const state=useRead(useCallback(()=>benefitPage(client.session,page),[client,rights,page]));
  if(state.failed)return <Failure client={client} denied={state.denied} retry={state.retry}/>;
  const data=state.value;
  if(!data)return <Loading/>;
  if(id&&data.items.some(row=>row.id===id))return <>
    <Button title="‹  Danh sách quyền hưởng" secondary onPress={()=>{open(undefined);state.retry()}}/>
    <Detail client={client} rights={rights} id={id}/>
  </>;
  return <>
    <Text style={ui.muted}>Quyền hưởng đã ghi nhận và kết quả công bố theo học kỳ được tra cứu riêng.</Text>
    {!data.items.length&&<Text style={ui.body}>{page?'Trang này không còn dữ liệu.':'Chưa có quyền hưởng được ghi nhận.'}</Text>}
    {data.items.map(row=><View key={row.id} style={ui.panel}>
      <Text style={ui.title}>{row.policyCode} · {row.policyName}</Text>
      <Text style={ui.h2}>{status(row.status)} · {percent(row.rate)}</Text>
      <Text style={ui.body}>{day(row.recognizedFrom)} – {day(row.recognizedUntil)}</Text>
      {!!row.revokedOn&&<Text style={ui.body}>Thu hồi từ {day(row.revokedOn)}</Text>}
      <Button title="Xem quyền hưởng" secondary onPress={()=>open(row.id)}/>
    </View>)}
    {page>0&&!data.items.length?<Button title="Về trang đầu" onPress={()=>go(0)}/>:
      data.total>data.size&&<View style={ui.row}>
        <Button title="Trước" secondary disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.muted}>{page+1} / {Math.ceil(data.total/data.size)}</Text>
        <Button title="Sau" secondary disabled={(page+1)*data.size>=data.total} onPress={()=>go(page+1)}/>
      </View>}
    <Button title="Cập nhật quyền hưởng" secondary onPress={state.retry}/>
  </>;
}

export function Benefits({client,rights,results}:Props&{results:boolean}){
  return results?<Results client={client} rights={rights}/>:<Entitlements client={client} rights={rights}/>;
}
