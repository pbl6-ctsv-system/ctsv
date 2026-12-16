import type {Group} from './grouped-round';
export type FundBasis={group:Group;membershipRevision:number;formatVersion:1|2;semesterId:string;cohortId:string;groupId:string;programmeIds:string[];openingBalanceRootId:string;openingBalance:string;openingBalanceBasis:string|null;rate:'0.08';rounding:'NONE';financialRevision:string};
export type FundVersion={id:string;version:number;previousVersionId:string|null;studentCount:number;totalTuition:string;openingBalance:string;generatedFund:string;budget:string;sourceRevision:string;basis:FundBasis;createdBy:string;createdAt:string};
export type Fund={rootId:string|null;semesterId:string;cohortId:string;groupId:string;sourceOpeningBalance:string|null;current:FundVersion|null};
export type GroupFund={group:Group;fund:Fund;fundEtag:string};
export type FundList={allowedActions?:readonly string[];roundEtag:string;semesterId:string;groups:GroupFund[]};
export type FundPreview={allowedActions?:readonly string[];group:Group;fundEtag:string;roundEtag:string;previewRevision:string;studentCount:number;totalTuition:string;openingBalance:string;generatedFund:string;budget:string;currentVersionId:string|null};
export type FundSaved={fund:Fund;fundEtag:string;changed:boolean};
export type FundHistory={items:FundVersion[];page:number;size:number;totalElements:number};
