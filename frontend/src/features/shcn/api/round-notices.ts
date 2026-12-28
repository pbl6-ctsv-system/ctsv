import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type { NoticeListing, NoticeDossier, NoticeSignBody } from '../types/round-notices';
export function roundNoticesApi(client: AuthClient) {
  const base = (dot: string) => `/api/shcn/dot-sinh-hoat/${encodeURIComponent(dot)}/thong-bao`;
  const item = (dot: string, id: string) => `${base(dot)}/${encodeURIComponent(id)}`;
  async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
    const requestSignal = readSignal(signal);
    const r = await client.request(path, { signal: requestSignal });
    return r.json();
  }
  async function post(path: string, body: unknown) {
    const r = await client.request(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    return r.json();
  }
  return {
    list: (dot: string, signal?: AbortSignal) => get<NoticeListing>(base(dot), signal),
    dossier: (dot: string, id: string, signal?: AbortSignal) =>
      get<NoticeDossier>(item(dot, id) + '/ho-so-ky', signal),
    upload: async (dot: string, file: File) => {
      const body = new FormData();
      body.append('file', file);
      const r = await client.request(base(dot), { method: 'POST', body });
      return r.json();
    },
    remove: async (dot: string, id: string, version: string) => {
      await client.request(item(dot, id), { method: 'DELETE', headers: { 'If-Match': `"${version}"` } });
    },
    submit: (dot: string, id: string, body: { version: string; daXemTruocPdf: true }) =>
      post(item(dot, id) + '/trinh-pho-phong', body),
    sign: (dot: string, id: string, body: NoticeSignBody) => post(item(dot, id) + '/duyet-ky', body),
    returnNotice: (dot: string, id: string, body: { version: string; lyDo: string }) =>
      post(item(dot, id) + '/tra-lai', body),
    reconcile: (dot: string, id: string, body: { version: string; lyDo: string }) =>
      post(item(dot, id) + '/doi-soat-ky', body),
    excel: async (dot: string) => {
      const r = await client.request(
        `/api/shcn/dot-sinh-hoat/${encodeURIComponent(dot)}/lich-hop/xuat-excel`
      );
      return r.blob();
    },
  };
}

export type RoundNoticesApi = ReturnType<typeof roundNoticesApi>;
