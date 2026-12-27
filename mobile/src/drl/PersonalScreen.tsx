import {type ComponentRef,useEffect,useRef,useState} from 'react';
import {Pressable,ScrollView,StyleSheet,Text,View} from 'react-native';
import {access} from '../auth/rights';
import type {ScreenProps} from '../home/Shell';
import {Button,Chevron,colors,dateTime,Loading,Notice,ScreenHeader,ui} from '../ui';
import {listPersonal,type PersonalItem,type Lifecycle} from './personal';
import {semester} from './ballot';
import {Ballot} from './BallotScreen';
import {Result} from './Result';
import {cardState,historyGroups,tabTitle} from './card';

type Open=(id:string)=>void;

function Card({item,open,canInteract}:{item:PersonalItem;open:Open;canInteract:boolean}){
  const {label,action}=cardState(item,canInteract);
  const live=canInteract&&item.allowedActions.length>0;
  const tone=live?colors.blue:item.published||item.selfConfirmed?colors.green:colors.muted;
  const term=item.semesterName||item.semesterCode;
  return <Pressable accessibilityRole="button" onPress={()=>open(item.ballotId)}
    style={({pressed})=>[ui.panel,styles.card,pressed&&ui.pressed]}>
    <View style={styles.status}>
      <View style={[styles.dot,{backgroundColor:tone}]}/>
      <Text style={[styles.label,{color:tone}]}>{label}</Text>
    </View>
    <Text style={ui.h2}>{term||item.roundName}</Text>
    {!!term&&item.roundName!==term&&<Text style={ui.muted}>{item.roundName}</Text>}
    <Result item={item}/>
    {!item.published&&<Text style={ui.muted}>{item.extendedDeadline?'Hạn bổ sung':'Hạn tự đánh giá'} · {dateTime(item.effectiveSelfDeadline)}</Text>}
    <View style={styles.action}>
      <Text style={[ui.title,ui.grow,styles.link]}>{action}</Text>
      <Text style={styles.chevron}>›</Text>
    </View>
  </Pressable>;
}

function useBallots({client,rights}:ScreenProps,life:Lifecycle,version:number,enabled:boolean){
  const [attempt,retry]=useState(0);
  const [result,set]=useState<{rights:ScreenProps['rights'];version:number;items:PersonalItem[]|null}>();
  const items=enabled&&result?.rights===rights&&result.version===version?result.items:undefined;
  useEffect(()=>{
    set(undefined);
    if(!enabled)return;
    let valid=true;
    async function load(){
      const rows:PersonalItem[]=[];
      let page=0;
      do{
        const data=await listPersonal(client.session,life,page,20);
        if(!valid)return;
        rows.push(...data.items);
        if(++page>=data.page.totalPages)break;
      }while(valid);
      if(valid)set({rights,version,items:rows});
    }
    void load().catch(()=>{if(valid)set({rights,version,items:null})});
    return ()=>{valid=false};
  },[attempt,client,rights,life,version,enabled]);
  return {items,retry:()=>retry(n=>n+1)};
}

function Section({items,retry,history,open,canInteract}:ReturnType<typeof useBallots>&{
  history:boolean;open:Open;canInteract:boolean;
}){
  const [year,setYear]=useState('');
  const [half,setHalf]=useState('');
  const [filtering,toggle]=useState(false);
  const [page,setPage]=useState(0);
  const [size,setSize]=useState(20);
  if(items===undefined)return <Loading/>;
  if(items===null)return <Notice retry={retry}>Chưa tải được danh sách phiếu.</Notice>;
  if(!items.length)return <Text style={styles.empty}>{history?'Chưa có kết quả công bố.':'Chưa có đợt đang mở.'}</Text>;
  const {years,selected,matching}=historyGroups(items,year,half);
  const filtered=matching.slice(page*size,(page+1)*size);
  const groups=history?years.filter(y=>!selected||y===selected):[''];
  const filter=(values:string[],active:string,change:(next:string)=>void,label:string)=>
    <View style={styles.choices}>
      {['',...values].map(v=><Pressable key={v} accessibilityRole="button" accessibilityState={{selected:active===v}}
        onPress={()=>{setPage(0);change(v)}} style={[styles.chip,active===v&&styles.chosen]}>
        <Text style={[styles.label,active===v&&styles.link]}>{v?(label==='Tất cả học kỳ'?'Kỳ ':'')+v:label}</Text>
      </Pressable>)}
    </View>;
  return <>
    {history&&<>
      <View style={ui.row}>
        <Pressable style={[ui.grow,styles.filter]} onPress={()=>toggle(!filtering)} accessibilityRole="button" accessibilityState={{expanded:filtering}}>
          <Text style={[styles.label,styles.link]}>{filtering?'Đóng bộ lọc':(selected||half)?[selected,half&&'Kỳ '+half].filter(Boolean).join(' · '):'Bộ lọc học kỳ'}</Text><Chevron expanded={filtering}/>
        </Pressable>
        {(selected||half)?<Pressable style={styles.filter} accessibilityRole="button" onPress={()=>{setYear('');setHalf('');setPage(0)}}>
          <Text style={[styles.label,styles.link]}>Xóa bộ lọc</Text>
        </Pressable>:<Text style={ui.muted}>{items.length} phiếu</Text>}
      </View>
      {filtering&&<>
        {filter(years,selected,setYear,'Tất cả năm')}
        {filter(['I','II'],half,setHalf,'Tất cả học kỳ')}
      </>}
    </>}
    {!filtered.length&&(page>0?<Button title="Về trang đầu" onPress={()=>setPage(0)}/>:<Text style={ui.muted}>Không có phiếu phù hợp.</Text>)}
    {groups.map(group=>{
      const rows=filtered.filter(item=>!group||semester(item.semesterCode).year===group);
      if(!rows.length)return null;
      return <View key={group} style={{gap:10}}>
        {!!group&&years.length>1&&!selected&&<Text style={ui.title}>{group}</Text>}
        {rows.map(item=><Card key={item.ballotId} item={item} canInteract={canInteract} open={open}/>)}
      </View>;
    })}
    {matching.length>20&&<>
      <View style={styles.choices}>{[20,50,100].map(n=><Button key={n} title={String(n)} secondary={size!==n}
        onPress={()=>{setPage(0);setSize(n)}}/>)}</View>
      <View style={styles.choices}><Button title="Trước" disabled={!page} secondary onPress={()=>setPage(page-1)}/>
        <Text style={ui.body}>{page+1}/{Math.ceil(matching.length/size)}</Text>
        <Button title="Sau" disabled={(page+1)*size>=matching.length} secondary onPress={()=>setPage(page+1)}/></View>
    </>}
  </>;
}

export function Personal(props:ScreenProps & {initialId?:string}){
  const [selection,open]=useState<{id:string;life:Lifecycle}|undefined>(props.initialId?{id:props.initialId,life:'ACTIVE'}:undefined);
  const [tab,choose]=useState<Lifecycle>('ACTIVE');
  const [version,reload]=useState(0);
  const scroll=useRef<ComponentRef<typeof ScrollView>>(null);
  const position=useRef(0);
  const mode=access(props.rights,'DRL','CA_NHAN','drl.self.read');
  const history=mode==='HISTORY_ONLY';
  const canInteract=access(props.rights,'DRL','CA_NHAN','drl.self.interact')==='ACTIVE';
  const active=useBallots(props,'ACTIVE',version,mode==='ACTIVE');
  const past=useBallots(props,'HISTORY',version,history||mode==='ACTIVE');
  const id=history&&selection?.life==='ACTIVE'?undefined:selection?.id;
  useEffect(()=>{if(history&&selection?.life==='ACTIVE')open(undefined)},[history,selection]);
  if(!history&&mode!=='ACTIVE')return <Notice>Không còn quyền xem phiếu.</Notice>;
  const life=history?'HISTORY':tab;
  return <>
    <ScrollView ref={scroll} style={{display:id?'none':'flex'}} contentContainerStyle={[ui.page,styles.page]}
      onScroll={e=>{if(!id)position.current=e.nativeEvent.contentOffset.y}} scrollEventThrottle={100}>
      <ScreenHeader title="Điểm rèn luyện" back={props.back} backLabel="Trang chủ"/>
      {!history?<View style={styles.tabs}>
        {(['ACTIVE','HISTORY'] as const).map(key=><Pressable key={key} accessibilityRole="tab"
          accessibilityState={{selected:tab===key}} onPress={()=>choose(key)}
          style={[styles.tab,tab===key&&styles.selected]}>
          <Text style={[styles.label,tab===key&&styles.link]}>{tabTitle(key,key==='ACTIVE'?active.items:past.items)}</Text>
        </Pressable>)}
      </View>:<Text style={ui.title}>Lịch sử</Text>}
      <Section key={life} {...(life==='ACTIVE'?active:past)} history={life==='HISTORY'} canInteract={canInteract} open={id=>open({id,life})}/>
    </ScrollView>
    {id&&<Ballot {...props} id={id} back={()=>{open(undefined);requestAnimationFrame(()=>scroll.current?.scrollTo({y:position.current,animated:false}))}}
      changed={()=>reload(n=>n+1)}/>}
  </>;
}

const styles=StyleSheet.create({
  page:{paddingTop:6,gap:12},
  tabs:{flexDirection:'row',backgroundColor:'#E4EAF1',borderRadius:14,padding:3},
  tab:{flex:1,minHeight:48,alignItems:'center',justifyContent:'center',borderRadius:11,paddingHorizontal:5},
  selected:{backgroundColor:'white',elevation:1},
  label:{fontSize:15,fontWeight:'600',color:colors.muted,textAlign:'center'},
  card:{gap:6,paddingBottom:2},
  status:{flexDirection:'row',alignItems:'center',gap:6},
  dot:{height:7,width:7,borderRadius:4},
  action:{flexDirection:'row',alignItems:'center',minHeight:48,borderTopWidth:StyleSheet.hairlineWidth,borderColor:colors.line,marginTop:6},
  link:{color:colors.blue},
  chevron:{fontSize:24,color:colors.blue},
  empty:{...ui.muted,textAlign:'center',paddingVertical:24},
  choices:{flexDirection:'row',flexWrap:'wrap',alignItems:'center',gap:6},
  filter:{minHeight:48,flexDirection:'row',gap:6,alignItems:'center'},
  chip:{minHeight:48,paddingHorizontal:10,justifyContent:'center',borderRadius:12,backgroundColor:'white'},
  chosen:{backgroundColor:'#E0ECFD'},
});
