import {createContext} from 'react';

// Layout state only; menu entries and access decisions remain with the registry.
export const SidebarCollapsedContext=createContext(false);
