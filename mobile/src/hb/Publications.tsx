import {useCallback,useEffect,useRef,useState} from 'react';
import {Text,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {Button,Loading,Notice,dateTime,ui} from '../ui';
import {useRead} from '../useRead';
import {publications} from './publications-data';
import {Directory} from 'expo-file-system';
import {savePublication} from './save-publication';

export function Publications({client,rights}:Omit<ScreenProps,'back'>){
  const [page,go]=useState(0);
  const pending=useRef(false);
  const active=useRef(true);
  useEffect(()=>{active.current=true;return ()=>{active.current=false}},[]);
  const [saving,setSaving]=useState('');
  const [message,report]=useState('');
  async function save(id:string){
    if(pending.current)return;
    pending.current=true;
    setSaving(id);
    report('');
    try{
      await savePublication(client,rights,id,()=>active.current,()=>Directory.pickDirectoryAsync());
      report('Đã lưu PDF trong thư mục bạn chọn.');
    }catch{
      report('Chưa xác nhận lưu tệp. Kiểm tra thư mục, quyền truy cập và kết nối.');
    }finally{
      pending.current=false;
      setSaving('');
    }
  }
  const {value,denied,failed,retry}=useRead(useCallback(
    ()=>publications(client.session,page),[client,rights,page]));
  return <>
    {!!message&&<Text accessibilityRole="alert" style={ui.body}>{message}</Text>}
    {denied?<Notice retry={()=>void client.access.load()}>Không thể xác minh quyền xem kết quả học bổng.</Notice>:
      failed?<Notice retry={retry}>Không tải được danh sách công bố. Hãy kiểm tra kết nối và thử lại.</Notice>:
      !value?<Loading/>:<>
    {!value.items.length&&<Text style={ui.body}>{page?'Trang này không còn kết quả.':'Chưa có kết quả KKHT được công bố.'}</Text>}
    {value.items.map(item=><View key={item.id} style={ui.panel}>
      <Text style={ui.h2}>{item.roundName}</Text>
      <Text style={ui.muted}>Công bố lúc {dateTime(item.publishedAt)}</Text>
      <Text style={ui.body}>{item.file.fileName}</Text>
      <Text style={ui.muted}>Tệp vẫn còn sau khi đăng xuất. Hãy chọn thư mục riêng trên thiết bị.</Text>
      <Button title={saving===item.id?'Đang lưu…':'Lưu bản công bố PDF'} disabled={!!saving} onPress={()=>save(item.id)}/>
    </View>)}
    {page>0&&!value.items.length?<Button title="Về trang đầu" secondary onPress={()=>go(0)}/>:
      value.pages>1&&<View style={ui.row}>
        <Button title="Trước" secondary disabled={!page} onPress={()=>go(page-1)}/>
        <Text style={ui.body}>{page+1} / {value.pages}</Text>
        <Button title="Sau" secondary disabled={!value.hasNext} onPress={()=>go(page+1)}/>
      </View>}
    <Button title="Cập nhật công bố" secondary onPress={retry}/>
    </>}
  </>;
}
