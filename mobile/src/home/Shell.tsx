import {useCallback,useEffect,useState} from 'react';
import {useRead} from '../useRead';
import {scheduleAccess} from '../shcn/access';
import {ScheduleScreen} from '../shcn/ScheduleScreen';
import {MghpScreen} from '../mghp/MghpScreen';
import {BackHandler,Image,Pressable,RefreshControl,ScrollView,StyleSheet,Text,View} from 'react-native';
import type {client} from '../auth/client';
import type {Rights} from '../auth/rights';
import {Button,Loading,Notice,colors,dateTime,ui} from '../ui';
import {destinations,tasks,type Destination} from './model';
import {visibleRoute,backTarget,type Route} from './navigation';
import {Mark} from './Mark';
import {Personal} from '../drl/PersonalScreen';
import {ClassesScreen} from '../drl/ClassesScreen';

export type Services=NonNullable<typeof client>;
export type ScreenProps={client:Services;rights:Rights;back:()=>void};
type Props=Omit<ScreenProps,'back'>&{username:string;logout:()=>void};
const hues:Record<Destination,[string,string]>={
  personal:['#1456AA','#E4EFFD'],class:['#6440A0','#EFE9FB'],shcn:['#006858','#DCF5EF'],
  mghp:['#9A530D','#FFF0D8'],scholarship:['#8A426C','#F9E7F1']
};
const moduleLabels:Record<string,string>={DRL:'Điểm rèn luyện',SHCN:'Sinh hoạt chủ nhiệm',MGHP:'Miễn giảm học phí',HOC_BONG:'Học bổng'};

function Tasks({client,rights,open}:{client:Services;rights:Rights;open:(route:Route,id:string)=>void}){
  const [attempt,retry]=useState(0);
  const [state,set]=useState<{source?:Rights;items?:Awaited<ReturnType<typeof tasks>>;failed?:boolean}>({});
  useEffect(()=>{
    let current=true;
    set({});
    tasks(client.session,rights).then(items=>{if(current)set({items,source:rights})},()=>{if(current)set({failed:true,source:rights})});
    return ()=>{current=false};
  },[client,rights,attempt]);
  if(state.source!==rights)return <Loading/>;
  if(state.failed)return <Notice retry={()=>retry(n=>n+1)}>Chưa tải được việc cần làm.</Notice>;
  return <View style={ui.panel}>
    {!state.items?<Loading/>:!state.items.length?<Text style={ui.muted}>Hiện không có phiếu cần tự đánh giá.</Text>:
      state.items.map(item=><Pressable key={item.id} accessibilityRole="button" onPress={()=>open(item.destination,item.id)}
        style={({pressed})=>[ui.row,{minHeight:52},pressed&&ui.pressed]}>
        <View style={ui.grow}><Text style={ui.title}>{item.title}</Text>
          <Text style={ui.muted}>Hạn {dateTime(item.due)}</Text></View><Text style={s.arrow}>›</Text>
      </Pressable>)}
  </View>;
}

export function Shell({client,rights,username,logout}:Props){
  const [requested,open]=useState<Route>('home');
  const [ballot,setBallot]=useState<string>();
  const [refreshing,setRefreshing]=useState(false);
  const schedule=useRead(useCallback(()=>scheduleAccess(client.session,rights),[client,rights]));
  const links=destinations(rights,schedule.value===true);
  const route=visibleRoute(requested,links);
  const current=links.find(item=>item.id===route);
  const leader=links.some(item=>item.id==='class'&&!item.history);
  const degraded=rights.degradedModules.map(code=>moduleLabels[code]).filter(Boolean);
  const back=()=>{setBallot(undefined);open('home')};
  useEffect(()=>{if(requested!==route)open(route)},[requested,route]);
  useEffect(()=>{
    const sub=BackHandler.addEventListener('hardwareBackPress',()=>{
      const target=backTarget(route);
      if(!target)return false;
      back();
      return true;
    });
    return ()=>sub.remove();
  },[route]);
  async function refresh(){
    setRefreshing(true);
    try{await client.access.load()}finally{setRefreshing(false)}
  }

  if(route==='personal')return <Personal client={client} rights={rights} back={back} initialId={ballot}/>;
  if(route==='class')return <ClassesScreen client={client} rights={rights} back={back}/>;
  if(route==='shcn')return <ScheduleScreen client={client} rights={rights} back={back}/>;
  if(route==='mghp')return <MghpScreen client={client} rights={rights} back={back}/>;
  if(current)return <View style={ui.page}>
    <Button title="‹  Trang chủ" onPress={back} secondary/>
    <Text style={ui.h1}>{current.title}</Text>
    <Notice>Chức năng này chưa có trong bản thử nghiệm.</Notice>
  </View>;
  return <>
    <ScrollView key={route} style={ui.grow} contentContainerStyle={ui.page}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={refresh} colors={[colors.blue]}/>}>
      <View style={ui.row}>
        <Image source={require('../../assets/dut-logo.png')} style={{width:42,height:42}} resizeMode="contain"/>
        <View style={ui.grow}><Text style={s.brand}>Công tác sinh viên</Text><Text style={ui.muted}>Đại học Bách khoa · Đà Nẵng</Text></View>
      </View>
      {route==='home'?<>
        <View style={s.hero}>
          <View style={s.orbit}/><View style={[s.orbit,{right:-55,top:-15}]}/>
          <Text style={s.hello}>Xin chào,</Text>
          <Text style={s.name}>{username}</Text>
          <Text style={s.role}>{leader?'Sinh viên  ·  Lớp trưởng':'Sinh viên'}</Text>
        </View>
        {degraded.length>0&&<Notice retry={refresh}>Chưa tải được quyền truy cập {degraded.join(', ')}.</Notice>}
        <Text style={ui.h2}>Dịch vụ sinh viên</Text>
        {schedule.failed?<Notice retry={schedule.retry}>Chưa kiểm tra được quyền xem lịch sinh hoạt.</Notice>
          :schedule.value===undefined?<Loading label="Đang kiểm tra quyền xem lịch…"/>
          :links.length===0&&!degraded.length&&<Notice retry={refresh}>Tài khoản chưa có dịch vụ khả dụng.</Notice>}
        <View style={s.grid}>
          {links.map(item=><Pressable key={item.id} accessibilityRole="button" onPress={()=>open(item.id)}
            style={({pressed})=>[s.tile,pressed&&ui.pressed]}>
            <View style={[s.icon,{backgroundColor:hues[item.id][1]}]}><Mark id={item.id} color={hues[item.id][0]}/></View>
            <Text style={ui.title}>{item.title}</Text>
            {item.history&&<Text style={ui.muted}>Chỉ xem lịch sử</Text>}
          </Pressable>)}
        </View>
        {links.some(item=>item.id==='personal'&&!item.history)&&<>
          <Text style={ui.h2}>Việc cần làm</Text>
          <Tasks client={client} rights={rights} open={(route,id)=>{setBallot(id);open(route)}}/>
        </>}
      </>:<>
        <Text style={ui.h1}>Hồ sơ cá nhân</Text>
        <View style={ui.panel}>
          <Text style={ui.muted}>Tài khoản trường</Text><Text style={ui.title} selectable>{username}</Text>
          <View style={ui.rule}/><Text style={ui.muted}>Vai trò hiện tại</Text>
          <Text style={ui.title}>{leader?'Sinh viên, Lớp trưởng':'Sinh viên'}</Text>
        </View>
        <Button title="Cập nhật quyền truy cập" secondary disabled={refreshing} onPress={refresh}/>
        <Button title="Đăng xuất mọi thiết bị" danger onPress={logout}/>
      </>}
    </ScrollView>
    <View style={s.nav}>
      {(['home','profile'] as const).map(id=>{
        const active=route===id;
        const color=active?colors.blue:colors.muted;
        return <Pressable key={id} accessibilityRole="tab" accessibilityState={{selected:active}}
          onPress={()=>open(id)} style={s.tab}>
          <View style={[s.tabIcon,active&&{backgroundColor:'#E4EFFD'}]}><Mark id={id} color={color}/></View>
          <Text style={{color,fontSize:13,fontWeight:active?'700':'500'}}>{id==='home'?'Trang chủ':'Hồ sơ'}</Text>
        </Pressable>;
      })}
    </View>
  </>;
}
const s=StyleSheet.create({
  brand:{fontSize:17,fontWeight:'700',color:colors.ink},
  hero:{backgroundColor:'#104C97',borderRadius:20,padding:20,gap:4,overflow:'hidden'},
  orbit:{position:'absolute',width:185,height:185,borderRadius:94,borderWidth:24,borderColor:'#2861A6',right:-86,top:-64},
  hello:{fontSize:16,color:'#E0EDFF'},name:{fontSize:26,fontWeight:'700',color:'white'},
  role:{fontSize:14,fontWeight:'500',color:'#E0EDFF',marginTop:9},
  grid:{flexDirection:'row',flexWrap:'wrap',gap:12},tile:{flexBasis:'46%',flexGrow:1,minHeight:118,backgroundColor:'white',borderWidth:1,borderColor:colors.line,borderRadius:16,padding:14,gap:10},
  icon:{padding:9,borderRadius:13,alignSelf:'flex-start'},arrow:{fontSize:25,color:colors.blue},
  nav:{flexDirection:'row',backgroundColor:'white',borderTopWidth:1,borderColor:colors.line,paddingTop:8,paddingBottom:10},
  tab:{flex:1,alignItems:'center',gap:4},tabIcon:{paddingVertical:3,paddingHorizontal:18,borderRadius:20},
});
