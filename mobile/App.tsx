import {useEffect} from 'react';
import {AppState,Text} from 'react-native';
import {client} from './src/auth/client';
import {SessionCheck} from './src/auth/SessionCheck';

export default function App() {
  useEffect(()=>{
    const subscription=AppState.addEventListener('change',state=>{
      if (state==='active' && client?.session.accountId) void client.access.load('focus');
    });
    return ()=>subscription.remove();
  },[]);
  return client ? <SessionCheck {...client}/> : <Text>Thiếu cấu hình kết nối CTSV.</Text>;
}
