import {useCallback,useState} from 'react';
import {Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,colors,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {feed,roundDetail} from './notices-data';

type Props=Omit<ScreenProps,'back'>;
const statuses={open:'Đã mở',closed:'Đã đóng',completed:'Đã hoàn tất'};

function RoundInfo({client,rights,id}:{id:string}&Props){
  const {value,denied,failed,retry}=useRead(useCallback(
    ()=>roundDetail(client.session,id),[client,rights,id]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Đợt không còn khả dụng. Hãy cập nhật quyền truy cập.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được chi tiết đợt.</Notice>;
  if(!value)return <Loading/>;
  return <>
    <View style={ui.rule}/>
    <Text style={ui.body}>{value.description?.trim()||'Đợt này chưa có mô tả.'}</Text>
    <Text style={ui.muted}>Số phiên bản chính sách áp dụng · {value.policyVersions.length}</Text>
    {value.reviewDeadline&&<Text style={ui.body}>Hạn rà soát · {dateTime(value.reviewDeadline)}</Text>}
  </>;
}

export function Notices({client,rights,inbox}:Props&{inbox:boolean}){
  const [page,setPage]=useState(0);
  const [expanded,expand]=useState<string>();
  const {value,denied,failed,retry}=useRead(useCallback(
    ()=>feed(client.session,inbox,page),[client,rights,inbox,page]));
  function go(index:number){
    expand(undefined);
    setPage(index);
  }
  if(denied)return <Notice retry={()=>void client.access.load()}>Không thể xem danh sách. Hãy cập nhật quyền truy cập.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được danh sách. Hãy kiểm tra kết nối và thử lại.</Notice>;
  if(!value)return <Loading/>;
  return <>
    {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn dữ liệu.':inbox?
      'Chưa có thông báo miễn giảm học phí.':'Chưa có đợt tiếp nhận.'}</Text>}
    {value.items.map(item=>'status' in item?
      <View key={item.id} style={ui.panel}>
        <Text style={ui.muted}>{item.code} · {statuses[item.status]}</Text>
        <Text style={ui.h2}>{item.name}</Text>
        {item.opensAt&&<Text style={ui.body}>Mở đợt · {dateTime(item.opensAt)}</Text>}
        {item.submissionDeadline&&<Text style={ui.title}>Hạn nộp · {dateTime(item.submissionDeadline)}</Text>}
        {expanded===item.id&&<RoundInfo client={client} rights={rights} id={item.id}/>}
        <Button secondary title={expanded===item.id?'Thu gọn':'Chi tiết đợt'}
          onPress={()=>expand(expanded===item.id?undefined:item.id)}/>
      </View>:
      <View key={item.id} style={ui.panel}>
        <Text style={[ui.muted,!item.readAt&&{color:colors.blue}]}>
          {item.readAt?'Đã đọc':'Chưa đọc'}{item.important?' · Quan trọng':''}
        </Text>
        <Text style={ui.title}>{item.title||'Thông báo miễn giảm học phí'}</Text>
        {(item.publishedAt||item.createdAt)&&<Text style={ui.muted}>{dateTime(item.publishedAt||item.createdAt||'')}</Text>}
        {!!item.content&&<Text style={ui.body}>{item.content}</Text>}
        {item.deadline&&<Text style={ui.title}>Hạn xử lý · {dateTime(item.deadline)}</Text>}
      </View>)}
    {page>0&&!value.items.length?<Button title="Về trang đầu" onPress={()=>go(0)}/>:
      value.pages>1&&<View style={ui.row}>
        <Button secondary title="Trước" disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.body}>{page+1} / {value.pages}</Text>
        <Button secondary title="Sau" disabled={!value.hasMore} onPress={()=>go(page+1)}/>
      </View>}
    <Button title="Cập nhật danh sách" secondary onPress={()=>{expand(undefined);retry()}}/>
  </>;
}
