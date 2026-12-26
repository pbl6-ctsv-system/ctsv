import {type ComponentRef,useEffect,useRef,useState} from 'react';
import {Alert,BackHandler,Keyboard,Pressable,ScrollView,StyleSheet,Text,TextInput,View,useWindowDimensions} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {access} from '../auth/rights';
import {SessionError} from '../auth/session';
import {Button,colors,dateTime,Loading,Notice,ui} from '../ui';
import {canEdit,saveAndCheck,reconcile} from './ballot';
import {getPersonal,writePersonal,type PersonalDetail} from './personal';
import {displayScore,evaluate,initialValues} from './score';
import {Result} from './Result';

type Props=ScreenProps&{id:string;changed:()=>void};
export function Ballot({client,rights,id,back,changed}:Props){
  const width=Math.min(680,useWindowDimensions().width)-76;
  const [detail,setDetail]=useState<PersonalDetail>();
  const [values,setValues]=useState<Record<string,string>>({});
  const [collapsed,collapse]=useState<string[]>([]);
  const [focus,setFocus]=useState('');
  const [message,note]=useState('');
  const [failure,fail]=useState('');
  const [busy,wait]=useState(true);
  const [dirty,edit]=useState(false);
  const [review,compare]=useState(false);
  const received=useRef(0);
  const [now,tick]=useState(0);
  const [serverErrors,issues]=useState<Record<string,string>>({});
  const lock=useRef(false);
  const previousRights=useRef(rights);
  const epoch=useRef(0);
  const fields=useRef<Record<string,ComponentRef<typeof TextInput>|null>>({});
  const scroll=useRef<ComponentRef<typeof ScrollView>>(null);
  const active=access(rights,'DRL','CA_NHAN','drl.self.interact')==='ACTIVE';
  const read=()=>getPersonal(client.session,id);
  function apply(data:PersonalDetail,keep=false){
    received.current=performance.now();
    tick(Date.parse(data.serverTime));
    setDetail(data);
    const decision=reconcile(detail,data,keep);
    compare(decision==='review'||(review&&decision==='keep'));
    if(decision==='replace'){
      setValues(initialValues(data));
      edit(false);
      issues({});
    }
    collapse(data.selfConfirmed||data.published||data.classLockedAt?data.form.groups.map(g=>g.groupId):[]);
    fail('');
  }
  function denied(){
    setDetail(undefined);setValues({});edit(false);note('');fail('Không còn quyền xem phiếu này.');
  }
  async function reload(){
    if(lock.current)return;
    lock.current=true;
    const seq=++epoch.current;
    wait(true);
    try{
      const data=await read();
      if(seq===epoch.current)apply(data,dirty);
    }catch(e){
      if(seq!==epoch.current)return;
      if(e instanceof SessionError&&[401,403,404].includes(e.status))denied();
      else fail('Chưa đọc được phiếu. Hãy kiểm tra kết nối.');
    }finally{if(seq===epoch.current){wait(false);lock.current=false}}
  }
  useEffect(()=>{
    void reload();
    return ()=>{epoch.current++;lock.current=false};
  },[id]);
  useEffect(()=>{
    if(previousRights.current!==rights&&!lock.current){
      previousRights.current=rights;
      void reload();
    }
  },[rights,busy]);
  useEffect(()=>{
    if(!detail)return;
    const timer=setInterval(()=>tick(Date.parse(detail.serverTime)+performance.now()-received.current),1000);
    return ()=>clearInterval(timer);
  },[detail]);
  function leave(){
    if(lock.current)return;
    if(!dirty){back();return}
    Alert.alert('Rời phiếu?','Các thay đổi chưa lưu sẽ bị bỏ.',[
      {text:'Tiếp tục chỉnh sửa',style:'cancel'},{text:'Bỏ thay đổi và rời',onPress:back,style:'destructive'}]);
  }
  useEffect(()=>{
    const sub=BackHandler.addEventListener('hardwareBackPress',()=>{leave();return true});
    return ()=>sub.remove();
  });
  if(!detail)return <View style={ui.page}>
    <Button title="‹  Danh sách phiếu" secondary onPress={leave} disabled={busy}/>
    {busy?<Loading/>:<Notice retry={reload}>{failure}</Notice>}
  </View>;
  const data=detail;
  const calc=evaluate(data,values);
  const errors={...calc.errors,...serverErrors};
  const can=(action:'update'|'submit')=>canEdit(data,now,action,active);
  const writable=!review&&(can('update')||can('submit'));
  const displayedEpoch=epoch.current;
  function reveal(map:Record<string,string>){
    collapse([]);
    const group=data.form.groups.find(g=>map['group:'+g.groupId]||g.criteria.some(c=>map[c.criterionId]));
    const row=group?.criteria.find(c=>map[c.criterionId])??group?.criteria.find(c=>c.kind==='SCORING');
    if(row)setTimeout(()=>fields.current[row.criterionId]?.focus(),120);
    else scroll.current?.scrollToEnd();
  }
  async function save(confirm:boolean){
    if(lock.current||failure||review||displayedEpoch!==epoch.current||!client.access.isCurrent(rights))return;
    const time=Date.parse(data.serverTime)+performance.now()-received.current;
    if(!canEdit(data,time,confirm?'submit':'update',active)){tick(time);note('Không còn trong thời gian tự đánh giá.');return}
    lock.current=true;
    const seq=++epoch.current;
    wait(true);note('');issues({});
    const result=await saveAndCheck(()=>writePersonal(client.session,id,confirm,calc.payload),read);
    if(seq!==epoch.current)return;
    lock.current=false;wait(false);
    if(result.kind==='denied'){denied();return}
    if(result.kind==='invalid'){
      const map:Record<string,string>={};
      if(result.error instanceof SessionError)for(const item of result.error.errors){
        if(item.ballotId&&item.ballotId!==id)continue;
        map[item.criterionId??(item.groupId?'group:'+item.groupId:'ballot')]=item.message;
      }
      issues(map);note('Kiểm tra lại điểm đã nhập.');reveal(map);return;
    }
    changed();
    note(result.kind==='saved'?(confirm?'Đã xác nhận tự đánh giá.':'Đã lưu nháp.'):
      result.kind==='conflict'?'Trạng thái phiếu đã thay đổi.':'Chưa xác minh được lệnh ghi. Hãy đối chiếu bản trên máy chủ.');
    if(result.kind==='saved')edit(false);
    if(result.detail)apply(result.detail,result.kind!=='saved'&&dirty);
    else fail('Cần đọc lại phiếu trước khi tiếp tục.');
    scroll.current?.scrollTo({y:0});
  }
  function submit(confirm:boolean){
    Keyboard.dismiss();
    if(!calc.valid){reveal(calc.errors);return}
    if(!confirm){void save(false);return}
    Alert.alert('Xác nhận tự đánh giá?','Tổng tự chấm '+calc.total+' điểm.\nSau xác nhận, bạn không thể sửa điểm cá nhân.',[
      {text:'Quay lại sửa',style:'cancel'},{text:'Xác nhận',onPress:()=>void save(true)}]);
  }
  return <ScrollView ref={scroll} contentContainerStyle={ui.page} keyboardShouldPersistTaps="handled">
    <Button title="‹  Danh sách phiếu" secondary onPress={leave} disabled={busy}/>
    <Text style={ui.h1}>Phiếu tự đánh giá</Text>
    {!!message&&<Text accessibilityLiveRegion="polite" style={ui.title}>{message}</Text>}
    {!!failure&&<View style={ui.panel}><Text style={ui.body}>{failure}</Text><Button secondary title="Thử đọc lại" disabled={busy} onPress={reload}/></View>}
    {dirty&&<Text style={ui.title}>Thay đổi chưa lưu{!writable?' · Các thay đổi chưa lưu chưa được ghi nhận.':''}</Text>}
    {review&&<View style={ui.panel}>
      <Text style={ui.body}>Bản lưu trên máy chủ đã thay đổi. Hãy đối chiếu các ô trước khi chọn.</Text>
      <Button title="Lấy bản đã lưu" onPress={()=>apply(data)}/>
      <Button title="Giữ phần đang nhập" secondary onPress={()=>compare(false)}/>
    </View>}
    {!failure&&<Button secondary title="Đọc lại phiếu" disabled={busy} onPress={reload}/>}
    <View style={ui.panel}>
      <Text style={ui.title}>{data.roundName}</Text>
      <Text style={ui.muted}>{[data.semesterName,data.className].filter(Boolean).join(' · ')}</Text>
      <Text style={ui.body}>Mở từ {dateTime(data.selfStartAt)}</Text>
      <Text style={ui.body}>{data.extendedDeadline?'Hạn bổ sung':'Hạn tự đánh giá'} · {dateTime(data.effectiveSelfDeadline)}</Text>
      <Text style={ui.title}>{data.published?'Đã công bố':data.selfConfirmed?'Đã xác nhận':data.classLockedAt?'Lớp đã chốt':
        data.draftState==='HIDDEN'?'Chưa đến giờ tự đánh giá':now>=Date.parse(data.effectiveSelfDeadline)?'Đã hết hạn tự đánh giá':
        writable?'Đang tự đánh giá':'Chỉ xem'}</Text>
      {data.draftState==='SAVED'&&<Text style={ui.body}>Bản nháp đã lưu · {data.draftTotal?.replace('.',',')}</Text>}
      <Result item={data}/>
    </View>
    {!!data.form.generalInstructions&&<Text style={ui.body}>{data.form.generalInstructions}</Text>}
    {width<320&&<Text style={ui.muted}>Vuốt ngang trong nhóm để xem đủ cột.</Text>}
    {data.form.groups.map(group=>{
      const key=group.groupId;
      const rows=group.criteria.filter(c=>c.kind==='SCORING');
      const closed=collapsed.includes(key);
      return <View style={[ui.panel,{backgroundColor:'#EDF4FE'}]} key={key}>
        <Pressable accessibilityRole="button" accessibilityState={{expanded:!closed}}
          onPress={()=>collapse(old=>closed?old.filter(v=>v!==key):[...old,key])}>
          <Text style={ui.title}>{closed?'＋':'−'} {group.name}</Text>
          <Text style={ui.muted}>{rows.filter(c=>values[c.criterionId]).length}/{rows.length} tiêu chí · {data.draftState==='HIDDEN'?'—':calc.groupTotals[key]} / {group.maxScore} điểm</Text>
        </Pressable>
        {!!errors['group:'+key]&&<Text style={s.error}>{errors['group:'+key]}</Text>}
        {!closed&&<ScrollView horizontal keyboardShouldPersistTaps="handled"><View style={{width:Math.max(320,width),gap:10,backgroundColor:'white'}}>
          <View style={s.line}><Text style={[ui.muted,s.index]}>STT</Text><Text style={[ui.muted,ui.grow]}>Tiêu chí và hướng dẫn</Text>
            <Text style={[ui.muted,s.max]}>Tối đa</Text><Text style={[ui.muted,s.score]}>Tự chấm</Text></View>
          {group.criteria.map((row,i)=>{
            const cid=row.criterionId;
            if(row.kind==='GUIDANCE')return <Text key={cid} style={[ui.muted,{marginLeft:32}]}>{row.content}</Text>;
            return <View key={cid} style={{gap:6}}>
              <View style={ui.rule}/>
              <View style={s.line}>
                <Text style={[ui.muted,s.index]}>{row.outlineLabel||i+1}</Text>
                <Text style={[ui.body,ui.grow]}>{row.content}</Text>
                <Text style={[ui.body,s.max]}>{row.maxScore}</Text>
                <TextInput ref={el=>{fields.current[cid]=el}} style={[s.score,s.input,!!errors[cid]&&{borderColor:colors.red}]}
                  accessibilityLabel={'Tự chấm '+(row.outlineLabel||i+1)+', tối đa '+row.maxScore+' điểm. '+row.content}
                  accessibilityHint={errors[cid]} editable={writable&&!busy&&!failure}
                  keyboardType="decimal-pad" maxLength={12} placeholder="—" placeholderTextColor={colors.muted}
                  value={focus===cid?values[cid]:displayScore(values[cid],row.maxScore!)}
                  onFocus={()=>setFocus(cid)} onBlur={()=>setFocus('')}
                  onChangeText={v=>{setValues(old=>({...old,[cid]:v}));edit(true);issues({});note('')}}/>
              </View>
              {!!errors[cid]&&<Text style={s.error}>{errors[cid]}</Text>}
              {review&&<Text style={ui.muted}>Máy chủ · {initialValues(data)[cid]||'—'}</Text>}
            </View>;
          })}
        </View></ScrollView>}
      </View>;
    })}
    <Text style={ui.h2}>Tổng tự chấm · {data.draftState==='HIDDEN'?'—':calc.total} / {data.form.maxScore}</Text>
    {!!errors.ballot&&<Text style={s.error}>{errors.ballot}</Text>}
    {busy&&<Loading/>}
    {writable&&!failure&&<View style={ui.row}>
      {can('update')&&<View style={ui.grow}><Button secondary title="Lưu nháp" disabled={busy} onPress={()=>submit(false)}/></View>}
      {can('submit')&&<View style={ui.grow}><Button title="Xác nhận" disabled={busy} onPress={()=>submit(true)}/></View>}
    </View>}
  </ScrollView>;
}
const s=StyleSheet.create({
  line:{flexDirection:'row',alignItems:'flex-start',gap:5},index:{width:30},max:{width:40,textAlign:'center'},
  score:{width:64,textAlign:'center'},input:{minHeight:48,fontSize:16,padding:5,color:colors.ink,borderWidth:1,borderColor:'#A8BAD0',borderRadius:9},
  error:{color:colors.red,fontSize:14,lineHeight:21},
});
