import {useState} from 'react';
import {ScrollView,Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,ui} from '../ui';
import {sections,type Section} from './menu';
import {Offers} from './Offers';
import {Applications} from './Applications';
import {Publications} from './Publications';

const titles={offers:'Học bổng tài trợ',applications:'Hồ sơ và lịch hẹn',publications:'Kết quả KKHT'};
export function Scholarships({back,...props}:ScreenProps){
  const [selected,open]=useState<Section>();
  const available=sections(props.rights);
  const section=selected&&available.includes(selected)?selected:undefined;
  return <ScrollView key={section??'menu'} contentContainerStyle={ui.page}>
    <Button title={section?'‹  Học bổng':'‹  Trang chủ'} secondary onPress={()=>section?open(undefined):back()}/>
    <Text style={ui.h1}>{section?titles[section]:'Học bổng'}</Text>
    {!section?<View style={ui.panel}>
      {available.includes('offers')&&<Text style={ui.body}>Xem thông báo và theo dõi hồ sơ. Nộp hoặc bổ sung hồ sơ trên cổng web CTSV.</Text>}
      {available.map(id=><Button key={id} title={titles[id]} secondary onPress={()=>open(id)}/>)}
    </View>:section==='offers'?<Offers {...props}/>:section==='applications'?<Applications {...props}/>:<Publications {...props}/>}
  </ScrollView>;
}
