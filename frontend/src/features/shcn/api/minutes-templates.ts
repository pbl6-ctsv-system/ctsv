import type { AuthClient } from '../../../shared/types/api';
import type {
  MinutesTemplate,
  TemplateWrite,
  TemplateDictionary,
  TemplateFormCode,
} from '../types/minutes-templates';

const MAX_TEMPLATE_BYTES = 1_048_576;

function serializeTemplate(body: TemplateWrite): string {
  const text = JSON.stringify(body);
  if (new TextEncoder().encode(text).length > MAX_TEMPLATE_BYTES) {
    throw new Error('Cấu hình vượt giới hạn 1 MiB.');
  }
  return text;
}

export function minutesTemplatesApi(client: AuthClient) {
  const path = (id: string) => '/api/shcn/dot-sinh-hoat/' + encodeURIComponent(id) + '/mau-bien-ban';
  return {
    previewStored: async (
      id: string,
      signal?: AbortSignal,
      formCode: TemplateFormCode = 'BM_CNL_01'
    ): Promise<Blob> => {
      const r = await client.request(path(id) + '/xem-truoc-pdf?bieuMau=' + encodeURIComponent(formCode), {
        signal,
      });
      return r.blob();
    },
    previewDraft: async (
      id: string,
      body: TemplateWrite,
      signal?: AbortSignal,
      formCode: TemplateFormCode = 'BM_CNL_01'
    ): Promise<Blob> => {
      const text = serializeTemplate(body);
      const r = await client.request(path(id) + '/xem-truoc-pdf?bieuMau=' + encodeURIComponent(formCode), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: text,
        signal,
      });
      return r.blob();
    },
    patchAdministration: async (
      id: string,
      expectedVersion: string,
      canCuThongBao: string
    ): Promise<MinutesTemplate> => {
      const r = await client.request(path(id) + '/hanh-chinh', {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ expectedVersion, canCuThongBao }),
      });
      return r.json();
    },
    catalog: async (signal?: AbortSignal): Promise<TemplateDictionary> => {
      const r = await client.request('/api/shcn/tra-cuu/cau-truc-mau-bien-ban', { signal });
      return r.json();
    },
    read: async (id: string, signal?: AbortSignal): Promise<MinutesTemplate> => {
      const r = await client.request(path(id), { signal });
      return r.json();
    },
    save: async (id: string, body: TemplateWrite): Promise<MinutesTemplate> => {
      const text = serializeTemplate(body);
      const r = await client.request(path(id), {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: text,
      });
      return r.json();
    },
  };
}

export type MinutesTemplatesApi = ReturnType<typeof minutesTemplatesApi>;
