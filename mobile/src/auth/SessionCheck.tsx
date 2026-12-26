import {useEffect, useRef, useState, useSyncExternalStore} from 'react';
import {ActivityIndicator, KeyboardAvoidingView, Pressable, ScrollView, StyleSheet, Text, TextInput, View} from 'react-native';
import {SessionError} from './session';
import type {Rights} from './rights';
import type {client} from './client';
import {probe} from './probe';

type Result = Awaited<ReturnType<typeof probe>>;

function describe(error:unknown) {
  if (!(error instanceof SessionError)) return 'Không thể xác minh phiên. Vui lòng thử lại.';
  if (error.status === 0) return error.code === 'SESSION_STORAGE_ERROR'
    ? 'Không lưu được trạng thái phiên trên thiết bị.'
    : 'Mất kết nối hoặc không xác minh được HTTPS. Kiểm tra kết nối DEV.';
  if (error.status === 401) return 'Đăng nhập không thành công hoặc phiên đã hết hạn.';
  return 'Yêu cầu bị từ chối · ' + error.status + ' · ' + error.code;
}

export function SessionCheck({session,access}:NonNullable<typeof client>) {
  const state = useSyncExternalStore(access.subscribe,access.getState);
  const [user,setUser] = useState('');
  const [password,setPassword] = useState('');
  const [busy,setBusy] = useState(true);
  const [message,setMessage] = useState('');
  const [result,setResult] = useState<Result & {rights:Rights}>();
  const [notice,setNotice] = useState('');
  const [retryLogout,setRetryLogout] = useState(false);
  const lock = useRef(false);

  async function run(action:'restore'|'login'|'refresh'|'check'|'parallel'|'logout') {
    if (lock.current || !session) return;
    lock.current = true;
    setBusy(true);
    setMessage('');
    setNotice('');
    setRetryLogout(false);
    setResult(undefined);
    try {
      if (action === 'restore' && !await session.restore()) return;
      if (action === 'logout') {
        setUser('');
        await session.logout();
        setNotice('Đã kết thúc phiên trên ứng dụng.');
        return;
      }
      if (action === 'login') {
        if (!user.trim() || !password) { setMessage('Nhập đủ tài khoản và mật khẩu.'); return; }
        setPassword('');
        await session.login(user.trim(),password);
      }
      if (action === 'refresh') await session.refresh();
      if (action === 'parallel') {
        await Promise.all(Array.from({length:5},()=>session.get('/api/xac-thuc/toi')));
      }
      await access.load();
      const loaded = access.getState();
      if (loaded.status !== 'ready') return;
      const data = await probe(session,loaded.rights);
      if (!access.isCurrent(loaded.rights)) return;
      setResult({...data,rights:loaded.rights});
      setNotice(({restore:'Đã khôi phục phiên',login:'Đăng nhập thành công',refresh:'Đã làm mới phiên',
        parallel:'5 lượt đọc thành công',check:'Đã kiểm tra quyền'})[action]);
    } catch (e) {
      if (action === 'logout') {
        setRetryLogout(true);
        setMessage(e instanceof SessionError && e.code === 'SESSION_STORAGE_ERROR'
          ? 'Không lưu được trạng thái đăng xuất. Phiên có thể mở lại. Hãy kiểm tra bộ nhớ và thử lại.'
          : 'Đã thoát cục bộ. Chưa xác minh thu hồi trên máy chủ.');
      } else setMessage(describe(e));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  useEffect(()=>{void run('restore')},[]);
  function button(label:string,action:Parameters<typeof run>[0],secondary=false) {
    return <Pressable accessibilityRole="button" disabled={busy} onPress={()=>void run(action)}
      style={({pressed})=>[styles.button,secondary && styles.secondary,(pressed || busy) && styles.muted]}>
      <Text style={[styles.buttonText,secondary && styles.dark]}>{label}</Text>
    </Pressable>;
  }
  return <KeyboardAvoidingView behavior="height" style={{flex:1}}>
    <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.page}>
      <View style={styles.brand}><View style={styles.logo}><Text style={styles.buttonText}>DUT</Text></View>
        <Text style={styles.name}>CÔNG TÁC SINH VIÊN</Text></View>
      <Text style={styles.title}>{session.accountId ? 'Phiên đăng nhập' : 'Đăng nhập'}</Text>
      <Text style={styles.intro}>Trường Đại học Bách khoa · Đại học Đà Nẵng</Text>
      {busy && <ActivityIndicator size="large" color="#12569b" accessibilityLabel="Đang kiểm tra phiên"/>}
      {!!message && <Text accessibilityRole="alert" style={styles.error}>{message}</Text>}
      {state.status === 'denied' && <Text style={styles.error}>Tài khoản chưa có quyền sinh viên.</Text>}
      {state.status === 'error' && <Text style={styles.error}>Chưa tải được quyền. Hãy kiểm tra lại.</Text>}
      {!!notice && (!result || access.isCurrent(result.rights)) && <Text style={styles.success}>{notice}</Text>}
      {!busy && retryLogout && button('Thử đăng xuất lại','logout',true)}
      {!busy && (!session.accountId ? <>
        <Text style={styles.label}>Tài khoản</Text>
        <TextInput accessibilityLabel="Tài khoản" autoCapitalize="none" autoCorrect={false} value={user}
          onChangeText={setUser} style={styles.input} placeholder="Nhập tài khoản trường" placeholderTextColor="#65748a"/>
        <Text style={styles.label}>Mật khẩu</Text>
        <TextInput accessibilityLabel="Mật khẩu" value={password} onChangeText={setPassword}
          autoCorrect={false} secureTextEntry autoComplete="off" importantForAutofill="no"
          style={styles.input} placeholder="Nhập mật khẩu" placeholderTextColor="#65748a"
          onSubmitEditing={()=>void run('login')}/>
        {button('Đăng nhập','login')}
      </> : <>
        {result && access.isCurrent(result.rights) && <View style={styles.panel}>
          <Text style={styles.label}>Danh tính · {result.student?'Sinh viên':'Chưa liên kết sinh viên'}</Text>
          <Text style={styles.line}>ĐRL cá nhân · {result.drl}</Text>
          <Text style={styles.line}>Lớp trưởng · {result.leader}</Text>
          <Text style={styles.intro}>Số liệu trang đầu theo quyền hiện tại</Text>
        </View>}
        {button('Kiểm tra quyền','check')}
        {button('Làm mới phiên','refresh',true)}
        {button('Kiểm tra 5 lượt đọc','parallel',true)}
        {button('Đăng xuất mọi thiết bị','logout',true)}
      </>)}
      <Text style={styles.foot}>CTSV MOBILE    /    ANDROID DEV    /    G1</Text>
    </ScrollView>
  </KeyboardAvoidingView>;
}

const styles = StyleSheet.create({
  page:{flexGrow:1,backgroundColor:'#f5f8fc',paddingHorizontal:24,paddingTop:72,paddingBottom:44},
  brand:{flexDirection:'row',alignItems:'center',gap:12,marginBottom:48},
  logo:{backgroundColor:'#124f91',paddingVertical:12,paddingHorizontal:9,borderRadius:12},
  name:{fontWeight:'700',color:'#134776',letterSpacing:1.3,fontSize:13},
  title:{fontSize:32,lineHeight:42,fontWeight:'700',color:'#102946'},
  intro:{fontSize:14,lineHeight:22,color:'#50627a',marginTop:6,marginBottom:18},
  label:{fontSize:15,fontWeight:'600',color:'#163455',marginTop:12},
  input:{marginVertical:8,backgroundColor:'white',borderWidth:1,borderColor:'#bdcddd',borderRadius:12,padding:15,fontSize:16,color:'#132e4d'},
  button:{backgroundColor:'#124f91',marginTop:14,borderRadius:12,padding:16,alignItems:'center'},
  secondary:{backgroundColor:'#e1ecf8'},dark:{color:'#174a82'},muted:{opacity:0.6},
  buttonText:{color:'white',fontSize:16,fontWeight:'700'},
  error:{color:'#a52821',lineHeight:22},success:{color:'#006749',fontWeight:'600'},
  panel:{marginTop:16,paddingHorizontal:16,borderRadius:16,backgroundColor:'white'},
  line:{color:'#24415f',marginVertical:6,fontSize:15},
  foot:{fontSize:11,letterSpacing:1,color:'#5b6d83',textAlign:'center',marginTop:46},
});
