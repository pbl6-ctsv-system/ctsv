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
    </>:id==='profile'?person:id==='class'?<>
      <View style={[line,{width:10,height:10,borderRadius:5,position:'absolute',left:3,top:2}]}/>
      <View style={[line,{width:16,height:8,borderTopLeftRadius:7,borderTopRightRadius:7,position:'absolute',left:0,top:14}]}/>
      <View style={[line,{width:7,height:10,borderLeftWidth:0,borderRadius:6,position:'absolute',left:15,top:2}]}/>
      <View style={[line,{width:6,height:8,borderLeftWidth:0,borderTopRightRadius:7,position:'absolute',left:18,top:14}]}/>
    </>
    :id==='scholarship'?<>
      <View style={[line,{width:16,height:16,borderRadius:8,alignItems:'center',justifyContent:'center'}]}>
        <View style={{width:6,height:6,borderRadius:3,backgroundColor:color}}/>
      </View>
      <View style={{flexDirection:'row',gap:2,marginTop:-2}}>
        {[-1,1].map(i=><View key={i} style={{width:5,height:6,backgroundColor:color,transform:[{rotate:(-i*20)+'deg'}]}}/>)}
      </View>
    </>:id==='mghp'?<View style={[line,{width:23,height:17,justifyContent:'center',alignItems:'flex-end'}]}>
      <View style={[line,{width:9,height:8,marginRight:-2}]}/></View>
    :id==='shcn'?<View style={[line,{width:21,height:19,paddingTop:4,marginTop:2}]}>
      {[3,12].map(left=><View key={left} style={[bar,{position:'absolute',width:2,height:6,top:-5,left}]}/>)}
      <View style={bar}/><View style={{flexDirection:'row',gap:2,alignSelf:'center',marginTop:3}}>
        {[0,1,2].map(i=><View key={i} style={[bar,{width:3,height:3}]}/>)}
      </View></View>
    :<View style={[line,{width:17,height:21,padding:3,gap:3,justifyContent:'center'}]}>
      <View style={bar}/><View style={bar}/><View style={[bar,{width:5}]}/></View>}
  </View>;
}
const s=StyleSheet.create({box:{height:24,width:24,alignItems:'center',justifyContent:'center',gap:2}});
