import {useCallback,useEffect,useMemo,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import type {Round} from '../types/rounds';
import {roundPublishApi} from '../api/round-publish';
import {canPublishRound,publishError} from '../model/round-publish.mjs';
import {Banner,Button,Card} from '../ui';
import {PublishRoundDialog} from './PublishRoundDialog';
export function RoundPublicationPanel({client,round,locked,onRefresh}:{client:AuthClient;round:Round;locked:boolean;onRefresh:()=>Promise<unknown>}){
 const api=useMemo(()=>roundPublishApi(client),[client]);
 const [canPublish,setCanPublish]=useState(false),[error,setError]=useState(''),[revision,setRevision]=useState(0),[open,setOpen]=useState(false);
 useEffect(()=>{const abort=new AbortController();setCanPublish(false);setError('');if(round.trangThai!=='DA_DUYET_KY')return()=>abort.abort();void api.canPublish(abort.signal).then(allowed=>{if(!abort.signal.aborted)setCanPublish(allowed);}).catch(e=>{if(!abort.signal.aborted)setError(publishError(e));});return()=>abort.abort();},[api,round.id,round.trangThai,revision]);
 const published=useCallback(async()=>{await onRefresh();},[onRefresh]);
 if(round.trangThai!=='DA_DUYET_KY')return null;
 return <>
  {error&&<Banner tone="warning" title="Chưa xác minh được quyền phát hành" action={<Button onClick={()=>setRevision(v=>v+1)}>Thử lại</Button>}>{error}</Banner>}
  {canPublishRound(round,canPublish)&&<Card title="Phát hành đợt" description="Thông báo đã được Phó phòng duyệt và ký. Kiểm tra tài khoản trước khi gửi lịch và mẫu biên bản." action={<Button variant="primary" icon="send" disabled={locked} onClick={()=>setOpen(true)}>Phát hành đợt</Button>}/>}
  {open&&<PublishRoundDialog api={api} dotId={round.id} tenDot={round.tenDot} onPublished={published} onClose={()=>{setOpen(false);setRevision(v=>v+1);}}/>}
 </>;
}
