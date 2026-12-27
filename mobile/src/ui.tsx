import {ActivityIndicator,Pressable,StyleSheet,Text,View} from 'react-native';
import type {ReactNode} from 'react';

export const colors={ink:'#142C48',blue:'#1456AA',muted:'#506781',line:'#DFE6F0',bg:'#F5F7FB',red:'#AB303D',green:'#006858'};
export const ui=StyleSheet.create({
  page:{width:'100%',maxWidth:680,alignSelf:'center',padding:20,paddingBottom:36,gap:16},
  h1:{fontSize:27,lineHeight:35,fontWeight:'700',color:colors.ink},
  h2:{fontSize:19,lineHeight:26,fontWeight:'700',color:colors.ink},
  title:{fontSize:16,lineHeight:23,fontWeight:'600',color:colors.ink},
  body:{fontSize:15,lineHeight:23,color:colors.ink},
  muted:{fontSize:14,lineHeight:21,color:colors.muted},
  panel:{backgroundColor:'white',borderWidth:1,borderColor:colors.line,borderRadius:16,padding:16,gap:10},
  row:{flexDirection:'row',alignItems:'center',gap:12},
  center:{flex:1,justifyContent:'center',alignItems:'center',padding:24,gap:14},
  action:{backgroundColor:colors.blue,borderRadius:12,paddingVertical:13,paddingHorizontal:17,minHeight:48,alignItems:'center',justifyContent:'center'},
  label:{fontSize:16,lineHeight:22,fontWeight:'600',color:'white',textAlign:'center'},
  pressed:{opacity:0.62},
  rule:{height:1,backgroundColor:colors.line},
  grow:{flex:1},
});
const nav=StyleSheet.create({
  header:{flexDirection:'row',alignItems:'center',minHeight:48,marginHorizontal:-8},
  edge:{width:48,minHeight:48,alignItems:'center',justifyContent:'center'},
  title:{flex:1,textAlign:'center',fontSize:18,lineHeight:24,fontWeight:'700',color:colors.ink},
  back:{width:14,height:14,borderColor:colors.blue,borderLeftWidth:2.5,borderBottomWidth:2.5,transform:[{rotate:'45deg'}]},
  list:{backgroundColor:'white',borderRadius:16,overflow:'hidden'},
  item:{flexDirection:'row',alignItems:'center',paddingHorizontal:16,paddingVertical:13,minHeight:52,gap:12},
  arrow:{width:9,height:9,borderColor:'#788697',borderRightWidth:2,borderTopWidth:2,transform:[{rotate:'45deg'}]},
  divider:{marginLeft:16,height:StyleSheet.hairlineWidth,backgroundColor:'#CBD5E1'},
});
export function Chevron({expanded}:{expanded:boolean}){
  return <View pointerEvents="none" style={{width:20,height:20,alignItems:'center',justifyContent:'center'}}>
    <View style={[nav.arrow,{borderColor:colors.blue,transform:[{translateY:expanded?2:-2},{rotate:expanded?'-45deg':'135deg'}]}]}/>
  </View>;
}
export function ScreenHeader({title,back,backLabel,disabled=false,right}:{
  title:string;back:()=>void;backLabel:string;disabled?:boolean;right?:ReactNode;
}){
  return <View style={nav.header}>
    <Pressable accessibilityRole="button" accessibilityLabel={backLabel} disabled={disabled}
      onPress={back} style={({pressed})=>[nav.edge,(pressed||disabled)&&ui.pressed]}>
      <View style={nav.back}/>
    </Pressable>
    <Text accessibilityRole="header" style={nav.title}>{title}</Text>
    <View style={nav.edge}>{right}</View>
  </View>;
}

export function NavigationGroup<T extends string>({items,titles,open}:{
  items:readonly T[];titles:Record<T,string>;open:(id:T)=>void;
}){
  return <View style={nav.list}>
    {items.map((id,index)=><View key={id}>
      {index>0&&<View style={nav.divider}/>}
      <Pressable accessibilityRole="button" onPress={()=>open(id)}
        style={({pressed})=>[nav.item,pressed&&{backgroundColor:'#E6EFFB'}]}>
        <Text style={[ui.body,ui.grow,{fontSize:16}]}>{titles[id]}</Text>
        <View style={nav.arrow}/>
      </Pressable>
    </View>)}
  </View>;
}

export function Button({title,onPress,secondary=false,disabled=false,danger=false}:{
  title:string;onPress:()=>void;secondary?:boolean;disabled?:boolean;danger?:boolean;
}) {
  return <Pressable accessibilityRole="button" disabled={disabled} onPress={onPress}
    style={({pressed})=>[ui.action,secondary&&{backgroundColor:'#E6EFFB'},danger&&{backgroundColor:'#FCE9E9'},(pressed||disabled)&&ui.pressed]}>
    <Text style={[ui.label,secondary&&{color:colors.blue},danger&&{color:colors.red}]}>{title}</Text>
  </Pressable>;
}
export function Loading({label='Đang tải…'}:{label?:string}) {
  return <View style={ui.row}><ActivityIndicator color={colors.blue}/><Text style={ui.muted}>{label}</Text></View>;
}
export function Notice({children,retry}:{children:ReactNode;retry?:()=>void}) {
  return <View style={ui.panel}><Text accessibilityRole="alert" style={ui.body}>{children}</Text>
    {retry&&<Button title="Thử lại" secondary onPress={retry}/>}</View>;
}
export function dateTime(value:string) {
  const d=new Date(value);
  return Number.isFinite(d.valueOf()) ? d.toLocaleString('vi-VN',{timeZone:'Asia/Ho_Chi_Minh',day:'2-digit',month:'2-digit',year:'numeric',hour:'2-digit',minute:'2-digit'}) : 'Chưa xác định';
}
