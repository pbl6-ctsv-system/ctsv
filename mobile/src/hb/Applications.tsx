import {useCallback,useState} from 'react';
import {Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {application,applications,review} from './applications-data';

type Props=Omit<ScreenProps,'back'>;
export function Applications({client,rights}:Props){
  const [page,go]=useState(0);
  const [key,select]=useState<string>();
  if(key)return <>
    <Button secondary title="‹  Danh sách hồ sơ" onPress={()=>select(undefined)}/>
    <Detail client={client} rights={rights} appId={key}/>
  </>;
  return <List client={client} rights={rights} page={page} select={select} go={go}/>;
}

function List({client,rights,page,select,go}:Props&{page:number;select:(id:string)=>void;go:(page:number)=>void}){
  const {value,failed,denied,retry}=useRead(useCallback(()=>applications(client.session,page),[client,rights,page]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Hãy cập nhật quyền xem hồ sơ học bổng.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được danh sách hồ sơ học bổng.</Notice>;
  if(!value)return <Loading/>;
  return <>
    {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn hồ sơ.':'Bạn chưa có hồ sơ học bổng tài trợ.'}</Text>}
    {value.items.map(row=><View key={row.id} style={ui.panel}>
      <Text style={ui.h2}>{row.title}</Text>
      <Text style={ui.body}>{row.withdrawnAt?'Đã rút · '+dateTime(row.withdrawnAt):'Đã nộp · '+dateTime(row.submittedAt)}</Text>
      <Button title="Xem hồ sơ và lịch hẹn" onPress={()=>select(row.id)}/>
    </View>)}
    {page>0&&<Button title="Trang trước" secondary onPress={()=>go(page-1)}/>}
    {(page+1)*20<value.totalElements&&page<5000&&<Button title="Trang sau" secondary onPress={()=>go(page+1)}/>}
    <Button title="Cập nhật hồ sơ" secondary onPress={retry}/>
  </>;
}

function Detail({client,rights,appId}:Props&{appId:string}){
  const {value,failed,denied,retry}=useRead(useCallback(
    ()=>application(client.session,appId,rights.identity.studentId??''),[client,rights,appId]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Hồ sơ không còn khả dụng. Hãy cập nhật quyền truy cập.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được hồ sơ và yêu cầu bổ sung.</Notice>;
  if(!value)return <Loading/>;
  return <>
    <View style={ui.panel}>
      <Text style={ui.h2}>{value.title}</Text>
      <Text style={ui.title}>{value.withdrawnAt?'Đã rút · '+dateTime(value.withdrawnAt):'Đã nộp'}</Text>
      {value.reason&&<Text style={ui.body}>{value.reason}</Text>}
      {value.submissions.map(s=><Text key={s.id} style={ui.muted}>Lần nộp {s.number} · {dateTime(s.submittedAt)}</Text>)}
      {!!value.files.length&&<Text style={ui.title}>Minh chứng lần gần nhất</Text>}
      {value.files.map((name,i)=><Text key={i} style={ui.body}>{name}</Text>)}
    </View>
    <Appointments client={client} rights={rights} appId={appId} submission={value.submissions[0].number}
      withdrawn={!!value.withdrawnAt} reload={retry}/>
    <Text style={ui.h2}>Yêu cầu bổ sung</Text>
    {!value.requests.length&&<Text style={ui.body}>Chưa có yêu cầu bổ sung.</Text>}
    {value.requests.map(r=><View key={r.id} style={ui.panel}>
      <Text style={ui.title}>{r.label} · Hạn {dateTime(r.deadline)}</Text>
      <Text style={ui.body}>{r.content}</Text>
      {!!r.respondedAt&&<Text style={ui.muted}>Đã trả lời · {dateTime(r.respondedAt)}</Text>}
      {r.canRespond&&<Text style={ui.muted}>Bổ sung hồ sơ trên cổng web CTSV trước hạn.</Text>}
    </View>)}
    <Button secondary title="Cập nhật hồ sơ và lịch hẹn" onPress={retry}/>
  </>;
}

function Appointments({client,rights,appId,submission,withdrawn,reload}:Props&{
  appId:string;submission:number;withdrawn:boolean;reload:()=>void;
}){
  const {value,failed,denied}=useRead(useCallback(
    ()=>review(client.session,appId,submission,withdrawn),[client,rights,appId,submission,withdrawn]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Hãy cập nhật quyền xem lịch hẹn.</Notice>;
  if(failed)return <Notice retry={reload}>Chưa đối chiếu được lịch hẹn với lần nộp mới nhất.</Notice>;
  if(!value)return <Loading label="Đang tải lịch hẹn…"/>;
  return <View style={ui.panel}>
    <Text style={ui.h2}>Tiến độ và lịch đối chiếu</Text>
    <Text style={ui.title}>{value.stage} · Lần nộp {submission}</Text>
    {!value.appointments.length&&<Text style={ui.body}>Chưa có lịch hẹn đối chiếu bản gốc.</Text>}
    {value.appointments.map(a=><View key={a.id}>
      <Text style={ui.title}>{a.current?'Lịch hiện tại':'Lịch sử'} · {dateTime(a.scheduledAt)}</Text>
      <Text style={ui.body}>{a.location}</Text>
      <Text style={ui.muted}>Lần nộp {a.submissionNumber} · {a.completed?'Đã đối chiếu':'Chưa ghi nhận đối chiếu'}</Text>
    </View>)}
  </View>;
}
