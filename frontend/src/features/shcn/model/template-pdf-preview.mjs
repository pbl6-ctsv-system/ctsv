import { templateError } from './minutes-template.mjs';
/** @param {any} options */
export function createTemplatePdfSession({
  api,
  dotId,
  onChange,
  makeUrl = blob => URL.createObjectURL(blob),
  revokeUrl = url => URL.revokeObjectURL(url),
}) {
  let state = { url: '', key: '', reading: false, error: '' },
    controller = null,
    sequence = 0,
    disposed = false;
  const emit = patch => {
    if (!disposed) {
      state = { ...state, ...patch };
      onChange(state);
    }
  };
  function invalidate() {
    sequence++;
    controller?.abort();
    controller = null;
    if (state.url) revokeUrl(state.url);
    emit({ url: '', key: '', reading: false, error: '' });
  }
  async function load(request, key, formCode = 'BM_CNL_01') {
    if (disposed) return false;
    invalidate();
    const current = sequence,
      abort = new AbortController();
    controller = abort;
    emit({ reading: true });
    try {
      const blob = request
        ? await api.previewDraft(dotId, request, abort.signal, formCode)
        : await api.previewStored(dotId, abort.signal, formCode);
      if (disposed || current !== sequence || abort.signal.aborted) return false;
      if (!blob.type.toLowerCase().includes('application/pdf'))
        throw new Error('Nội dung nhận được không phải PDF.');
      emit({ url: makeUrl(blob), key, reading: false });
      return true;
    } catch (error) {
      if (!disposed && current === sequence && !abort.signal.aborted)
        emit({ url: '', key: '', reading: false, error: templateError(error) });
      return false;
    } finally {
      if (controller === abort) controller = null;
    }
  }
  return {
    getState: () => state,
    load,
    invalidate,
    dispose: () => {
      invalidate();
      disposed = true;
    },
  };
}
