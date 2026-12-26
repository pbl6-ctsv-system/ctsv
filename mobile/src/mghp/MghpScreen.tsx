import {useCallback,useState} from 'react';
import {ScrollView,Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {evidence,papers} from './evidence-data';
import {Benefits} from './Benefits';
import {Records} from './Records';
import {Notices} from './Notices';

type Props=Omit<ScreenProps,'back'>;
type Request=Awaited<ReturnType<typeof evidence>>['items'][number];

function Evidence({client,rights}:Props){
  const [page,go]=useState(0);
  const [selected,select]=useState<Request>();
  const list=useRead(useCallback(()=>evidence(client.session,page),[client,rights,page]));
  if(list.failed)return <Notice retry={list.retry}>Không tải được yêu cầu bổ sung giấy tờ.</Notice>;
  if(!list.value)return <Loading/>;
  if(selected)return <>
    <Button title="‹  Danh sách yêu cầu" secondary onPress={()=>{select(undefined);list.retry()}}/>
    <PaperDetails client={client} rights={rights} row={selected}/>
  </>;
  return <>
    {!list.value.items.length&&<Notice>Chưa có yêu cầu trên trang này.</Notice>}
    {list.value.items.map(row=><View key={row.id} style={ui.panel}>
      <Text style={ui.title}>{row.code} · {row.semester}</Text>
      <Text style={ui.body}>{row.label} · Hạn {dateTime(row.deadline)}</Text>
      <Text style={ui.body}>{row.reason}</Text>
      <Button title="Xem giấy tờ cần bổ sung" onPress={()=>select(row)}/>
    </View>)}
    {page>0&&<Button secondary title="Trang trước" onPress={()=>go(page-1)}/>}
    {(page+1)*20<list.value.total&&<Button secondary title="Trang sau" onPress={()=>go(page+1)}/>}
    <Button secondary title="Cập nhật yêu cầu" onPress={list.retry}/>
  </>;
}
function PaperDetails({client,rights,row}:Props&{row:Request}){
  const {value,failed,retry}=useRead(useCallback(()=>papers(client.session,row),[client,rights,row]));
  if(failed)return <Notice retry={retry}>Không thể mở yêu cầu này.</Notice>;
  if(!value)return <Loading/>;
  return <View style={ui.panel}>
    <Text style={ui.title}>{value.label} · Hạn {dateTime(value.deadline)}</Text>
    <Text style={ui.body}>{value.reason}</Text>
    {value.items.map((paper,i)=><View key={i}>
      <Text style={ui.title}>{paper.typeName}</Text>
      {!!paper.reason&&<Text style={ui.body}>{paper.reason}</Text>}
    </View>)}
    <Text style={ui.muted}>Bạn có thể phản hồi yêu cầu còn hạn trên cổng web CTSV.</Text>
  </View>;
}

const sections={records:'Hồ sơ của tôi',rounds:'Đợt tiếp nhận',evidence:'Bổ sung giấy tờ',benefits:'Quyền hưởng',results:'Kết quả MGHP',inbox:'Thông báo'};
type Section=keyof typeof sections;
export function MghpScreen({back,...props}:ScreenProps){
  const [section,open]=useState<Section>();
  return <ScrollView key={section??'menu'} contentContainerStyle={ui.page}>
    <Button title={section?'‹  Miễn giảm học phí':'‹  Trang chủ'} secondary onPress={()=>section?open(undefined):back()}/>
    <Text style={ui.h1}>{section?sections[section]:'Miễn giảm học phí'}</Text>
    {!section?<View style={ui.panel}>
      <Text style={ui.muted}>Tra cứu cá nhân · Nộp hồ sơ và bổ sung giấy tờ trên cổng web CTSV.</Text>
      {(Object.keys(sections) as Section[]).map(id=><Button key={id} title={sections[id]} secondary onPress={()=>open(id)}/>)}
    </View>:section==='records'?<Records {...props}/>:section==='evidence'?<Evidence {...props}/>:
      section==='rounds'||section==='inbox'?<Notices {...props} inbox={section==='inbox'}/>:
      <Benefits {...props} results={section==='results'}/>}
  </ScrollView>;
}
