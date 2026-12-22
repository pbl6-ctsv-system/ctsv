import {createContext,useContext} from 'react';
export const MghpPermissions=createContext<readonly string[]>([]);
export function useMghpCan(permission:string){return useContext(MghpPermissions).includes(permission);}
