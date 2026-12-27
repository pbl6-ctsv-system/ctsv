import {useCallback,useEffect,useState} from 'react';
import {BackHandler,Keyboard,Pressable,ScrollView,StyleSheet,Text,TextInput,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {access} from '../auth/rights';
import {Button,Chevron,Loading,Notice,ScreenHeader,colors,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {getClass,listClasses,currentRoster,type ClassItem,type ClassStatus} from './classes';
import {confirmation,filters,signing} from './progress';
import {semester} from './ballot';

type Reader=ScreenProps['client']['session'];
function Meter({item}:{item:ClassItem}){
  const {percent}=confirmation(item);
  if(percent===null)return null;
  return <View style={ui.row}>
    <View accessibilityRole="progressbar" accessibilityLabel="Tỉ lệ sinh viên đã xác nhận"
      accessibilityValue={{min:0,max:item.studentCount,now:item.selfConfirmedCount}} style={s.track}>
      <View style={[s.fill,{width:`${100*item.selfConfirmedCount/item.studentCount}%`}]}/>
    </View>
    <Text style={s.percent}>{percent}%</Text>
  </View>;
}

function Handover({item}:{item:ClassItem}){
  const h=item.handover;
  if(!item.scoreVisible)return <Text style={ui.muted}>Thông tin hồ sơ sẽ có từ khi bắt đầu chấm lớp.</Text>;
  if(!h)return <Text style={ui.muted}>Chưa có thông tin bàn giao.</Text>;
  return <View style={{gap:6}}>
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
  const [showFilters,toggle]=useState(false);
  const choices=filters(item.scoreVisible);
  const run=()=>{Keyboard.dismiss();go(0);search(input.trim())};
  const rows=useRead(useCallback(()=>currentRoster(session,item,status,keyword,page),[session,item,status,keyword,page]));
  useEffect(()=>{if(rows.denied)lost()},[rows.denied,lost]);
  const value=rows.value;
  return <>
    <View style={ui.row}>
      <TextInput value={input} onChangeText={type} maxLength={200} onSubmitEditing={run} returnKeyType="search"
        autoCorrect={false} accessibilityLabel="Tìm theo tên hoặc MSSV" placeholder="Tên hoặc MSSV" placeholderTextColor={colors.muted}
        style={[ui.grow,ui.body,s.search]}/>
      <Pressable accessibilityRole="button" onPress={run} style={s.link}><Text style={s.blue}>Tìm</Text></Pressable>
    </View>
    <View style={[ui.row,{flexWrap:'wrap',rowGap:0}]}>
      <Pressable accessibilityRole="button" accessibilityState={{expanded:showFilters}} onPress={()=>toggle(!showFilters)} style={[s.link,{flexDirection:'row',gap:6}]}>
        <Text style={s.blue}>{choices.find(([key])=>key===status)?.[1]}</Text><Chevron expanded={showFilters}/>
      </Pressable>
      {!!(keyword||status!=='ALL')&&<Pressable accessibilityRole="button" style={s.link} onPress={()=>{go(0);type('');search('');filter('ALL');toggle(false)}}>
        <Text style={ui.muted}>Xóa bộ lọc</Text>
      </Pressable>}
      {value&&<Text style={[ui.muted,{marginLeft:'auto'}]}>{value.page.totalElements} sinh viên</Text>}
    </View>
    {showFilters&&<View style={s.choices}>{choices.map(([key,label])=>
      <Pressable key={key} accessibilityRole="button" accessibilityState={{selected:key===status}}
        style={[s.chip,key===status&&s.selected]} onPress={()=>{go(0);filter(key);toggle(false)}}>
        <Text style={key===status?s.blue:ui.body}>{label}</Text>
      </Pressable>)}</View>}
    {rows.failed?<Notice retry={rows.retry}>Không tải được tiến độ. Hãy kiểm tra quyền trên lớp.</Notice>:!value?<Loading/>:<>

      {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn sinh viên.':keyword||status!=='ALL'?'Không có sinh viên phù hợp.':'Lớp chưa có sinh viên.'}</Text>}
      {!!value.items.length&&<View style={[ui.panel,{gap:0,paddingVertical:0}]}>
        {value.items.map((row,index)=><View key={row.ballotId} style={[s.student,index>0&&s.divider]}>
          <Text style={ui.title}>{row.studentName||'Chưa có họ tên'}</Text>
          <View style={[ui.row,{flexWrap:'wrap',rowGap:2}]}>
            <Text style={ui.muted}>{row.studentCode||'Chưa có mã sinh viên'}</Text>
            <Text style={[ui.muted,{marginLeft:'auto',color:row.selfConfirmed?colors.green:'#925100'}]}>
              {row.selfConfirmed?'Đã xác nhận':'Chưa xác nhận'}
            </Text>
          </View>
          {row.extendedDeadline&&<Text style={ui.muted}>Hạn bổ sung · {dateTime(row.effectiveSelfDeadline)}</Text>}
          {item.scoreVisible&&row.classScored!==null&&<Text style={ui.muted}>{row.classScored?'Lớp đã lưu điểm':'Lớp chưa lưu điểm'}</Text>}
        </View>)}
      </View>}
      {page>0&&!value.items.length?<Button title="Về trang đầu" onPress={()=>go(0)}/>:value.page.totalPages>1&&<View style={ui.row}>
        <Button title="Trước" secondary disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.body}>{page+1} / {value.page.totalPages}</Text>
        <Button title="Sau" secondary disabled={page+1>=value.page.totalPages} onPress={()=>go(page+1)}/>
      </View>}
    </>}
  </>;
}

function Overview({session,id,history,lost}:{session:Reader;id:string;history:boolean;lost:()=>void}){
  const [expanded,toggle]=useState(false);
  const {value:item,failed,retry,denied}=useRead(useCallback(()=>getClass(session,id),[session,id]));
  useEffect(()=>{if(denied)lost()},[denied,lost]);
  if(failed||item&&history&&item.roundStatus!=='PUBLISHED')return <Notice retry={retry}>Chưa xác minh được quyền xem lớp này.</Notice>;
  if(!item)return <Loading/>;
  return <>
    <View style={[ui.panel,{gap:8}]}>
      <View style={ui.row}>
        <Text style={[ui.h2,ui.grow]}>{item.className||item.classCode||'Lớp phụ trách'}</Text>
        <Pressable accessibilityRole="button" accessibilityLabel="Cập nhật tiến độ" onPress={retry} style={s.link}><Text style={s.blue}>Cập nhật</Text></Pressable>
      </View>
      <Text style={ui.muted}>{item.roundName}</Text>
      <View style={ui.rule}/>
      <View style={[ui.row,{alignItems:'flex-start',gap:4}]}>
        {[['Sĩ số',item.studentCount],['Đã xác nhận',item.selfConfirmedCount],['Chưa xác nhận',confirmation(item).remaining]].map(([label,n])=>
          <View key={label} style={ui.grow}><Text style={s.count}>{n}</Text><Text style={s.caption}>{label}</Text></View>)}
      </View>
      <Meter item={item}/>
      <Pressable accessibilityRole="button" accessibilityState={{expanded}} onPress={()=>toggle(!expanded)} style={[ui.row,s.divider,{minHeight:48}]}>
        <Text style={[s.blue,ui.grow]}>Thời hạn và hồ sơ lớp</Text><Chevron expanded={expanded}/>
      </Pressable>
      {expanded&&<>
        <Text style={ui.muted}>Hạn chung · {dateTime(item.commonSelfDeadline)}</Text>
        <Text style={ui.body}>Chấm lớp từ {dateTime(item.classStartAt)} đến {dateTime(item.classDeadline)}</Text>
        {item.scoreVisible&&<>
          {item.classScoredCount!==null&&<Text style={ui.body}>Lớp đã lưu · {item.classScoredCount} phiếu</Text>}
          {item.blockerCount!==null&&<Text style={ui.body}>Chặn chốt · {item.blockerCount} phiếu</Text>}
          <Text style={ui.title}>{item.classLockedAt?'Đã chốt lớp · '+dateTime(item.classLockedAt):'Chưa chốt lớp'}</Text>
        </>}
        {item.publishedAt&&<Text style={ui.title}>Đã công bố · {dateTime(item.publishedAt)}</Text>}
        <Handover item={item}/>
      </>}
    </View>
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
    {!history&&<View style={s.tabs}>{['Hiện hành','Lịch sử'].map((label,i)=>
      <Pressable key={label} accessibilityRole="tab" accessibilityState={{selected:past===!!i}}
        style={[s.tab,past===!!i&&s.current]} onPress={()=>{select(!!i);pickYear('');pickHalf('')}}>
        <Text style={past===!!i?s.blue:ui.muted}>{label}</Text>
      </Pressable>)}</View>}
    {history&&<Text style={ui.title}>Chỉ xem lịch sử</Text>}
    {past&&!!value?.length&&<>
      <View style={s.choices}>{years.map(y=><Button key={y} title={y} secondary={year!==y} onPress={()=>pickYear(year===y?'':y)}/>)}</View>
      <View style={ui.row}>{['I','II'].map(h=><Button key={h} title={'Kỳ '+h} secondary={half!==h} onPress={()=>pickHalf(half===h?'':h)}/>)}</View>
    </>}
    {failed?<Notice retry={retry}>Không tải được danh sách lớp.</Notice>:!rows?<Loading/>:!rows.length?
      <Text style={ui.muted}>{year||half?'Không có lớp phù hợp.':'Chưa có lớp được giao trong mục này.'}</Text>:
      rows.map(item=><Pressable key={item.classRoundId} accessibilityRole="button" onPress={()=>open(item.classRoundId)}
        style={({pressed})=>[ui.panel,pressed&&ui.pressed]}>
        <Text style={[ui.h2,{color:colors.blue}]}>{item.className||item.classCode||'Lớp phụ trách'}  ›</Text>
        <Text style={ui.body}>{item.roundName}</Text>
        <Text style={ui.muted}>{item.selfConfirmedCount}/{item.studentCount} đã xác nhận</Text>
        <Meter item={item}/>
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
    <ScrollView style={{display:id?'none':'flex'}} contentContainerStyle={[ui.page,s.page]}>
      <ScreenHeader title="Lớp phụ trách" backLabel="Trang chủ" back={back}/>
      {revision>0&&!id&&<Text style={ui.muted}>Phạm vi hoặc trạng thái lớp đã thay đổi. Danh sách đã được tải lại.</Text>}
      <ClassesList key={revision} session={client.session} history={mode==='HISTORY_ONLY'} open={open}/>
    </ScrollView>
    {!!id&&<ScrollView contentContainerStyle={[ui.page,s.page]} keyboardShouldPersistTaps="handled">
      <ScreenHeader title="Tiến độ sinh viên" backLabel="Danh sách lớp" back={()=>open('')}/>
      <Overview session={client.session} id={id} history={mode==='HISTORY_ONLY'} lost={lost}/>
    </ScrollView>}
  </>;
}

const s=StyleSheet.create({
  page:{paddingTop:6,gap:10},
  tabs:{flexDirection:'row',backgroundColor:'#E4EAF1',borderRadius:14,padding:3},
  tab:{flex:1,minHeight:48,alignItems:'center',justifyContent:'center',borderRadius:11},
  current:{backgroundColor:'white',elevation:1},
  choices:{flexDirection:'row',flexWrap:'wrap',gap:6},
  chip:{minHeight:48,paddingHorizontal:12,justifyContent:'center',borderRadius:12,backgroundColor:'white'},
  selected:{backgroundColor:'#E0ECFD'},
  track:{flex:1,height:7,backgroundColor:'#E4EAF1',borderRadius:4,overflow:'hidden'},
  fill:{height:'100%',backgroundColor:colors.blue,borderRadius:4},
  percent:{...ui.title,color:colors.blue,fontVariant:['tabular-nums']},
  count:{...ui.h2,fontSize:22,textAlign:'center',fontVariant:['tabular-nums']},
  caption:{...ui.muted,textAlign:'center',fontSize:13,lineHeight:18},
  link:{minWidth:48,minHeight:48,justifyContent:'center',alignItems:'center'},
  blue:{...ui.title,color:colors.blue},
  search:{backgroundColor:'white',borderRadius:13,paddingHorizontal:14,paddingVertical:10,minHeight:48},
  student:{paddingVertical:12,gap:4},
  divider:{borderTopWidth:StyleSheet.hairlineWidth,borderColor:'#C6D2DF'},
});
