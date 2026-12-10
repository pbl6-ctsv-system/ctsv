export type ObservationStatus='not-read'|'loading'|'current'|'error'|'blocked'|'unknown';
export type Observation<T>={status:ObservationStatus;value:T|null};
export type FundSummary={status:ObservationStatus|'stored'|'missing'|'unconfirmed'|'changed';totalCount:number;storedCount:number;missingBalanceCount:number;unconfirmedCount:number;changedCount:number};
