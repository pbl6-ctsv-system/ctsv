import {useCallback,useRef,useState,type ComponentRef} from 'react';
import {Keyboard,ScrollView,Text,TextInput,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,colors,ui} from '../ui';
import {useRead} from '../useRead';
import {schedule,validTerm} from './schedule';

export function ScheduleScreen({client,rights,back,checking}:ScreenProps&{checking:boolean}){
  const scroll=useRef<ComponentRef<typeof ScrollView>>(null);
  const [draft,type]=useState('');
  const [term,filter]=useState('');
  const [page,setPage]=useState(0);
  const valid=validTerm(draft.trim());
  const {value,failed,denied,retry}=useRead(useCallback(
    async()=>checking?undefined:schedule(client.session,term,page),[checking,client,rights,term,page]));
  if(checking)return <View style={ui.page}><Loading label="Đang kiểm tra quyền xem lịch…"/></View>;
  function go(next:number){
    setPage(next);
    scroll.current?.scrollTo({y:0,animated:false});
  }
  function apply(code:string){
    if(!validTerm(code))return;
    Keyboard.dismiss();
    type(code);
    filter(code);
    go(0);
    if(term===code&&!page)retry();
  }
  return <ScrollView ref={scroll} contentContainerStyle={ui.page} keyboardShouldPersistTaps="handled">
    <Button title="‹  Trang chủ" secondary onPress={back}/>
    <Text style={ui.h1}>Lịch sinh hoạt</Text>
    <View style={ui.row}>
      <TextInput accessibilityLabel="Mã học kỳ" placeholder="Mã học kỳ" value={draft} onChangeText={type}
        autoCorrect={false} autoCapitalize="none" returnKeyType="search" onSubmitEditing={()=>apply(draft.trim())}
        placeholderTextColor={colors.muted} style={[ui.panel,ui.grow,ui.body,{minHeight:48,paddingVertical:11}]}/>
      <Button title="Lọc" disabled={!valid} onPress={()=>apply(draft.trim())}/>
    </View>
    {!valid&&<Text style={[ui.body,{color:colors.red}]} accessibilityRole="alert">Mã học kỳ tối đa 32 ký tự, không chứa khoảng trắng.</Text>}
    {!!term&&<Button title="Xóa bộ lọc" secondary onPress={()=>apply('')}/>}
    <Text style={ui.muted}>{term?'Học kỳ '+term:'Tất cả học kỳ'}</Text>
    {denied?<Notice retry={()=>void client.access.load()}>Không xác minh được quyền xem lịch. Hãy cập nhật quyền truy cập.</Notice>:
      failed?<Notice retry={retry}>Không tải được lịch sinh hoạt. Hãy kiểm tra kết nối và thử lại.</Notice>:
      !value?<Loading/>:<>
        {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn lịch.':term?
          'Không có lịch trong học kỳ này.':'Chưa có lịch sinh hoạt đã phát hành.'}</Text>}
        {value.items.map(item=><View key={item.lichHopId} style={ui.panel}>
          <Text style={[ui.title,{color:colors.green}]}>{item.ngayHop.split('-').reverse().join('/')} · Tiết {item.tietDau}–{item.tietCuoi}</Text>
          <Text style={ui.h2}>{item.tenDot}</Text>
          <Text style={ui.muted}>{[item.tenHocKy,item.namHoc,item.maHocKy].filter(Boolean).join(' · ')}</Text>
          <View style={ui.rule}/>
          <Text style={ui.title}>{item.hinhThuc==='OFFLINE'?'Phòng ':''}{item.phongHienThi}</Text>
          <Text style={ui.body}>{item.tenLop} · {item.maLop}{item.laLopTruong?' · Lớp trưởng':''}</Text>
          <Text style={ui.body}>GVCN · {item.tenGiaoVien}</Text>
        </View>)}
        {page>0&&!value.items.length?<Button title="Về trang đầu" onPress={()=>go(0)}/>:
          value.totalElements>value.size&&<View style={ui.row}>
            <Button title="Trước" secondary disabled={!page} onPress={()=>go(page-1)}/>
            <Text style={ui.body}>{page+1} / {Math.ceil(value.totalElements/value.size)}</Text>
            <Button title="Sau" secondary disabled={(page+1)*value.size>=value.totalElements||(page+1)*value.size>100000} onPress={()=>go(page+1)}/>
          </View>}
        <Button title="Cập nhật lịch" secondary onPress={retry}/>
      </>}
  </ScrollView>;
}
