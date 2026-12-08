import type {ReactNode} from 'react';
import {Icon} from '../../shared/ui/index.tsx';
import {LoadState,ReadError} from './api.tsx';
import {SourceState} from './OrganizationCommon.tsx';
export function DataRegion({loading,hasData,error,onRetry,source=false,children}:{loading:boolean;hasData:boolean;error:Error|null;onRetry:()=>void;source?:boolean;children:ReactNode}) {
  return <div className="dr-data-region" aria-busy={loading}>
    {loading&&<div className={hasData?'dr-refresh-status':'dr-data-loading'} role="status"><Icon name="loader-circle"/><span>{hasData?'Đang cập nhật…':'Đang tải danh sách…'}</span></div>}
    {hasData?<><ReadError error={error} onRetry={onRetry}/>{children}</>:error?(source?<SourceState error={error} onRetry={onRetry}/>:<LoadState error={error} reload={onRetry}/>):null}
  </div>;
}
