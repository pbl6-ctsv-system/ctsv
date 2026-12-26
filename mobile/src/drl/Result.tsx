import {Text,View} from 'react-native';
import {colors,dateTime,ui} from '../ui';
import type {PersonalItem} from './personal';
export function points(value:string|null) {return value===null?'—':value.replace('.',',')}
export function Result({item}:{item:PersonalItem}){
  return <View style={{gap:6}}>
    <Text style={ui.body}>Cá nhân  {points(item.selfTotal)}     Lớp  {points(item.classTotal)}</Text>
    <Text style={ui.title}>{item.published?'Điểm cuối':'Chưa chính thức'}  ·  {points(item.finalScore)}{item.finalRating?'  ·  '+item.finalRating:''}</Text>
    {item.adjustmentReason&&<Text style={ui.muted}>Điều chỉnh {item.adjustedAt?dateTime(item.adjustedAt):''} · {item.adjustmentReason}</Text>}
  </View>;
}
