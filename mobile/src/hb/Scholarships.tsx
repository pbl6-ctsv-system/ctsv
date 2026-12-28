import {useState} from 'react';
import {ScrollView,Text} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {NavigationGroup,ScreenHeader,ui} from '../ui';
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
    <ScreenHeader title={section?titles[section]:'Học bổng'}
      backLabel={section?'Về mục học bổng':'Về trang chủ'} back={()=>section?open(undefined):back()}/>
    {!section?<>
      <NavigationGroup items={available} titles={titles} open={open}/>
      {available.includes('offers')&&<Text style={ui.muted}>Nộp hoặc bổ sung hồ sơ trên cổng web CTSV.</Text>}
    </>:section==='offers'?<Offers {...props}/>:section==='applications'?<Applications {...props}/>:<Publications {...props}/>}
  </ScrollView>;
}
