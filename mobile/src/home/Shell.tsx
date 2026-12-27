import {useCallback,useEffect,useState} from 'react';
import {useRead} from '../useRead';
import {tileContent,tileGap,tileSide} from './layout';
import {scheduleAccess} from '../shcn/access';
import {ScheduleScreen} from '../shcn/ScheduleScreen';
import {MghpScreen} from '../mghp/MghpScreen';
import {Scholarships} from '../hb/Scholarships';
import {useWindowDimensions,BackHandler,Image,Pressable,RefreshControl,ScrollView,StyleSheet,Text,View} from 'react-native';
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

function ServiceTile({item,side,fontScale,open}:{
  item:ReturnType<typeof destinations>[number];side:number;fontScale:number;open:(id:Destination)=>void;
}){
  const {iconSide,lineHeight,captionHeight}=tileContent(side,fontScale,item.history);
  const [color,backgroundColor]=hues[item.id];
  return <Pressable accessibilityRole="button" accessibilityLabel={item.title+(item.history?', chỉ xem lịch sử':'')}
    onPress={()=>open(item.id)} style={({pressed})=>[s.tile,{width:side,height:side},pressed&&ui.pressed]}>
    <View style={[s.icon,{width:iconSide,height:iconSide,borderRadius:iconSide/3,backgroundColor}]}>
      <View style={{transform:[{scale:Math.min(1.22,iconSide/36)}]}}><Mark id={item.id} color={color}/></View>
    </View>
    <View style={[s.tileLabel,{height:lineHeight*2}]}>
      <Text numberOfLines={2} allowFontScaling={false} adjustsFontSizeToFit
        style={[s.tileName,{fontSize:Math.round(lineHeight*.78),lineHeight}]}>{item.title}</Text>
    </View>
    {item.history&&<Text allowFontScaling={false} style={{fontSize:captionHeight-3,lineHeight:captionHeight,color:colors.muted}}>Lịch sử</Text>}
  </Pressable>;
}

function RetryRow({message,onPress}:{message:string;onPress:()=>void}){
  return <Pressable accessibilityRole="button" onPress={onPress} style={({pressed})=>[s.retry,pressed&&ui.pressed]}>
    <Text style={[ui.body,ui.grow]}>{message}</Text>
    <Text style={[ui.title,{color:colors.blue}]}>Thử lại</Text>
  </Pressable>;
}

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
  if(state.failed)return <RetryRow message="Chưa tải được việc cần làm" onPress={()=>retry(n=>n+1)}/>;
  if(!state.items?.length)return null;
  return <View style={s.section}><Text accessibilityRole="header" style={ui.h2}>Việc cần làm</Text><View style={s.taskList}>
    {state.items.map((item,index)=><Pressable key={item.id} accessibilityRole="button" onPress={()=>open(item.destination,item.id)}
        style={({pressed})=>[ui.row,s.task,index>0&&s.divider,pressed&&ui.pressed]}>
        <View style={ui.grow}><Text style={ui.title}>{item.title}</Text>
          <Text style={ui.muted}>Hạn {dateTime(item.due)}</Text></View><Text style={s.arrow}>›</Text>
      </Pressable>)}
  </View></View>;
}

export function Shell({client,rights,username,logout}:Props){
  const [requested,open]=useState<Route>('home');
  const [ballot,setBallot]=useState<string>();
  const [refreshing,setRefreshing]=useState(false);
  const [gridWidth,measure]=useState(0);
  const {fontScale}=useWindowDimensions();
  const side=tileSide(gridWidth,fontScale);
  const schedule=useRead(useCallback(()=>scheduleAccess(client.session,rights),[client,rights]));
  const links=destinations(rights,schedule.value===true);
  const checkingSchedule=schedule.value===undefined&&!schedule.failed;
  const route=visibleRoute(requested,links,checkingSchedule);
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
  if(route==='shcn')return <ScheduleScreen client={client} rights={rights} back={back} checking={checkingSchedule}/>;
  if(route==='mghp')return <MghpScreen client={client} rights={rights} back={back}/>;
  if(route==='scholarship')return <Scholarships client={client} rights={rights} back={back}/>;
  return <>
    <ScrollView key={route} style={ui.grow} contentContainerStyle={ui.page}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={refresh} colors={[colors.blue]}/>}>
      {route==='home'?<>
        <View style={ui.row}>
          <Image source={require('../../assets/dut-logo.png')} style={{width:38,height:38}} resizeMode="contain"/>
          <View style={ui.grow}><Text accessibilityRole="header" style={s.brand}>Công tác sinh viên</Text>
            <Text style={ui.muted}>{username} · {leader?'Lớp trưởng':'Sinh viên'}</Text></View>
        </View>
        <View style={s.section}>
          <Text accessibilityRole="header" style={ui.h2}>Dịch vụ</Text>
          <View style={s.grid} onLayout={e=>measure(e.nativeEvent.layout.width)}>
            {side>0&&links.map(item=><ServiceTile key={item.id} item={item} side={side} fontScale={fontScale} open={open}/>)}
          </View>
          {degraded.length>0&&<RetryRow message={'Chưa tải được quyền truy cập '+degraded.join(', ')} onPress={refresh}/>}
          {schedule.failed?<RetryRow message="Chưa tải được lịch SHCN" onPress={schedule.retry}/>
            :checkingSchedule?<Loading label="Đang kiểm tra quyền xem lịch…"/>
            :links.length===0&&!degraded.length&&<Notice retry={refresh}>Tài khoản chưa có dịch vụ khả dụng.</Notice>}
        </View>
        {links.some(item=>item.id==='personal'&&!item.history)&&
          <Tasks client={client} rights={rights} open={(route,id)=>{setBallot(id);open(route)}}/>}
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
          <Mark id={id} color={color}/>
          <Text style={{color,fontSize:13,fontWeight:active?'700':'500'}}>{id==='home'?'Trang chủ':'Hồ sơ'}</Text>
        </Pressable>;
      })}
    </View>
  </>;
}
const s=StyleSheet.create({
  brand:{fontSize:21,fontWeight:'700',color:colors.ink},
  section:{gap:10},
  grid:{flexDirection:'row',flexWrap:'wrap',gap:tileGap},
  tile:{alignItems:'center',justifyContent:'center',backgroundColor:'white',borderWidth:StyleSheet.hairlineWidth,borderColor:colors.line,borderRadius:17,padding:4,gap:5},
  icon:{alignItems:'center',justifyContent:'center'},
  tileLabel:{justifyContent:'center',alignSelf:'stretch'},
  tileName:{color:colors.ink,fontWeight:'600',textAlign:'center',includeFontPadding:false},
  retry:{minHeight:48,flexDirection:'row',alignItems:'center',gap:12},
  taskList:{backgroundColor:'white',borderRadius:16,paddingHorizontal:14},
  task:{minHeight:52,paddingVertical:12},
  divider:{borderTopWidth:StyleSheet.hairlineWidth,borderColor:colors.line},
  arrow:{fontSize:25,color:colors.blue},
  nav:{flexDirection:'row',backgroundColor:'white',borderTopWidth:StyleSheet.hairlineWidth,borderColor:colors.line},
  tab:{flex:1,alignItems:'center',justifyContent:'center',minHeight:56,paddingVertical:5,gap:2},
});
