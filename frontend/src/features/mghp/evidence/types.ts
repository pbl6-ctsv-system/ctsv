import type {AuthClient} from '../../../shared/types/api';
import type {evidenceApi} from './api.mjs';
export type Row=Record<string,any>;
export type Api=ReturnType<typeof evidenceApi>;
export type Resource={data:Row;tag:string};
export type Go=(kind:'dashboard'|'duty'|'context'|'request'|'create',id?:string)=>void;
export type Run=(action:()=>Promise<void>,message?:string)=>Promise<boolean>;
export type ChildProps={client:AuthClient;api:Api;resource:Resource;staff:boolean;busy:boolean;run:Run;go:Go;changed:(next:Resource)=>void};
