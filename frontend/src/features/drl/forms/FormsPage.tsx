import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable, FilterBar, NoticeBanner, PaginationBar, SearchBox, SideInspector,
  SplitWorkspace, StatePanel, kitStyles as kit,
} from '../../../shared/ui/kit';
import { getForm, listForms, type FormDetail, type FormReceipt } from '../api/forms';
import { FormEditor } from './FormEditor';
import styles from './FormsPage.module.css';

const path = '/quan-ly/drl/bieu-mau';
const pageSizes = [20, 50, 100];
const primary = `${kit.btn} ${kit.btnPrimary}`;
const secondary = `${kit.btn} ${kit.btnSecondary}`;

interface Props {
  client: AuthClient;
  currentUrl: string;
  onNavigate: (href: string) => void;
}

function formUrl(code: string, page: number, size: number, id?: string) {
  const params = new URLSearchParams();
  if (code) {
    params.set('formCode', code);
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

type Read<T> = (signal: AbortSignal) => Promise<T>;

function useFormRead<T>(load: Read<T> | null) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<{ load: Read<T>; attempt: number; data?: T; error?: Error }>();
  useEffect(() => {
    if (!load) {
      return;
    }
    const request = new AbortController();
    // Skip a mount discarded in the same turn (including a StrictMode remount).
    queueMicrotask(async () => {
      if (request.signal.aborted) {
        return;
      }
      try {
        const data = await load(request.signal);
        if (!request.signal.aborted) {
          setResult({ load, attempt, data });
        }
      } catch (cause) {
        if (!request.signal.aborted) {
          const error = cause instanceof ApiError ? cause : new Error('Chưa đọc được dữ liệu. Vui lòng thử lại.');
          setResult({ load, attempt, error });
        }
      }
    });
    return () => request.abort();
  }, [load, attempt]);

  // Do not display the previous version even for the render before the new effect runs.
  const current = result?.load === load && result?.attempt === attempt ? result : undefined;
  return {
    data: current?.data, error: current?.error, loading: !!load && !current,
    retry: () => setAttempt(n => n + 1),
  };
}

function score(value: string) {
  return value.replace(/\.00$/, '').replace('.', ',');
}

function FormTree({ detail }: { detail: FormDetail }) {
  return (
    <div className={styles.tree}>
      <h3>{detail.title}</h3>
      <div className={styles.total}>
        <span>{detail.groups.length} nhóm tiêu chí</span>
        <strong>Tối đa {score(detail.maxScore)} điểm</strong>
      </div>
      {detail.generalInstructions && (
        <details>
          <summary>Hướng dẫn chung</summary>
          <p>{detail.generalInstructions}</p>
        </details>
      )}
      {detail.groups.map(group => {
        const codes = new Map(group.criteria.map(row => [row.criterionId, row.criterionCode]));
        return (
          <details key={group.groupId}>
            <summary>{group.displayOrder}. {group.name} · {score(group.maxScore)} điểm</summary>
            {group.criteria.map(row => (
              <div className={styles.criterion} key={row.criterionId}>
                <div className={styles.rowMeta}>
                  <span translate="no">{row.criterionCode}</span>
                  {row.kind === 'SCORING' && row.maxScore !== null
                    ? <strong>{score(row.maxScore)} điểm</strong>
                    : <span>Hướng dẫn cho <b translate="no">{codes.get(row.parentCriterionId ?? '')}</b></span>}
                </div>
                <p>{row.outlineLabel && <b>{row.outlineLabel} </b>}{row.content}</p>
              </div>
            ))}
          </details>
        );
      })}
      <h3>Ngưỡng xếp loại</h3>
      <dl>
        {detail.ratingThresholds.map(t => (
          <div key={t.minScore}><dt>{t.label}</dt><dd>Từ {score(t.minScore)} điểm</dd></div>
        ))}
      </dl>
    </div>
  );
}

function CodeFilter({ code, size, currentUrl, onNavigate }: Omit<Props, 'client'> & { code: string; size: number }) {
  const [value, setValue] = useState(code);
  const timer = useRef<number>(undefined);
  useEffect(() => {
    setValue(code);
    return () => window.clearTimeout(timer.current);
  }, [code, currentUrl]);

  function changeFilter(next: string) {
    setValue(next);
    window.clearTimeout(timer.current);
    if (next.trim() !== code) {
      timer.current = window.setTimeout(() => onNavigate(formUrl(next.trim(), 0, size)), 300);
    }
  }

  return (
    <FilterBar>
      <SearchBox label="Mã biểu mẫu" placeholder="Tìm đúng mã biểu mẫu" value={value}
        maxLength={64} spellCheck={false} autoComplete="off" onChange={changeFilter} />
      {code && <button type="button" className={secondary}
        onClick={() => onNavigate(formUrl('', 0, size))}>Xóa bộ lọc</button>}
    </FilterBar>
  );
}

function FormBrowser({ client, currentUrl, onNavigate, onEdit, saved }: Props & {
  onEdit: (base: FormDetail | null) => void;
  saved?: FormReceipt;
}) {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const code = params.get('formCode') ?? '';
  const requestedPage = Number(params.get('page'));
  const page = Number.isInteger(requestedPage) && requestedPage >= 0 && requestedPage <= 2147483647 ? requestedPage : 0;
  const size = pageSizes.find(n => String(n) === params.get('size')) ?? 20;
  const id = params.get('formVersionId');
  const list = useFormRead(useCallback((signal: AbortSignal) => listForms(client, code, page, signal, size),
    [client, code, page, size]));
  const read = useCallback((signal: AbortSignal) => getForm(client, id ?? '', signal), [client, id]);
  const detail = useFormRead(id ? read : null);
  const denied = [list.error, detail.error].find(e => e instanceof ApiError && e.status === 403);
  const data = list.data;
  const selected = detail.data;
  const justCreated = saved && saved.formVersionId === id;
  const close = () => onNavigate(formUrl(code, page, size));
  const title = <h1 className={styles.title}>Biểu mẫu tiêu chí</h1>;

  if (denied) {
    return <SplitWorkspace>{title}<StatePanel error={denied} /></SplitWorkspace>;
  }

  return (
    <SplitWorkspace inspectorOpen={!!id} inspector={(
      <SideInspector ariaLabel="Chi tiết biểu mẫu" focusKey={id ?? undefined}
        title={selected ? `${selected.formCode} · Phiên bản ${selected.formVersion}` : 'Chi tiết biểu mẫu'}
        loading={detail.loading} onClose={close}
        footer={selected?.allowedActions.includes('adjust') && (
          <button type="button" className={primary} onClick={() => onEdit(selected)}>
            <Icon name="layers" size={16} />Tạo phiên bản mới
          </button>
        )}>
        {justCreated && (detail.error || list.error) && (
          <NoticeBanner tone="warn" action={<button type="button" className={secondary} onClick={() => {
            if (detail.error) {
              detail.retry();
            }
            if (list.error) {
              list.retry();
            }
          }}>Thử lại</button>}>
            Đã nhận biên nhận cho {saved.formCode} phiên bản {saved.formVersion}. Chưa tải đủ dữ liệu mới.
          </NoticeBanner>
        )}
        {justCreated && selected && data && (
          <NoticeBanner tone="ok">Đã tạo {saved.formCode} phiên bản {saved.formVersion}.</NoticeBanner>
        )}
        {!justCreated && detail.error && <StatePanel error={detail.error} onRetry={detail.retry} />}
        {selected && <FormTree key={id} detail={selected} />}
      </SideInspector>
    )}>
      <header className={styles.header}>
        {title}
        {data?.allowedActions.includes('create') && (
          <button type="button" className={primary} onClick={() => onEdit(null)}>
            <Icon name="plus" size={16} />Tạo biểu mẫu
          </button>
        )}
      </header>
      <CodeFilter code={code} size={size} currentUrl={currentUrl} onNavigate={onNavigate} />
      <StatePanel loading={list.loading} error={list.error} onRetry={justCreated ? undefined : list.retry}
        empty={data?.items.length === 0}
        emptyTitle={page ? 'Trang này không có phiên bản nào' : code ? 'Không tìm thấy mã biểu mẫu' : 'Chưa có biểu mẫu'}
        emptyMessage={code ? 'Kiểm tra lại mã hoặc xóa bộ lọc để xem tất cả biểu mẫu.' : undefined}
        emptyAction={page ? <button type="button" className={secondary}
          onClick={() => onNavigate(formUrl(code, 0, size))}>Về trang đầu</button> : undefined} />
      {data && data.items.length > 0 && (
        <div className={styles.results}>
          <DataTable ariaLabel="Các phiên bản biểu mẫu">
            <thead>
              <tr><th scope="col">Tên biểu mẫu</th><th scope="col">Mã biểu mẫu</th>
                <th scope="col">Phiên bản</th><th scope="col">Điểm tối đa</th></tr>
            </thead>
            <tbody>
              {data.items.map(item => {
                const active = item.formVersionId === id;
                const url = formUrl(code, page, size, item.formVersionId);
                const toggle = () => active ? close() : onNavigate(url);
                return (
                  <tr key={item.formVersionId} className={`${kit.tableRowInteractive} ${active ? kit.tableRowSelected : ''}`}
                    onClick={event => {
                      if (!(event.target as Element).closest('a') && !window.getSelection()?.toString()) {
                        event.currentTarget.querySelector('a')?.focus();
                        toggle();
                      }
                    }}>
                    <td data-label="Tên biểu mẫu">
                      <a href={url} className={kit.rowTriggerBtn} aria-current={active ? 'true' : undefined}
                        aria-label={`Xem ${item.formCode} phiên bản ${item.formVersion} · ${item.title}`}
                        onClick={event => {
                          if (event.ctrlKey || event.metaKey || event.altKey || event.shiftKey || event.button !== 0) {
                            return;
                          }
                          event.preventDefault();
                          toggle();
                        }}>{item.title}</a>
                    </td>
                    <td data-label="Mã biểu mẫu"><span translate="no">{item.formCode}</span></td>
                    <td data-label="Phiên bản">{item.formVersion}</td>
                    <td data-label="Điểm tối đa">{score(item.maxScore)}</td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>
          <PaginationBar page={data.page} onPageChange={n => onNavigate(formUrl(code, n, size))}
            pageSizeOptions={pageSizes} onPageSizeChange={n => onNavigate(formUrl(code, 0, n))} />
        </div>
      )}
    </SplitWorkspace>
  );
}

export function FormsPage(props: Props) {
  const [editor, setEditor] = useState<{ url: string; base: FormDetail | null }>();
  const [saved, setSaved] = useState<FormReceipt>();
  useEffect(() => {
    const previous = document.title;
    document.title = 'Biểu mẫu tiêu chí · Điểm rèn luyện';
    return () => { document.title = previous; };
  }, []);
  useEffect(() => {
    setEditor(undefined);
  }, [props.currentUrl]);

  if (editor?.url === props.currentUrl) {
    return <FormEditor client={props.client} base={editor.base} onCancel={() => setEditor(undefined)}
      onSaved={receipt => {
        setEditor(undefined);
        setSaved(receipt);
        props.onNavigate(formUrl(receipt.formCode, 0, 20, receipt.formVersionId));
      }} />;
  }
  return <FormBrowser {...props} saved={saved} onEdit={base => {
    setSaved(undefined);
    setEditor({ base, url: props.currentUrl });
  }} />;
}
