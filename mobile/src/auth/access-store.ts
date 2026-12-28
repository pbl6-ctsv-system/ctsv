import type {Session} from './session';
import {parseRights, type Rights} from './rights.ts';

const path = '/api/ctsv/nen-tang/toi/quyen-han';
type Client = Pick<Session, 'accountId' | 'get' | 'onInvalidated' | 'onResponse'>;
type Profile = {accountId: string; username: string; active: boolean};
type Trigger = 'manual' | 'focus' | 'required' | 'revision';
type State =
  | {status: 'signedOut' | 'loading' | 'denied' | 'error'}
  | {status: 'ready'; profile: Profile; rights: Rights};

export class AccessStore {
  private state: State = {status:'signedOut'};
  private listeners = new Set<() => void>();
  private pending?: Promise<void>;
  private generation = 0;
  private lastFocus = -Infinity;
  private lastRequired = -Infinity;
  private client: Client;
  private now: () => number;

  constructor(client: Client, now = Date.now) {
    this.client = client;
    this.now = now;
    client.onInvalidated = this.clear;
    client.onResponse = event => {
      if (event.path === path || this.state.status !== 'ready') return;
      if (event.status === 403 && event.action === 'RELOAD_CAPABILITIES') {
        void this.load('required');
      } else if (event.revision && event.revision !== this.state.rights.authzRevision) {
        void this.load('revision');
      }
    };
  }

  getState = () => this.state;
  isCurrent(rights: Rights) {
    return this.state.status === 'ready' && this.state.rights === rights;
  }
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };

  private publish(next: State) {
    this.state = next;
    for (const listener of this.listeners) listener();
  }

  private clear = () => {
    this.generation++;
    this.pending = undefined;
    this.lastFocus = this.lastRequired = -Infinity;
    this.publish({status:'signedOut'});
  };

  load = (trigger: Trigger = 'manual'): Promise<void> => {
    const account = this.client.accountId;
    if (!account) {
      this.clear();
      return Promise.resolve();
    }
    if (this.pending) return this.pending;
    const now = this.now();
    if (trigger === 'focus') {
      if (now - this.lastFocus < 30_000) return Promise.resolve();
      this.lastFocus = now;
    }
    if (trigger === 'required') {
      if (now - this.lastRequired < 5_000) return Promise.resolve();
      this.lastRequired = now;
    }
    const generation = this.generation;
    const previous = this.state;
    const current = () => generation === this.generation && account === this.client.accountId;
    const run = async () => {
      try {
        const profile = previous.status === 'ready' ? previous.profile
          : await this.client.get<Profile>('/api/xac-thuc/toi');
        if (!current()) return;
        if (profile.accountId !== account || profile.active !== true || typeof profile.username !== 'string') {
          throw new Error('INVALID_PROFILE');
        }
        const rights = parseRights(await this.client.get(path));
        if (!current()) return;
        if (!rights.identity.studentId) this.publish({status:'denied'});
        else this.publish({status:'ready',profile,rights});
      } catch (error) {
        if (!current()) return;
        const status = (error as {status?:number} | null)?.status;
        this.publish({status:status === 403 ? 'denied' : status === 401 ? 'signedOut' : 'error'});
      }
    };
    this.pending = run().finally(() => {
      if (generation === this.generation) this.pending = undefined;
    });
    if (previous.status !== 'ready') this.publish({status:'loading'});
    return this.pending;
  };
}
