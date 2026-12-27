import {type ComponentRef,useEffect,useRef,useState} from 'react';
import {Alert,BackHandler,Keyboard,KeyboardAvoidingView,StatusBar,Pressable,ScrollView,StyleSheet,Text,TextInput,View} from 'react-native';
import type {ScreenProps} from '../home/Shell';
import {access} from '../auth/rights';
import {SessionError} from '../auth/session';
import {Button,Chevron,ScreenHeader,colors,dateTime,Loading,Notice,ui} from '../ui';
import {canEdit,saveAndCheck,reconcile} from './ballot';
import {getPersonal,writePersonal,type PersonalDetail} from './personal';
import {displayScore,evaluate,initialValues} from './score';
import {entryPlan} from './entry-plan';
import {Result} from './Result';

type Props=ScreenProps&{id:string;changed:()=>void};
export function Ballot({client,rights,id,back,changed}:Props){
  const [detail,setDetail]=useState<PersonalDetail>();
  const [values,setValues]=useState<Record<string,string>>({});
  const [collapsed,collapse]=useState<string[]>([]);
  const [showGuide,setShowGuide]=useState(false);
  const [hint,setHint]=useState('');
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
  const [keyboard,setKeyboard]=useState(false);
  useEffect(()=>{
    const shown=Keyboard.addListener('keyboardDidShow',()=>setKeyboard(true));
    const hidden=Keyboard.addListener('keyboardDidHide',()=>setKeyboard(false));
    return ()=>{shown.remove();hidden.remove()};
  },[]);
  const offset=useRef(0);
  useEffect(()=>{
    if(!focus)return;
    const align=()=>scroll.current?.measureInWindow((_,top,__,height)=>{
      fields.current[focus]?.measureInWindow((_,y,__,h)=>{
        if(y+h>top+height-24||y<top+18)
          scroll.current?.scrollTo({y:Math.max(0,offset.current+y-top-height/2),animated:false});
      });
    });
    const listener=Keyboard.addListener('keyboardDidShow',align);
    const timer=setTimeout(align,350);
    return ()=>{listener.remove();clearTimeout(timer)};
  },[focus,keyboard]);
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
    <ScreenHeader title="Phiếu tự đánh giá" back={leave} backLabel="Danh sách phiếu" disabled={busy}/>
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
    Alert.alert('Xác nhận tự đánh giá?','Tổng tự chấm '+calc.total+' điểm.'+(calc.empty?' Còn '+calc.empty+' ô trống.':'')+'\nSau xác nhận, bạn không thể sửa điểm cá nhân.',[
      {text:'Quay lại sửa',style:'cancel'},{text:'Xác nhận',onPress:()=>void save(true)}]);
  }
  const plan=entryPlan(data.form.groups,values);
  const editable=writable&&!failure;
  const hidden=data.draftState==='HIDDEN';
  function focusField(cid:string){
    collapse(old=>old.filter(key=>!data.form.groups.find(g=>g.groupId===key)?.criteria.some(c=>c.criterionId===cid)));
    setTimeout(()=>fields.current[cid]?.focus(),100);
  }
  function change(cid:string,value:string){
    if(lock.current||!editable)return;
    setValues(old=>({...old,[cid]:value}));
    edit(true);issues({});note('');
  }
  const header=<ScreenHeader title="Phiếu tự đánh giá" back={leave} backLabel="Danh sách phiếu" disabled={busy}
    right={<Pressable style={s.refresh} accessibilityLabel="Đọc lại phiếu" accessibilityRole="button"
      disabled={busy} onPress={reload}><Text style={{fontSize:25,color:colors.blue}}>↻</Text></Pressable>}/>;
  return <KeyboardAvoidingView style={ui.grow} behavior="padding" keyboardVerticalOffset={StatusBar.currentHeight??0}>
    {!keyboard&&<View style={s.header}>{header}</View>}
    <ScrollView ref={scroll} contentContainerStyle={[ui.page,{paddingTop:4,gap:12}]} keyboardShouldPersistTaps="handled"
      onScroll={e=>{offset.current=e.nativeEvent.contentOffset.y}} scrollEventThrottle={32}>
      {!!message&&<Text accessibilityLiveRegion="polite" style={ui.title}>{message}</Text>}
      {!!failure&&<Notice retry={reload}>{failure}</Notice>}
      {review&&<View style={ui.panel}>
        <Text style={ui.body}>Bản lưu trên máy chủ đã thay đổi. Hãy đối chiếu các ô trước khi chọn.</Text>
        <Button title="Lấy bản đã lưu" onPress={()=>apply(data)}/>
        <Button title="Giữ phần đang nhập" secondary onPress={()=>compare(false)}/>
      </View>}
      <View style={s.summary}>
        <Text style={ui.title}>{data.semesterName||data.roundName}</Text>
        <Text style={ui.muted}>{[data.semesterName&&data.roundName,data.className].filter(Boolean).join(' · ')}</Text>
        <Text style={ui.muted}>{hidden?'Mở từ '+dateTime(data.selfStartAt):(data.extendedDeadline?'Hạn bổ sung':'Hạn tự đánh giá')+' · '+dateTime(data.effectiveSelfDeadline)}</Text>
        {editable?<Pressable accessibilityRole="button" disabled={!plan.empty||busy}
          accessibilityLabel={'Đã nhập '+plan.filled+' trên '+plan.total+' tiêu chí. Đến ô còn trống'}
          onPress={()=>plan.empty&&focusField(plan.empty)} style={{gap:7,paddingVertical:8}}>
          <View style={s.line}><Text style={[ui.title,ui.grow]}>Đã nhập {plan.filled}/{plan.total}</Text>
            {!!plan.empty&&<Text style={s.link}>Ô còn trống ›</Text>}</View>
          <View style={s.track}><View style={[s.fill,{width:(100*plan.filled/plan.total)+'%' as `${number}%`}]}/></View>
        </Pressable>:<>
          <Text style={ui.title}>{data.published?'Đã công bố':data.selfConfirmed?'Đã xác nhận':data.classLockedAt?'Lớp đã chốt':
            hidden?'Chưa đến giờ tự đánh giá':now>=Date.parse(data.effectiveSelfDeadline)?'Đã hết hạn tự đánh giá':'Chỉ xem'}</Text>
          <Result item={data}/>
        </>}
        {editable&&(data.classTotal!==null||data.officeTotal!==null||data.finalScore!==null)&&<Result item={data}/>}
        {data.draftState==='SAVED'&&<Text style={ui.muted}>Nháp đã lưu · {data.draftTotal?.replace('.',',')??'—'} điểm</Text>}
        {dirty&&!editable&&<Text style={s.error}>Các thay đổi trên máy chưa được ghi nhận.</Text>}
      </View>
      {!!data.form.generalInstructions&&<View>
        <Pressable accessibilityRole="button" accessibilityState={{expanded:showGuide}}
          style={[s.line,{minHeight:44}]} onPress={()=>setShowGuide(!showGuide)}>
          <Text style={s.link}>Hướng dẫn chung</Text><Chevron expanded={showGuide}/>
        </Pressable>
        {showGuide&&<Text style={s.hint}>{data.form.generalInstructions}</Text>}
      </View>}
      {data.form.groups.map(group=>{
        const key=group.groupId;
        const rows=group.criteria.filter(c=>c.kind==='SCORING');
        const closed=collapsed.includes(key);
        return <View style={s.group} key={key}>
          <Pressable accessibilityRole="button" accessibilityState={{expanded:!closed}}
            style={s.line} onPress={()=>collapse(old=>closed?old.filter(v=>v!==key):[...old,key])}>
            <View style={[ui.grow,{gap:4}]}>
              <Text style={ui.title}>{group.name}</Text>
              <Text style={ui.muted}>{!hidden&&rows.filter(c=>values[c.criterionId]).length+'/'+rows.length+' tiêu chí · '}{hidden?'—':calc.groupTotals[key]} / {group.maxScore} điểm</Text>
            </View>
            <Chevron expanded={!closed}/>
          </Pressable>
          {!!errors['group:'+key]&&<Text style={s.error}>{errors['group:'+key]}</Text>}
          {!closed&&group.criteria.map((row,i)=>{
            const cid=row.criterionId;
            if(row.kind==='GUIDANCE')return null;
            const hints=plan.hints.get(cid);
            const expanded=hint===cid;
            const next=plan.next(cid);
            const label=row.outlineLabel||String(i+1);
            return <View key={cid} style={{gap:5}}>
              <View style={ui.rule}/>
              <View style={s.criterion}>
                <Pressable style={[ui.grow,{minHeight:44,justifyContent:'center'}]} disabled={!hints}
                  accessibilityRole={hints?'button':'text'} accessibilityState={hints?{expanded}:undefined}
                  onPress={()=>setHint(expanded?'':cid)}>
                  <Text style={ui.body}><Text style={s.link}>{label}  </Text>{row.content}
                    {!!hints&&<Text style={s.hintLink}>{expanded?'   Ẩn gợi ý':'   Gợi ý'}</Text>}
                  </Text>
                </Pressable>
                <View style={s.value}>
                  {editable?<TextInput ref={el=>{fields.current[cid]=el}}
                    accessibilityLabel={'Tự chấm '+label+', tối đa '+row.maxScore+' điểm. '+row.content}
                    accessibilityHint={errors[cid]} editable={!busy} keyboardType="decimal-pad"
                    maxLength={12} selectTextOnFocus placeholder="—" placeholderTextColor={colors.muted}
                    hitSlop={6} style={[s.score,s.input,focus===cid&&s.active,!!errors[cid]&&{borderColor:colors.red}]}
                    value={focus===cid?values[cid]:displayScore(values[cid],row.maxScore!)}
                    onFocus={()=>setFocus(cid)} onBlur={()=>setFocus(old=>old===cid?'':old)}
                    onChangeText={v=>change(cid,v)} returnKeyType={next?'next':'done'}
                    submitBehavior={next?'submit':'blurAndSubmit'} onSubmitEditing={next?()=>focusField(next):undefined}/>:
                    <Text style={s.score}>{hidden?'—':displayScore(values[cid],row.maxScore!)||'—'}</Text>}
                  <Text style={ui.muted}>/ {row.maxScore?.replace('.',',')}</Text>
                </View>
              </View>
              {!!errors[cid]&&<Text accessibilityRole="alert" style={s.error}>{errors[cid]}</Text>}
              {expanded&&hints&&<Text style={s.hint}>{hints.join('\n\n')}</Text>}
              {review&&<Text style={ui.muted}>Đang nhập · {values[cid]||'—'}   Máy chủ · {initialValues(data)[cid]||'—'}</Text>}
            </View>;
          })}
        </View>;
      })}
      {busy&&<Loading/>}
    </ScrollView>
    {editable&&<View style={s.footer}>
      <View style={s.line}>
        <Text style={[ui.title,ui.grow]}>Tổng {calc.total} / {data.form.maxScore}</Text>
        {dirty&&<Text style={ui.muted}>Chưa lưu</Text>}
      </View>
      {!!(errors.ballot||Object.keys(errors).length)&&!(keyboard&&errors[focus])&&<Pressable onPress={()=>reveal(errors)}><Text style={s.error}>{errors.ballot||Object.values(errors)[0]}</Text></Pressable>}
      <View style={s.line}>
        {can('update')&&<View style={ui.grow}><Button secondary title="Lưu nháp" disabled={busy} onPress={()=>submit(false)}/></View>}
        {can('submit')&&<View style={ui.grow}><Button title="Xác nhận" disabled={busy} onPress={()=>submit(true)}/></View>}
      </View>
    </View>}
  </KeyboardAvoidingView>;
}
const s=StyleSheet.create({
  hint:{...ui.muted,backgroundColor:'#EDF4FC',padding:12,borderRadius:10},
  hintLink:{color:colors.blue,fontSize:14,fontWeight:'500'},
  criterion:{flexDirection:'row',alignItems:'center',gap:12,minHeight:48,paddingTop:4},
  value:{flexDirection:'row',alignItems:'center',gap:5},
  score:{fontSize:15,fontWeight:'400',textAlign:'center',color:colors.ink,fontVariant:['tabular-nums']},
  input:{width:54,height:36,
    borderColor:'#C6D2E2',backgroundColor:'#F7F9FC',borderRadius:9,borderWidth:1,padding:3},
  active:{backgroundColor:'white',borderColor:colors.blue,borderWidth:1.5},
  header:{paddingHorizontal:20,width:'100%',maxWidth:680,alignSelf:'center'},
  refresh:{width:48,height:48,alignItems:'center',justifyContent:'center'},
  line:{flexDirection:'row',alignItems:'center',gap:8,minHeight:24},
  summary:{gap:4,paddingVertical:6},
  group:{padding:14,gap:9,backgroundColor:'white',borderRadius:18},
  track:{height:6,borderRadius:3,backgroundColor:'#DFE6EF',overflow:'hidden'},
  fill:{height:6,borderRadius:3,backgroundColor:colors.blue},
  link:{color:colors.blue,fontWeight:'600',fontSize:15},
  footer:{backgroundColor:'white',borderTopWidth:StyleSheet.hairlineWidth,borderColor:colors.line,
    gap:6,paddingVertical:8,paddingHorizontal:16,alignSelf:'center',width:'100%',maxWidth:680},
  error:{color:colors.red,fontSize:14,lineHeight:19},
});
