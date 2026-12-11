import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { ApiError, createAuthClient } from '../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../shared/api/error-message';
import { useApiTask } from '../../shared/hooks/useApiTask';
import { readCurrentAccount } from '../../features/auth/api/auth-api';
import type { AuthClient } from '../../shared/types/api';
import type { AuthSelfFunction, AuthSelfProfile } from '../../shared/authz/authzTypes';

// One client per tab, shared by all features. Factory remains exported for tests.
const client = createAuthClient();

function normalizeAuthProfile(raw: Record<string, unknown>): AuthSelfProfile {
  const rawFunctions = Array.isArray(raw.functions) ? raw.functions : [];
  const functions: AuthSelfFunction[] = rawFunctions
    .filter((item): item is Record<string, unknown> => item !== null && typeof item === 'object')
    .filter((item) => typeof item.code === 'string')
    .map((item) => ({
      code: item.code as string,
      active: item.active === true,
    }));

  const username = typeof raw.username === 'string' ? raw.username : '';
  const displayName =
    typeof raw.displayName === 'string' && raw.displayName.trim()
      ? raw.displayName
      : typeof raw.fullName === 'string' && raw.fullName.trim()
        ? raw.fullName
        : username;

  return {
    accountId: String(raw.accountId ?? ''),
    username,
    displayName,
    functions,
  };
}

export interface AuthState {
  client: AuthClient;
  me: AuthSelfProfile | null;
  busy: boolean;
  error: string;
  login: (username: string, password: string) => Promise<void>;
  restore: () => Promise<void>;
  logout: () => Promise<void>;
  refreshAccount: () => Promise<AuthSelfProfile | null>;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<AuthSelfProfile | null>(null);
  const [notice, setNotice] = useState('');
  const { busy, error, run } = useApiTask();

  useEffect(() => {
    const unsubTab = client.subscribe(() => {
      setMe(null);
      setNotice('Trạng thái đăng nhập đã thay đổi ở tab khác. Vui lòng tiếp tục đăng nhập.');
    });
    const unsubEnded = client.onSessionEnded((reason: string) => {
      setMe(null);
      const status = reason === 'ACCOUNT_DISABLED' ? 403 : 401;
      setNotice(errorMessage(new ApiError(status, reason)));
    });
    return () => {
      unsubTab();
      unsubEnded();
    };
  }, []);

  const refreshAccount = useCallback(async (): Promise<AuthSelfProfile | null> => {
    const startGen = client.sessionGeneration();
    const raw = await readCurrentAccount(client);
    if (client.sessionGeneration() !== startGen || !client.token()) {
      return null;
    }
    const profile = normalizeAuthProfile(raw);
    setMe(profile);
    return profile;
  }, []);

  const login = useCallback(
    async (username: string, password: string) => {
      await run(async () => {
        setNotice('');
        await client.login(username, password);
        await refreshAccount();
      });
    },
    [refreshAccount, run],
  );

  const restore = useCallback(async () => {
    await run(async () => {
      setNotice('');
      await client.refresh();
      await refreshAccount();
    });
  }, [refreshAccount, run]);

  const logout = useCallback(async () => {
    await run(async () => {
      await client.logout();
      setMe(null);
      setNotice('');
    });
  }, [run]);

  return (
    <AuthContext.Provider
      value={{
        client,
        me,
        busy,
        error: error || notice,
        login,
        restore,
        logout,
        refreshAccount,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthState {
  const value = useContext(AuthContext);
  if (!value) {
    throw new Error('AuthProvider is required');
  }
  return value;
}
