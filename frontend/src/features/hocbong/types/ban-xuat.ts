import type {ResultGroup} from './run';
export type ExportSelection={mode:'all'}|{mode:'explicit';resultIds:string[]};
export type SelectionInput={resultHash:string;selection:ExportSelection};
export type SelectionPreview={runId:string;resultHash:string;resultIds:string[];groups:ResultGroup[];selectedCount:number;totalAmount:string|null};
export type SavedSelection=SelectionPreview&{id:string;version:number;requestId:string;createdBy:string;createdAt:string};
export type ExportRecord={id:string;runId:string;selectionId:string;templateVersion:'KKHT-PRE-COUNCIL-1';createdBy:string;createdAt:string};
export type ExportIntent={accountId:string;roundId:string;runId:string;input:SelectionInput;selectionRequestId:string;exportRequestId:string;selectionId:string|null};
