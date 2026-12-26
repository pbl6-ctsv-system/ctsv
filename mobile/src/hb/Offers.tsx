import {useCallback,useState} from 'react';
import {Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,colors,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {offers,offerDetail} from './offers-data';

type Props=Omit<ScreenProps,'back'>;
type Summary=Awaited<ReturnType<typeof offers>>['items'][number];

function Overview({item}:{item:Summary}){
  return <>
    <Text style={ui.muted}>{item.sponsorName} · {item.academicYear}</Text>
    <Text style={ui.h2}>{item.title}</Text>
    <Text style={[ui.title,{color:colors.blue}]}>{Number(item.awardAmount).toLocaleString('vi-VN')} đồng / sinh viên</Text>
    <Text style={[ui.title,{color:item.accepting?colors.green:colors.muted}]}>
      {item.accepting?'Đang nhận hồ sơ':'Chưa mở hoặc đã hết hạn'}
    </Text>
    <Text style={ui.body}>Mở nhận · {dateTime(item.opensAt)}{ '\n' }Hạn nộp · {dateTime(item.closesAt)}</Text>
  </>;
}

export function Offers(props:Props){
  const [page,go]=useState(0);
  const [selected,select]=useState<string>();
  if(selected)return <>
    <Button secondary title="‹  Danh sách thông báo" onPress={()=>select(undefined)}/>
    <Detail {...props} id={selected}/>
  </>;
  return <List {...props} page={page} go={go} select={select}/>;
}

function List({client,rights,page,go,select}:Props&{page:number;go:(page:number)=>void;select:(id:string)=>void}){
  const {value,failed,denied,retry}=useRead(useCallback(
    ()=>offers(client.session,page),[client,rights,page]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Không xác minh được quyền xem thông báo học bổng.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được thông báo học bổng tài trợ.</Notice>;
  if(!value)return <Loading/>;
  return <>
    {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn thông báo.':'Chưa có thông báo học bổng tài trợ.'}</Text>}
    {value.items.map(item=><View key={item.id} style={ui.panel}>
      <Overview item={item}/>
      <Button title="Xem thông báo" secondary onPress={()=>select(item.id)}/>
    </View>)}
    {page>0&&!value.items.length?<Button secondary title="Về trang đầu" onPress={()=>go(0)}/>:
      value.pages>1&&<View style={ui.row}>
        <Button title="Trước" secondary disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.body}>{page+1} / {value.pages}</Text>
        <Button title="Sau" secondary disabled={page+1>=value.pages||page>=5000} onPress={()=>go(page+1)}/>
      </View>}
    <Button secondary title="Cập nhật thông báo" onPress={retry}/>
  </>;
}

function Detail({client,rights,id}:Props&{id:string}){
  const {value,failed,denied,retry}=useRead(useCallback(
    ()=>offerDetail(client.session,id),[client,rights,id]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Thông báo đã ẩn hoặc bạn không còn quyền xem.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được nội dung thông báo.</Notice>;
  if(!value)return <Loading/>;
  return <>
    <View style={ui.panel}>
      <Overview item={value}/>
      <View style={ui.rule}/>
      <Text style={ui.body} selectable>{value.content}</Text>
      <Text style={ui.title}>Điều kiện nhận học bổng</Text>
      <Text style={ui.body} selectable>{value.conditions}</Text>
    </View>
    <View style={ui.panel}>
      <Text style={ui.title}>{value.formName} · Phiên bản {value.version}</Text>
      {value.fields.map((field,index)=><Text key={index} style={ui.body}>
        {index+1}. {field.label}{field.required?' (bắt buộc)':''}
      </Text>)}
      <Text style={ui.muted}>Đăng ký trên cổng web CTSV khi đợt đang nhận hồ sơ.</Text>
    </View>
    <Button secondary title="Cập nhật nội dung" onPress={retry}/>
  </>;
}
