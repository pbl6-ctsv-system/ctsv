import {createContext,useContext} from 'react';
export const HocBongPermissions=createContext<readonly string[]>([]);
/** Bootstrap restricts the area; response actions additionally restrict the current object. */
export function useHocBongAction(value:unknown,action:string,permission:string){
 const permissions=useContext(HocBongPermissions);
 return permissions.includes(permission)&&hasHocBongAction(value,action);
}
export function hasHocBongAction(value:unknown,action:string):boolean{
 return !!value&&typeof value==='object'&&'allowedActions' in value&&Array.isArray(value.allowedActions)&&value.allowedActions.includes(action);
}
