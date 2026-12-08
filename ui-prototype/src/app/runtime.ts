import type { DemoAccount } from '../features/auth/demoAccounts.ts';
import type { AuthzStore } from '../shared/authz/AuthzStore.ts';
export interface SimulationControls {
  isDegraded: () => boolean;
  isChanged: () => boolean;
  setDegraded: (enabled: boolean) => void;
  setChanged: (enabled: boolean) => void;
}
export interface AuthSession { account: DemoAccount; store: AuthzStore; simulation?: SimulationControls }
export interface AppRuntime { signIn: (username: string, password: string) => Promise<AuthSession> }
