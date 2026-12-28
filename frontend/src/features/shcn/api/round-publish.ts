import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type { PublishCheck, PublishResult, NotificationProgress } from '../types/round-publish';
export function roundPublishApi(client: AuthClient) {
  const base = (id: string) => `/api/shcn/dot-sinh-hoat/${encodeURIComponent(id)}`;
  async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
    const requestSignal = readSignal(signal);
    const response = await client.request(path, {
      signal: requestSignal,
    });
    return response.json();
  }
  return {
    check: (id: string, signal?: AbortSignal) => get<PublishCheck>(base(id) + '/kiem-tra-phat-hanh', signal),
    publish: async (id: string, expectedVersion: string): Promise<PublishResult> => {
      const r = await client.request(base(id) + '/phat-hanh', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ expectedVersion }),
      });
      return r.json();
    },
    progress: (id: string, signal?: AbortSignal) =>
      get<NotificationProgress>(base(id) + '/tien-do-thong-bao', signal),
  };
}

export type RoundPublishApi = ReturnType<typeof roundPublishApi>;
