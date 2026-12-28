import {useEffect,useRef,useState,useSyncExternalStore} from 'react';
import {AppState,StatusBar,Text,View} from 'react-native';
import {client,gated,unlock} from './src/auth/client';
import {Login} from './src/auth/Login';
import {Shell,type Services} from './src/home/Shell';
import {authMessage,type AuthAction} from './src/home/navigation';
import {Button,Loading,Notice,colors,ui} from './src/ui';

export default function App() {
  return <View style={{flex:1,backgroundColor:colors.bg,paddingTop:StatusBar.currentHeight,paddingBottom:48}}>
    <StatusBar barStyle="dark-content"/>
    {client?<Root services={client}/>:<View style={ui.center}><Text>Thiếu cấu hình kết nối CTSV.</Text></View>}
  </View>;
}

function Root({services}:{services:Services}){
  const {session,access}=services;
  const state=useSyncExternalStore(access.subscribe,access.getState);
  const [busy,setBusy]=useState<AuthAction|null>('restore');
  const [error,setError]=useState('');
  const [retryLogout,setRetryLogout]=useState(false);
  const lock=useRef(false);
  const signedIn=useRef(false);

  async function run(action:AuthAction,username='',password='',shared=''){
    if(lock.current)return;
    lock.current=true;
    setBusy(action);
    setError('');
    setRetryLogout(false);
    try{
      if(action==='logout'){
        signedIn.current=false;
        await session.logout();
        return;
      }
      if(action==='restore'&&(gated||!await session.restore()))return;
      if(action==='login')await unlock(shared);
      if(action==='login')await session.login(username,password);
      signedIn.current=true;
      await access.load();
    }catch(e){
      setRetryLogout(action==='logout');
      setError(authMessage(e,action));
    }finally{
      setBusy(null);
      lock.current=false;
    }
  }
  useEffect(()=>{
    void run('restore');
    const subscription=AppState.addEventListener('change',state=>{
      if (state==='active' && session.accountId) void access.load('focus');
    });
    return ()=>subscription.remove();
  },[services]);
  const logout=()=>void run('logout');
  if(busy==='restore'||busy==='logout'||state.status==='loading'){
    return <View style={ui.center}><Loading label={busy==='logout'?'Đang đăng xuất…':'Đang xác minh phiên…'}/></View>;
  }
  if(state.status==='ready')return <Shell client={services} rights={state.rights} username={state.profile.username} logout={logout}/>;
  if(state.status==='denied'||state.status==='error')return <View style={ui.center}>
    <Notice retry={()=>void access.load()}>{state.status==='denied'?'Tài khoản chưa có quyền sinh viên.':'Chưa tải được quyền truy cập. Hãy kiểm tra kết nối.'}</Notice>
    <Button title="Đăng xuất mọi thiết bị" danger onPress={logout}/>
  </View>;
  return <>
    <Login busy={busy==='login'} error={error||(!busy&&signedIn.current?'Phiên đã hết hạn. Vui lòng đăng nhập lại.':'')}
      gated={gated} onLogin={(username,password,shared)=>void run('login',username,password,shared)}/>
    {retryLogout&&<Button secondary title="Thử đăng xuất lại" onPress={logout}/>}
  </>;
}
