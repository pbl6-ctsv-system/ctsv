import {StyleSheet,Text,View} from 'react-native';
import {colors,dateTime,ui} from '../ui';
import type {PersonalItem} from './personal';
import {points,resultColumns} from './result-model';

export function Result({item}:{item:PersonalItem}){
  const columns=resultColumns(item);
  if(!columns.length)return null;
  return <View style={{gap:5}}>
    <View style={s.scores}>
      {columns.map(({label,value},index)=><View key={label} style={[s.cell,index>0&&s.border]}>
        <Text style={ui.muted}>{label}</Text>
        <Text style={[s.number,index===2&&{color:colors.blue}]}>{value}</Text>
      </View>)}
    </View>
    {!item.published&&<Text style={ui.muted}>Chưa chính thức</Text>}
    {item.finalRating&&<Text style={ui.title}>Xếp loại · {item.finalRating}</Text>}
    {item.officeTotal!==null&&<Text style={ui.muted}>CTSV điều chỉnh · {points(item.officeTotal)} điểm{item.adjustedAt?' · '+dateTime(item.adjustedAt):''}</Text>}
    {item.adjustmentReason&&<Text style={ui.muted}>{item.adjustmentReason}</Text>}
  </View>;
}
const s=StyleSheet.create({
  scores:{flexDirection:'row',paddingVertical:10,backgroundColor:'#EDF3FA',borderRadius:12},
  cell:{flex:1,alignItems:'center',gap:2},
  number:{fontSize:19,fontWeight:'700',fontVariant:['tabular-nums'],color:colors.ink},
  border:{borderLeftWidth:1,borderColor:'#D4E0EF'},
});
