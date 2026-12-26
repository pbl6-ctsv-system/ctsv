import { useSearchInput } from '../shared/useSearchInput';
import { BackArrow } from '../shared/BackArrow';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable, NoticeBanner, PaginationBar, SearchBox,
  StatePanel, kitStyles as kit,
} from '../../../shared/ui/kit';
import { getForm, listForms, type FormDetail, type FormReceipt } from '../api/forms';
import { DRL_PAGE_SIZES, isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { formatScore } from '../shared/format';
import { useDrlRead } from '../shared/useDrlRead';
import { FormPreview } from './FormPreview';
import workspace from '../rounds/RoundsPage.module.css';
import { FormEditor } from './FormEditor';
import drl from '../shared/DrlChrome.module.css';
import styles from './FormsPage.module.css';

const path = '/quan-ly/drl/bieu-mau';
const primary = `${kit.btn} ${kit.btnPrimary}`;
const secondary = `${kit.btn} ${kit.btnSecondary}`;

interface Props {
  client: AuthClient;
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
}

function formUrl(code: string, page: number, size: number, id?: string, exact = false) {
  const params = new URLSearchParams();
  if (code) {
    params.set(exact ? 'formCode' : 'keyword', code);
  }
  if (page) {
    params.set('page', String(page));
  }
  if (size !== 20) {
    params.set('size', String(size));
  }
  if (id) {
    params.set('formVersionId', id);
  }
  return params.size ? path + '?' + params : path;
}

function CodeFilter({ code, size, currentUrl, onNavigate }: Omit<Props, 'client'> & { code: string; size: number }) {
  const { input: value, change: changeFilter, submit } = useSearchInput(code, currentUrl,
    text => onNavigate(formUrl(text, 0, size), true), 2);
  return (
    <form className={styles.search} onSubmit={e => {
      e.preventDefault();
      submit();
    }}>
      <SearchBox
        label="Mã hoặc tên biểu mẫu"
        placeholder="Tìm mã hoặc tên biểu mẫu..."
        value={value}
        maxLength={200}
        spellCheck={false}
        autoComplete="off"
        onChange={changeFilter}
      />
    </form>
  );
}

function FormBrowser({ client, currentUrl, onNavigate, onEdit, saved, restoreFocus, onFocusRestored }: Props & {
  onEdit: (base: FormDetail | null) => void;
  saved?: FormReceipt;
  restoreFocus: boolean;
  onFocusRestored: () => void;
}) {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const exact = !params.has('keyword') && params.has('formCode');
  const code = params.get(exact ? 'formCode' : 'keyword') ?? '';
  const requestedPage = Number(params.get('page'));
  const page = Number.isInteger(requestedPage) && requestedPage >= 0 && requestedPage <= 2147483647 ? requestedPage : 0;
  const size = DRL_PAGE_SIZES.find(n => String(n) === params.get('size')) ?? 20;
  const id = params.get('formVersionId');
  const heading = useRef<HTMLHeadingElement>(null);
  const list = useDrlRead(useCallback((signal: AbortSignal) => listForms(client, exact ? code : '', page, signal, size, exact ? '' : code),
    [client, code, page, size, exact]), !id);
  const detail = useDrlRead(useCallback((signal: AbortSignal) => getForm(client, id ?? '', signal),
    [client, id]), !!id);
  const back = useRef<HTMLButtonElement>(null);
  const previousId = useRef<string | null>(null);
  const data = list.data;
  const selected = detail.data;
  const justCreated = saved && saved.formVersionId === id;
  const close = () => onNavigate(formUrl(code, page, size, undefined, exact));
  const title = <h1 ref={heading} tabIndex={-1} className={drl.pageTitle}>Biểu mẫu tiêu chí</h1>;

  useLayoutEffect(() => {
    if (id) {
      previousId.current = id;
      back.current?.focus();
    } else if (restoreFocus) {
      heading.current?.focus();
    } else if (previousId.current && !list.loading) {
      if (document.activeElement === document.body) {
        const link = document.getElementById('drl-form-' + previousId.current);
        (link ?? heading.current)?.focus();
      }
      previousId.current = null;
    }
    if (restoreFocus) {
      onFocusRestored();
    }
  }, [id, list.loading, restoreFocus, onFocusRestored]);

  if (id) {
    const denied = detail.error instanceof ApiError && detail.error.status === 403;
    return (
      <div key={id} className={workspace.listPage}>
        <section aria-label="Chi tiết biểu mẫu" className={styles.detail}
          onKeyDown={event => {
            if (event.key === 'Escape') {
              close();
            }
          }}>
          <header className={drl.pageHeader}>
            <button ref={back} type="button" className={workspace.back + ' ' + styles.back} onClick={close}>
              <BackArrow />Biểu mẫu tiêu chí
            </button>
          </header>
          {justCreated && detail.error && !denied ? (
            <NoticeBanner tone="warn"
              action={<button type="button" className={secondary} onClick={detail.retry}>Thử lại</button>}>
              Đã nhận biên nhận cho {saved.formCode} phiên bản {saved.formVersion}. Chưa tải được phiên bản mới.
            </NoticeBanner>
          ) : <StatePanel loading={detail.loading} error={detail.error} onRetry={detail.retry} />}
          {justCreated && selected && (
            <NoticeBanner tone="ok">Đã tạo {saved.formCode} phiên bản {saved.formVersion}.</NoticeBanner>
          )}
          {selected && <FormPreview model={selected}
            action={selected.allowedActions.includes('adjust') && <button type="button" className={primary} onClick={() => onEdit(selected)}>
              <Icon name="layers" size={16} />Tạo phiên bản mới
            </button>}
            onOpenBase={baseId => onNavigate(formUrl(code, page, size, baseId, exact))} />}
        </section>
      </div>
    );
  }

  const emptyAction = page
    ? <button type="button" className={secondary} onClick={() => onNavigate(formUrl(code, 0, size, undefined, exact))}>Về trang đầu</button>
    : code
      ? <button type="button" className={secondary} onClick={() => onNavigate(formUrl('', 0, size), true)}>Xóa bộ lọc</button>
      : undefined;

  return (
    <div className={workspace.listPage}>
      <header className={drl.pageHeader}>
        {title}
        {data?.allowedActions.includes('create') && (
          <button type="button" className={primary} onClick={() => onEdit(null)}>
            <Icon name="plus" size={16} />Tạo biểu mẫu
          </button>
        )}
      </header>
      <CodeFilter code={code} size={size} currentUrl={currentUrl} onNavigate={onNavigate} />
      <StatePanel loading={list.loading} error={list.error} onRetry={list.retry}
        empty={data?.items.length === 0}
        emptyTitle={page ? 'Trang này không có phiên bản nào' : code ? 'Không tìm thấy biểu mẫu' : 'Chưa có biểu mẫu'}
        emptyMessage={code ? 'Kiểm tra từ khóa hoặc xóa bộ lọc để xem tất cả biểu mẫu.' : undefined}
        emptyAction={emptyAction} />
      {data && data.items.length > 0 && (
        <div>
          <div className={`${drl.tableFrame} ${styles.results}`}>
            <DataTable ariaLabel="Các phiên bản biểu mẫu">
              <thead>
                <tr><th scope="col">Tên biểu mẫu</th><th scope="col">Mã biểu mẫu</th>
                  <th scope="col">Phiên bản</th><th scope="col">Điểm tối đa</th></tr>
              </thead>
              <tbody>
                {data.items.map(item => {
                  const url = formUrl(code, page, size, item.formVersionId, exact);
                  return (
                    <tr key={item.formVersionId}>
                      <td data-label="Tên biểu mẫu">
                        <a id={'drl-form-' + item.formVersionId} href={url} className={drl.tableLink}
                          aria-label={`Xem ${item.formCode} phiên bản ${item.formVersion} · ${item.title}`}
                          onClick={event => {
                            if (!isPlainClick(event)) {
                              return;
                            }
                            event.preventDefault();
                            onNavigate(url);
                          }}>{item.title.startsWith('[' + item.formCode + ']') ? item.title.slice(item.formCode.length + 2).trim() || item.title : item.title}</a>
                      </td>
                      <td data-label="Mã biểu mẫu"><span className={kit.mono} translate="no">{item.formCode}</span></td>
                      <td data-label="Phiên bản" className={kit.textRight}>V{item.formVersion}</td>
                      <td data-label="Điểm tối đa" className={kit.textRight}>{formatScore(item.maxScore)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </DataTable>
          </div>
          <PaginationBar page={data.page} onPageChange={n => onNavigate(formUrl(code, n, size, undefined, exact))}
            pageSizeOptions={DRL_PAGE_SIZES} onPageSizeChange={n => onNavigate(formUrl(code, 0, n, undefined, exact))} />
        </div>
      )}
    </div>
  );
}

export function FormsPage(props: Props) {
  const [editor, setEditor] = useState<{ url: string; base: FormDetail | null }>();
  const [saved, setSaved] = useState<FormReceipt>();
  const [restoreFocus, setRestoreFocus] = useState(false);
  const clearRestore = useCallback(() => setRestoreFocus(false), []);
  useDocumentTitle('Biểu mẫu tiêu chí · Điểm rèn luyện');
  useEffect(() => {
    setEditor(undefined);
  }, [props.currentUrl]);

  if (editor?.url === props.currentUrl) {
    return <FormEditor client={props.client} base={editor.base}
      onCancel={() => {
        setEditor(undefined);
        setRestoreFocus(true);
      }}
      onSaved={receipt => {
        setEditor(undefined);
        setSaved(receipt);
        props.onNavigate(formUrl(receipt.formCode, 0, 20, receipt.formVersionId, true));
      }} />;
  }
  return <FormBrowser {...props} saved={saved} restoreFocus={restoreFocus} onFocusRestored={clearRestore}
    onEdit={base => {
      setSaved(undefined);
      setEditor({ base, url: props.currentUrl });
    }} />;
}
