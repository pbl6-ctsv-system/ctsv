import {useCallback,useEffect,useState} from 'react';
import {BackHandler,Pressable,ScrollView,Text,TextInput,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {access} from '../auth/rights';
import {Button,Loading,Notice,colors,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {getClass,listClasses,currentRoster,type ClassItem,type ClassStatus} from './classes';
import {filters,signing} from './progress';
import {semester} from './ballot';

type Reader=ScreenProps['client']['session'];
function Handover({item}:{item:ClassItem}){
  const h=item.handover;
  if(!item.scoreVisible)return <Text style={ui.muted}>Thông tin hồ sơ sẽ có từ khi bắt đầu chấm lớp.</Text>;
  if(!h)return <Text style={ui.muted}>Chưa có thông tin bàn giao.</Text>;
  return <View style={ui.panel}>
    <Text style={ui.h2}>Hồ sơ lớp</Text>
    <Text style={ui.body}>Lập hồ sơ · {h.dossierCreatedAt?dateTime(h.dossierCreatedAt):'Chưa lập'}</Text>
    <Text style={ui.body}>Gửi khoa · {h.submittedAt?dateTime(h.submittedAt):'Chưa gửi'}</Text>
    <Text style={ui.body}>Khoa ký · {h.facultySignedAt?dateTime(h.facultySignedAt):'Chưa ký'}</Text>
    {!!h.dossierCreatedAt&&<>
      <View style={ui.rule}/><Text style={ui.title}>Biên bản</Text>
      <Text style={ui.body}>Lớp trưởng · {signing(h.leaderMinutes)}</Text>
      <Text style={ui.body}>GVCN · {signing(h.advisorMinutes)}</Text>
      <Text style={ui.title}>Bảng tổng hợp</Text>
      <Text style={ui.body}>Lớp trưởng · {signing(h.leaderSummary)}</Text>
      <Text style={ui.body}>GVCN · {signing(h.advisorSummary)}</Text>
    </>}
  </View>;
}

function Students({item,session,lost}:{item:ClassItem;session:Reader;lost:()=>void}){
  const [input,type]=useState('');
  const [keyword,search]=useState('');
  const [page,go]=useState(0);
  const [status,filter]=useState<ClassStatus>('ALL');
  const run=()=>{go(0);search(input.trim())};
  const rows=useRead(useCallback(()=>currentRoster(session,item,status,keyword,page),[session,item,status,keyword,page]));
  useEffect(()=>{if(rows.denied)lost()},[rows.denied,lost]);
  const value=rows.value;
  return <>
    <Text style={ui.h2}>Tiến độ sinh viên</Text>
    <View style={ui.row}>
      <TextInput value={input} onChangeText={type} maxLength={200} onSubmitEditing={run} returnKeyType="search"
        autoCorrect={false} accessibilityLabel="Tìm theo tên hoặc MSSV" placeholder="Tên hoặc MSSV" placeholderTextColor={colors.muted}
        style={[ui.grow,ui.panel,ui.body,{paddingVertical:11,minHeight:48}]}/>
      <Button title="Tìm" onPress={run}/>
    </View>
    <ScrollView horizontal contentContainerStyle={{gap:7}}>{filters(item.scoreVisible).map(([key,label])=>
      <Button key={key} title={label} secondary={key!==status} onPress={()=>{go(0);filter(key)}}/>)}</ScrollView>
    {(keyword||status!=='ALL')&&<Button title="Xóa bộ lọc" secondary onPress={()=>{go(0);type('');search('');filter('ALL')}}/>}
    {rows.failed?<Notice retry={rows.retry}>Không tải được tiến độ. Hãy kiểm tra quyền trên lớp.</Notice>:!value?<Loading/>:<>
      <Text style={ui.muted}>{value.page.totalElements} sinh viên</Text>
      {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn sinh viên.':keyword||status!=='ALL'?'Không có sinh viên phù hợp.':'Lớp chưa có sinh viên.'}</Text>}
      {value.items.map(row=><View key={row.ballotId} style={ui.panel}>
        <Text style={ui.title}>{row.studentName||'Chưa có họ tên'}</Text>
        <Text style={ui.muted}>{row.studentCode||'Chưa có mã sinh viên'}</Text>
        <Text style={[ui.body,{color:row.selfConfirmed?colors.green:colors.ink}]}>{row.selfConfirmed?'Đã xác nhận':'Chưa xác nhận'}</Text>
        {row.extendedDeadline&&<Text style={ui.muted}>Hạn bổ sung · {dateTime(row.effectiveSelfDeadline)}</Text>}
        {item.scoreVisible&&row.classScored!==null&&<Text style={ui.body}>{row.classScored?'Lớp đã lưu điểm':'Lớp chưa lưu điểm'}</Text>}
      </View>)}
      {page>0&&!value.items.length?<Button title="Về trang đầu" onPress={()=>go(0)}/>:value.page.totalPages>1&&<View style={ui.row}>
        <Button title="Trước" secondary disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.body}>{page+1} / {value.page.totalPages}</Text>
        <Button title="Sau" secondary disabled={page+1>=value.page.totalPages} onPress={()=>go(page+1)}/>
      </View>}
    </>}
  </>;
}

function Overview({session,id,history,lost}:{session:Reader;id:string;history:boolean;lost:()=>void}){
  const {value:item,failed,retry,denied}=useRead(useCallback(()=>getClass(session,id),[session,id]));
  useEffect(()=>{if(denied)lost()},[denied,lost]);
  if(failed||item&&history&&item.roundStatus!=='PUBLISHED')return <Notice retry={retry}>Chưa xác minh được quyền xem lớp này.</Notice>;
  if(!item)return <Loading/>;
  return <>
    <Text style={ui.h1}>{item.className||item.classCode||'Lớp phụ trách'}</Text>
    <Text style={ui.body}>{item.roundName}</Text>
    <View style={ui.panel}>
      <Text style={ui.title}>{item.selfConfirmedCount} / {item.studentCount} sinh viên đã xác nhận</Text>
      <Text style={ui.muted}>Hạn chung · {dateTime(item.commonSelfDeadline)}</Text>
      <Text style={ui.body}>Chấm lớp từ {dateTime(item.classStartAt)} đến {dateTime(item.classDeadline)}</Text>
      {item.scoreVisible&&<>
        {item.classScoredCount!==null&&<Text style={ui.body}>Lớp đã lưu · {item.classScoredCount} phiếu</Text>}
        {item.blockerCount!==null&&<Text style={ui.body}>Chặn chốt · {item.blockerCount} phiếu</Text>}
        <Text style={ui.title}>{item.classLockedAt?'Đã chốt lớp · '+dateTime(item.classLockedAt):'Chưa chốt lớp'}</Text>
      </>}
      {item.publishedAt&&<Text style={ui.title}>Đã công bố · {dateTime(item.publishedAt)}</Text>}
    </View>
    <Handover item={item}/><Button title="Cập nhật tiến độ" secondary onPress={retry}/>
    <Students item={item} session={session} lost={lost}/>
  </>;
}

function ClassesList({session,history,open}:{session:Reader;history:boolean;open:(id:string)=>void}){
  const [past,select]=useState(history);
  const [year,pickYear]=useState('');
  const [half,pickHalf]=useState('');
  const {value,failed,retry}=useRead(useCallback(()=>listClasses(session,past?'HISTORY':'ACTIVE'),[session,past]));
  const years=[...new Set(value?.map(row=>semester(row.semesterCode).year))];
  const rows=value?.filter(row=>(!year||semester(row.semesterCode).year===year)&&(!half||semester(row.semesterCode).half===half));
  return <>
    <Text style={ui.h1}>Lớp phụ trách</Text>
    {!history&&<View style={ui.row}>{['Hiện hành','Lịch sử'].map((label,i)=><Button title={label} key={label} secondary={past!==!!i}
      onPress={()=>{select(!!i);pickYear('');pickHalf('')}}/>)}</View>}
    {history&&<Text style={ui.title}>Chỉ xem lịch sử</Text>}
    {past&&!!value?.length&&<>
      <ScrollView horizontal contentContainerStyle={{gap:8}}>{years.map(y=><Button key={y} title={y} secondary={year!==y} onPress={()=>pickYear(year===y?'':y)}/>)}</ScrollView>
      <View style={ui.row}>{['I','II'].map(h=><Button key={h} title={'Kỳ '+h} secondary={half!==h} onPress={()=>pickHalf(half===h?'':h)}/>)}</View>
    </>}
    {failed?<Notice retry={retry}>Không tải được danh sách lớp.</Notice>:!rows?<Loading/>:!rows.length?
      <Text style={ui.muted}>{year||half?'Không có lớp phù hợp.':'Chưa có lớp được giao trong mục này.'}</Text>:
      rows.map(item=><Pressable key={item.classRoundId} accessibilityRole="button" onPress={()=>open(item.classRoundId)}
        style={({pressed})=>[ui.panel,pressed&&ui.pressed]}>
        <Text style={[ui.h2,{color:colors.blue}]}>{item.className||item.classCode||'Lớp phụ trách'}  ›</Text>
        <Text style={ui.body}>{item.roundName}</Text>
        <Text style={ui.muted}>{item.selfConfirmedCount}/{item.studentCount} đã xác nhận</Text>
      </Pressable>)}
  </>;
}

export function ClassesScreen(props:ScreenProps){
  const [source,replace]=useState(props.rights);
  useEffect(()=>replace(props.rights),[props.rights]);
  return source===props.rights?<AssignedClasses {...props}/>:<Loading/>;
}

function AssignedClasses({client,rights,back}:ScreenProps){
  const [id,open]=useState('');
  const [revision,reload]=useState(0);
  const lost=useCallback(()=>{open('');reload(n=>n+1)},[]);
  const mode=access(rights,'DRL','LOP','drl.class.read');
  useEffect(()=>{
    if(!id)return;
    const sub=BackHandler.addEventListener('hardwareBackPress',()=>{open('');return true});
    return ()=>sub.remove();
  },[id]);
  if(mode!=='ACTIVE'&&mode!=='HISTORY_ONLY')return <Notice>Không có quyền xem lớp.</Notice>;
  return <>
    <ScrollView style={{display:id?'none':'flex'}} contentContainerStyle={ui.page}>
      <Button title="‹  Trang chủ" secondary onPress={back}/>
      {revision>0&&!id&&<Text style={ui.muted}>Phạm vi hoặc trạng thái lớp đã thay đổi. Danh sách đã được tải lại.</Text>}
      <ClassesList key={revision} session={client.session} history={mode==='HISTORY_ONLY'} open={open}/>
    </ScrollView>
    {!!id&&<ScrollView contentContainerStyle={ui.page} keyboardShouldPersistTaps="handled">
      <Button title="‹  Danh sách lớp" secondary onPress={()=>open('')}/>
      <Overview session={client.session} id={id} history={mode==='HISTORY_ONLY'} lost={lost}/>
    </ScrollView>}
  </>;
}
