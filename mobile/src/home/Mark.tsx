import {View,StyleSheet} from 'react-native';
import type {Route} from './navigation';

export function Mark({id,color}:{id:Route;color:string}) {
  const line={borderColor:color,borderWidth:2,borderRadius:3};
  const bar={height:2,backgroundColor:color,borderRadius:1};
  const person=<><View style={[line,{width:9,height:9,borderRadius:6}]}/>
    <View style={[line,{width:18,height:9,borderTopLeftRadius:10,borderTopRightRadius:10}]}/></>;
  return <View style={s.box} importantForAccessibility="no-hide-descendants">
    {id==='home'?<>
      <View style={[line,{width:16,height:16,transform:[{rotate:'45deg'}],borderRightWidth:0,borderBottomWidth:0,position:'absolute',top:4}]}/>
      <View style={[line,{width:17,height:13,borderTopWidth:0,marginTop:8}]}/>
    </>:id==='profile'?person:id==='class'?<View style={{flexDirection:'row'}}>
      {[0,1].map(i=><View key={i} style={[s.box,{width:12,transform:[{scale:0.68}]}]}>{person}</View>)}</View>
    :id==='scholarship'?<>
      <View style={[line,{width:15,height:15,borderRadius:10}]}/>
      <View style={[line,{width:10,height:7,borderTopWidth:0}]}/>
    </>:id==='mghp'?<View style={[line,{width:23,height:17,justifyContent:'center',alignItems:'flex-end'}]}>
      <View style={[line,{width:9,height:8,marginRight:-2}]}/></View>
    :id==='shcn'?<View style={[line,{width:21,height:19,paddingTop:4}]}>
      <View style={bar}/><View style={[bar,{margin:3,width:5}]}/></View>
    :<View style={[line,{width:17,height:21,padding:3,gap:3,justifyContent:'center'}]}>
      <View style={bar}/><View style={bar}/><View style={[bar,{width:5}]}/></View>}
  </View>;
}
const s=StyleSheet.create({box:{height:24,width:24,alignItems:'center',justifyContent:'center',gap:2}});
