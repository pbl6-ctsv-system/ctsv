export type ListReadFilters={academicYear?:string;state?:string;q?:string;entryType?:string};
export function listFilterParams(filters?:ListReadFilters):URLSearchParams;
