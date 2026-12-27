import {createContext,useContext} from 'react';

/** @typedef {{id:string,semesterId:string,name:string,code:string,status:string,semesterName:string,academicYear:string|null,onChanged?:()=>void}} BoundRound */
/** @type {import('react').Context<BoundRound|null>} */
export const RoundWorkspaceContext=createContext(null);
export const useBoundRound=()=>useContext(RoundWorkspaceContext);
