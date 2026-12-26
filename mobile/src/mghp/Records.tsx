import {useCallback,useState} from 'react';
import {Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {records,recordDetail,supplement,type Request} from './records-data';

type Props=Omit<ScreenProps,'back'>;
const recordStates=new Map(Object.entries({
  submitted:'Đã nộp',processing:'Đang xử lý',rejected:'Bị từ chối',withdrawn:'Đã rút',
  approved:'Hồ sơ đã duyệt',supplementing:'Cần bổ sung',
}));
const states=new Map(Object.entries({
  open:'Chờ bổ sung',responded:'Đã phản hồi',completed:'Đã xử lý',expired:'Quá hạn',cancelled:'Đã hủy',
}));
const types=new Map(Object.entries({
  document:'Giấy tờ',declaration:'Thông tin kê khai',semester:'Học kỳ',evaluation:'Đánh giá',general:'Yêu cầu chung',
}));

export function Records({client,rights}:Props){
  const [page,go]=useState(0);
  const [key,select]=useState<string>();
  if(key)return <>
    <Button secondary title="‹  Danh sách hồ sơ" onPress={()=>select(undefined)}/>
    <Details client={client} rights={rights} recordId={key}/>
  </>;
  return <List client={client} rights={rights} page={page} go={go} select={select}/>;
}

function List({client,rights,page,go,select}:Props&{page:number;go:(page:number)=>void;select:(key:string)=>void}){
  const {value,failed,denied,retry}=useRead(useCallback(
    ()=>records(client.session,rights.identity.studentId??'',page),[client,rights,page]));
  if(denied)return <Notice retry={()=>void client.access.load()}>Không xác minh được quyền xem hồ sơ.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được danh sách hồ sơ.</Notice>;
  if(!value)return <Loading/>;
  return <>
    {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn hồ sơ.':'Bạn chưa có hồ sơ miễn giảm học phí.'}</Text>}
    {value.items.map(row=><View style={ui.panel} key={row.id}>
      <Text style={ui.title}>{row.code}</Text>
      <Text style={ui.body}>{recordStates.get(row.status??'')??'Chưa xác định trạng thái'}</Text>
      {row.submittedAt&&<Text style={ui.muted}>Ngày nộp · {dateTime(row.submittedAt)}</Text>}
      <Button secondary title="Xem hồ sơ" onPress={()=>select(row.id)}/>
    </View>)}
    {page>0&&!value.items.length?<Button secondary title="Về trang đầu" onPress={()=>go(0)}/>:
      value.totalElements>value.size&&<View style={ui.row}>
        <Button secondary title="Trước" disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.body}>{page+1} / {Math.ceil(value.totalElements/value.size)}</Text>
        <Button secondary title="Sau" disabled={(page+1)*value.size>=value.totalElements} onPress={()=>go(page+1)}/>
      </View>}
    <Button secondary title="Cập nhật hồ sơ" onPress={retry}/>
  </>;
}

function Details({client,rights,recordId}:Props&{recordId:string}){
  const {value,failed,denied,retry}=useRead(useCallback(
    ()=>recordDetail(client.session,rights.identity.studentId??'',recordId),[client,rights,recordId]));
  if(denied)return <Notice>Hồ sơ không còn khả dụng. Hãy quay lại danh sách.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được chi tiết hồ sơ.</Notice>;
  if(!value)return <Loading/>;
  return <>
    <View style={ui.panel}>
      <Text style={ui.h2}>{value.code}</Text>
      <Text style={ui.title}>{value.policyName}</Text>
      <Text style={ui.muted}>{value.roundName} · {value.semesterName}</Text>
      <Text style={ui.body}>{recordStates.get(value.status??'')??'Chưa xác định trạng thái'}</Text>
      {value.status==='rejected'&&!!value.rejectionReason&&<Text style={ui.body}>Lý do · {value.rejectionReason}</Text>}
    </View>
    <Text style={ui.h2}>Yêu cầu bổ sung</Text>
    {!value.supplementRequests.length&&<Text style={ui.body}>Chưa có yêu cầu bổ sung.</Text>}
    {value.supplementRequests.map(request=><RequestCard key={request.id} client={client} rights={rights}
      recordId={recordId} request={request} requirements={value.documentRequirements}/>)}
    <Text style={ui.h2}>Lịch sử nộp</Text>
    {value.submittedVersions.map(v=><View key={v.id} style={ui.panel}>
      <Text style={ui.title}>{v.evidenceContextId?'Cập nhật minh chứng':'Phiên bản '+v.revision} · {v.documents.length} giấy tờ</Text>
      <Text style={ui.muted}>{dateTime(v.submittedAt)}</Text>
    </View>)}
    <Button secondary title="Cập nhật chi tiết" onPress={retry}/>
  </>;
}

type RequestProps=Props&{recordId:string;request:Request;requirements:{id:string;name:string}[]};
function RequestCard(props:RequestProps){
  const [open,toggle]=useState(false);
  const {request}=props;
  return <View style={ui.panel}>
    <Text style={ui.title}>{request.evidenceContextId?'Cập nhật minh chứng sau công bố':'Vòng '+request.roundNumber}</Text>
    {open?<Items {...props}/>:<>
      <Text style={ui.body}>{states.get(request.status)??'Chưa xác định trạng thái'} · {request.reason}</Text>
      {request.deadline&&<Text style={ui.muted}>Hạn · {dateTime(request.deadline)}</Text>}
    </>}
    {request.evidenceContextId?<Text style={ui.muted}>Xem trong mục bổ sung giấy tờ.</Text>:
      <Button secondary title={open?'Thu gọn':'Xem yêu cầu'} onPress={()=>toggle(!open)}/>}
  </View>;
}

function Items({client,rights,recordId,request,requirements}:RequestProps){
  const {value,failed,denied,retry}=useRead(useCallback(
    ()=>supplement(client.session,recordId,request),[client,rights,recordId,request]));
  if(denied)return <Notice>Yêu cầu không còn khả dụng. Hãy cập nhật hồ sơ.</Notice>;
  if(failed)return <Notice retry={retry}>Không tải được nội dung yêu cầu.</Notice>;
  if(!value)return <Loading/>;
  return <>
    <Text style={ui.body}>{states.get(value.status)??'Chưa xác định trạng thái'} · {value.reason}</Text>
    {value.deadline&&<Text style={ui.muted}>Hạn · {dateTime(value.deadline)}</Text>}
    {value.items.map(item=><View key={item.id}>
      <Text style={ui.title}>{requirements.find(r=>r.id===item.requirementId)?.name??types.get(item.type)??'Nội dung'}</Text>
      <Text style={ui.body}>{item.reason}</Text>
    </View>)}
  </>;
}
