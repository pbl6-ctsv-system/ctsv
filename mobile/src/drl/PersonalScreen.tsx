import {type ComponentRef,useEffect,useRef,useState} from 'react';
import {Pressable,ScrollView,Text,View} from 'react-native';
import {access} from '../auth/rights';
import type {ScreenProps} from '../home/Shell';
import {Button,colors,dateTime,Loading,Notice,ui} from '../ui';
import {listPersonal,type PersonalItem,type Lifecycle} from './personal';
import {semester} from './ballot';
import {Ballot} from './BallotScreen';

import {Result} from './Result';

function Section({client,rights,life,open,version}:Pick<ScreenProps,'client'|'rights'>&{life:Lifecycle;open:(id:string)=>void;version:number}){
  const [attempt,retry]=useState(0);
  const [result,set]=useState<{rights:ScreenProps['rights'];items:PersonalItem[]|null}>();
  const items=result?.rights===rights?result.items:undefined;
  const [year,setYear]=useState('');
  const [half,setHalf]=useState('');
  const [page,setPage]=useState(0);
  const [size,setSize]=useState(20);
  const history=life==='HISTORY';
  useEffect(()=>{
    let valid=true;
    set(undefined);
    async function load(){
      const rows:PersonalItem[]=[];
      let page=0;
      do{
        const data=await listPersonal(client.session,life,page,20);
        if(!valid)return;
        rows.push(...data.items);
        if(++page>=data.page.totalPages)break;
      }while(valid);
      if(valid)set({rights,items:rows});
    }
    void load().catch(()=>{if(valid)set({rights,items:null})});
    return ()=>{valid=false};
  },[attempt,client,rights,life,version]);
  const years=[...new Set(items?.map(item=>semester(item.semesterCode).year))].sort().reverse();
  const selected=years.includes(year)?year:'';
  const matching=(items??[]).filter(item=>(!half||semester(item.semesterCode).half===half)&&
    (!selected||semester(item.semesterCode).year===selected));
  const filtered=matching.slice(page*size,(page+1)*size);
  const groups=history?years.filter(y=>!selected||y===selected):[''];
  const filter=(values:string[],active:string,change:(next:string)=>void,label:string)=>
    <ScrollView horizontal contentContainerStyle={{gap:8}} showsHorizontalScrollIndicator={false}>
      {['',...values].map(v=><Button key={v} title={v?(label==='Tất cả học kỳ'?'Kỳ ':'')+v:label}
        secondary={active!==v} onPress={()=>{setPage(0);change(v)}}/>)}
    </ScrollView>;
  return <>
    <Text style={ui.h2}>{history?'Lịch sử':'Hiện hành'}</Text>
    {items===undefined?<Loading/>:items===null?<Notice retry={()=>retry(n=>n+1)}>Chưa tải được danh sách phiếu.</Notice>:
     !items.length?<Text style={ui.muted}>{history?'Chưa có kết quả công bố.':'Chưa có đợt đang mở.'}</Text>:<>
      {history&&<>
        {filter(years,selected,setYear,'Tất cả năm')}
        {filter(['I','II'],half,setHalf,'Tất cả học kỳ')}
      </>}
      {(selected||half)&&<Button secondary title="Xóa bộ lọc" onPress={()=>{setYear('');setHalf('');setPage(0)}}/>}
      {!filtered.length&&(page>0?<Button title="Về trang đầu" onPress={()=>setPage(0)}/>:<Text style={ui.muted}>Không có phiếu phù hợp.</Text>)}
      {groups.map(group=>{
        const rows=filtered.filter(item=>!group||semester(item.semesterCode).year===group);
        if(!rows.length)return null;
        return <View key={group} style={{gap:10}}>
          {!!group&&<Text style={ui.title}>{group}</Text>}
          {rows.map(item=><Pressable key={item.ballotId} accessibilityRole="button" onPress={()=>open(item.ballotId)}
            style={({pressed})=>[ui.panel,pressed&&ui.pressed]}>
            <Text style={[ui.title,{color:colors.blue}]}>{item.roundName}  ›</Text>
            <Text style={ui.muted}>{item.semesterName??item.semesterCode??'Chưa có tên học kỳ'}</Text>
            {!history&&<>
              <Text style={ui.title}>{item.classLockedAt?'Lớp đã chốt':item.selfConfirmed?'Đã xác nhận':
                item.draftState==='HIDDEN'?'Chưa đến giờ tự đánh giá':item.allowedActions.includes('update')?
                (item.draftState==='SAVED'?'Đã lưu nháp':'Đang tự đánh giá'):'Chỉ xem'}</Text>
              <Text style={ui.muted}>{item.extendedDeadline?'Hạn bổ sung':'Hạn tự đánh giá'} · {dateTime(item.effectiveSelfDeadline)}</Text>
            </>}
            <Result item={item}/>
          </Pressable>)}
        </View>;
      })}
      {matching.length>20&&<>
        <View style={ui.row}>{[20,50,100].map(n=><Button key={n} title={String(n)} secondary={size!==n}
          onPress={()=>{setPage(0);setSize(n)}}/>)}</View>
        <View style={ui.row}><Button title="Trước" disabled={!page} secondary onPress={()=>setPage(page-1)}/>
          <Text style={ui.body}>{page+1}/{Math.ceil(matching.length/size)}</Text>
          <Button title="Sau" disabled={(page+1)*size>=matching.length} secondary onPress={()=>setPage(page+1)}/></View>
      </>}
    </>}
  </>;
}

export function Personal(props:ScreenProps & {initialId?:string}){
  const [selection,open]=useState<{id:string;life:Lifecycle}|undefined>(props.initialId?{id:props.initialId,life:'ACTIVE'}:undefined);
  const [version,reload]=useState(0);
  const scroll=useRef<ComponentRef<typeof ScrollView>>(null);
  const position=useRef(0);
  const mode=access(props.rights,'DRL','CA_NHAN','drl.self.read');
  const history=mode==='HISTORY_ONLY';
  const id=history&&selection?.life==='ACTIVE'?undefined:selection?.id;
  useEffect(()=>{if(history&&selection?.life==='ACTIVE')open(undefined)},[history,selection]);
  if(!history&&mode!=='ACTIVE')return <Notice>Không còn quyền xem phiếu.</Notice>;
  const section=(life:Lifecycle)=><Section client={props.client} rights={props.rights} life={life} open={id=>open({id,life})} version={version}/>;
  return <>
    <ScrollView ref={scroll} style={{display:id?'none':'flex'}} contentContainerStyle={ui.page}
      onScroll={e=>{if(!id)position.current=e.nativeEvent.contentOffset.y}} scrollEventThrottle={100}>
      <Button title="‹  Trang chủ" secondary onPress={props.back}/>
      <Text style={ui.h1}>Điểm rèn luyện</Text>
      {!history&&section('ACTIVE')}
      {section('HISTORY')}
    </ScrollView>
    {id&&<Ballot {...props} id={id} back={()=>{open(undefined);requestAnimationFrame(()=>scroll.current?.scrollTo({y:position.current,animated:false}))}}
      changed={()=>reload(n=>n+1)}/>}
  </>;
}
