export type ObservationStatus='not-read'|'loading'|'current'|'error'|'blocked'|'unknown';
export type Observation<T>={status:ObservationStatus;value:T|null};
export type DataSummary={status:ObservationStatus|'valid'|'issues'|'readonly';studentCount:number|null;notAssessedCount:number|null;errorCount:number|null};
export type FundSummary={status:ObservationStatus|'stored'|'missing'|'unconfirmed'|'changed';totalCount:number;storedCount:number;missingBalanceCount:number;unconfirmedCount:number;changedCount:number;tuitionMismatch:boolean};
