import type {Session} from '../auth/session';

type Reader=Pick<Session,'get'>;
type Round={
  id:string;code:string;name:string;status:'open'|'closed'|'completed';
  opensAt:string|null;submissionDeadline:string|null;reviewDeadline:string|null;
};
type Message={
  id:string;title:string|null;content:string|null;important:boolean|null;
  publishedAt:string|null;createdAt:string|null;deadline:string|null;readAt:string|null;
};
type Detail=Round&{description:string|null;policyVersions:unknown[]};
type Page={page:number;size:number;totalElements:number;hasMore?:boolean;items:unknown[]};
const base='/api/ctsv/mghp/ca-nhan/';
const size=10;
const id=(s:unknown)=>typeof s==='string'&&/^[1-9]\d{0,18}$/.test(s)&&BigInt(s)<=9223372036854775807n;
const text=(s:unknown)=>typeof s==='string'&&!!s.trim();
const nullableText=(s:unknown)=>s===null||typeof s==='string';
const date=(s:unknown)=>s===null||typeof s==='string'&&Number.isFinite(Date.parse(s));

function check(valid:unknown):asserts valid{
  if(!valid)throw Error('INVALID_MGHP_FEED');
}

function round(value:unknown){
  const item=value as Round;
  check(item&&id(item.id)&&text(item.name)&&text(item.code)&&['open','closed','completed'].includes(item.status)
    &&[item.opensAt,item.submissionDeadline,item.reviewDeadline].every(date)
    &&!('configLockedAt' in item)&&!('schedule' in item)&&!('completionPublicationId' in item));
  return item;
}

function message(value:unknown){
  const item=value as Message;
  check(item&&id(item.id)&&nullableText(item.title)&&nullableText(item.content)
    &&(item.important===null||typeof item.important==='boolean')
    &&[item.publishedAt,item.createdAt,item.deadline,item.readAt].every(date));
  const {id:messageId,title,content,important,publishedAt,createdAt,deadline,readAt}=item;
  return {id:messageId,title,content,important,publishedAt,createdAt,deadline,readAt};
}

export async function feed(session:Reader,inbox:boolean,page:number){
  check(Number.isSafeInteger(page)&&page>=0&&page<=2147483647&&(inbox||page*size<=100000));
  const path=base+(inbox?'toi/thong-bao':'dot-xet')+'?page='+page+'&size='+size;
  const data=await session.get<Page>(path);
  check(data&&data.page===page&&data.size===size&&Array.isArray(data.items)
    &&Number.isSafeInteger(data.totalElements)&&data.totalElements>=0
    &&data.items.length===Math.max(0,Math.min(size,data.totalElements-page*size)));
  const hasMore=(page+1)*size<data.totalElements;
  check(inbox||data.hasMore===hasMore);
  const items=inbox?data.items.map(message):data.items.map(round);
  check(new Set(items.map(item=>item.id)).size===items.length);
  return {items,hasMore:hasMore&&(inbox||(page+1)*size<=100000),pages:Math.ceil(data.totalElements/size)};
}

export async function roundDetail(session:Reader,key:string){
  check(id(key));
  const data=await session.get<Detail>(base+'dot-xet/'+key);
  check(round(data).id===key&&nullableText(data.description)&&Array.isArray(data.policyVersions));
  return data;
}
