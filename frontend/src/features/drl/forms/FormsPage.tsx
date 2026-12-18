import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable, NoticeBanner, PaginationBar, SearchBox,
  SplitWorkspace, StatePanel, kitStyles as kit,
} from '../../../shared/ui/kit';
import { getForm, listForms, type FormDetail, type FormReceipt } from '../api/forms';
import { formatScore } from '../shared/format';
import { useDrlRead } from '../shared/useDrlRead';
import { FormEditor } from './FormEditor';
import styles from './FormsPage.module.css';

const path = '/quan-ly/drl/bieu-mau';
const pageSizes = [20, 50, 100];
const primary = `${kit.btn} ${kit.btnPrimary}`;
const secondary = `${kit.btn} ${kit.btnSecondary}`;

interface Props {
  client: AuthClient;
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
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

function CriteriaGroup({ group, firstNumber }: { group: FormDetail['groups'][number]; firstNumber: number }) {
  const [expanded, setExpanded] = useState(true);
  const notes = new Map<string, typeof group.criteria>();
  for (const row of group.criteria) {
    if (row.parentCriterionId) {
      const items = notes.get(row.parentCriterionId) ?? [];
      items.push(row);
      notes.set(row.parentCriterionId, items);
    }
  }

  return (
    <tbody>
      <tr className={styles.group}>
        <td colSpan={2}>
          <button type="button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
            <Icon name={expanded ? 'chevron-down' : 'chevron'} size={16} />
            Nhóm {group.displayOrder}. {group.name}
          </button>
        </td>
        <td>{formatScore(group.maxScore)} điểm</td>
      </tr>
      {group.criteria.filter(row => row.kind === 'SCORING').map((row, index) => {
        const guidance = notes.get(row.criterionId);
        return (
          <tr key={row.criterionId} hidden={!expanded}>
            <th scope="row">{firstNumber + index}.</th>
            <td>
              {guidance ? (
                <details open>
                  <summary><span>{row.content}</span><Icon name="chevron-down" size={16} /></summary>
                  <ul>
                    {guidance.map(note => (
                      <li key={note.criterionId}>{note.outlineLabel && <b>{note.outlineLabel} </b>}{note.content}</li>
                    ))}
                  </ul>
                </details>
              ) : row.content}
            </td>
            <td>{row.maxScore !== null && formatScore(row.maxScore) + ' điểm'}</td>
          </tr>
        );
      })}
    </tbody>
  );
}

function FormTree({ detail, onOpenBase }: { detail: FormDetail; onOpenBase: (baseId: string) => void }) {
  let nextNumber = 1;
  return (
    <div className={styles.tree}>
      <h1 className={styles.title}>{detail.title}</h1>
      <div className={styles.total}>
        <span>
          {!detail.title.startsWith(`[${detail.formCode}]`) && <b translate="no">{detail.formCode} · </b>}
          Phiên bản {detail.formVersion}
        </span>
        <span>{detail.groups.length} nhóm tiêu chí</span>
        <strong>Tối đa {formatScore(detail.maxScore)} điểm</strong>
      </div>
      {detail.baseFormVersionId && (
        <p className={styles.origin}>
          Kế thừa từ{' '}
          <button type="button" className={styles.originLink}
            onClick={() => onOpenBase(detail.baseFormVersionId!)}>
            {detail.baseFormVersion ? `phiên bản ${detail.baseFormVersion}` : 'phiên bản gốc'}
          </button>
        </p>
      )}
      {detail.generalInstructions && <p className={styles.instructions}>{detail.generalInstructions}</p>}
      {detail.ratingThresholds.length > 0 && (
        <>
          <h2 className={styles.ratingTitle}>Ngưỡng xếp loại</h2>
          <dl className={styles.ratings}>
            {detail.ratingThresholds.map(t => (
              <div key={t.minScore}><dt>{t.label}</dt><dd>Từ {formatScore(t.minScore)} điểm</dd></div>
            ))}
          </dl>
        </>
      )}
      <table className={styles.criteria} aria-label="Tiêu chí đánh giá">
        <thead>
          <tr><th scope="col">STT</th><th scope="col">Nội dung tiêu chí</th><th scope="col">Điểm tối đa</th></tr>
        </thead>
        {detail.groups.map(group => {
          const firstNumber = nextNumber;
          nextNumber += group.criteria.filter(row => row.kind === 'SCORING').length;
          return <CriteriaGroup key={group.groupId} group={group} firstNumber={firstNumber} />;
        })}
      </table>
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
      timer.current = window.setTimeout(() => onNavigate(formUrl(next.trim(), 0, size), true), 300);
    }
  }

  return (
    <SearchBox className={styles.search} label="Mã biểu mẫu" placeholder="Tìm đúng mã biểu mẫu" value={value}
      maxLength={64} spellCheck={false} autoComplete="off" onChange={changeFilter} />
  );
}

function FormBrowser({ client, currentUrl, onNavigate, onEdit, saved, restoreFocus, onFocusRestored }: Props & {
  onEdit: (base: FormDetail | null) => void;
  saved?: FormReceipt;
  restoreFocus: boolean;
  onFocusRestored: () => void;
}) {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const code = params.get('formCode') ?? '';
  const requestedPage = Number(params.get('page'));
  const page = Number.isInteger(requestedPage) && requestedPage >= 0 && requestedPage <= 2147483647 ? requestedPage : 0;
  const size = pageSizes.find(n => String(n) === params.get('size')) ?? 20;
  const id = params.get('formVersionId');
  const heading = useRef<HTMLHeadingElement>(null);
  const list = useDrlRead(useCallback((signal: AbortSignal) => listForms(client, code, page, signal, size),
    [client, code, page, size]), !id);
  const detail = useDrlRead(useCallback((signal: AbortSignal) => getForm(client, id ?? '', signal),
    [client, id]), !!id);
  const back = useRef<HTMLButtonElement>(null);
  const previousId = useRef<string | null>(null);
  const data = list.data;
  const selected = detail.data;
  const justCreated = saved && saved.formVersionId === id;
  const close = () => onNavigate(formUrl(code, page, size));
  const title = <h1 ref={heading} tabIndex={-1} className={styles.title}>Biểu mẫu tiêu chí</h1>;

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
      <SplitWorkspace key={id} wide>
        <section aria-label="Chi tiết biểu mẫu" className={styles.detail}
          onKeyDown={event => {
            if (event.key === 'Escape') {
              close();
            }
          }}>
          <header className={styles.header}>
            <button ref={back} type="button" className={secondary} onClick={close}>
              <Icon name="chevron-left" size={16} />Quay lại
            </button>
            {selected?.allowedActions.includes('adjust') && (
              <button type="button" className={primary} onClick={() => onEdit(selected)}>
                <Icon name="layers" size={16} />Tạo phiên bản mới
              </button>
            )}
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
          {selected && <FormTree detail={selected}
            onOpenBase={baseId => onNavigate(formUrl(code, page, size, baseId))} />}
        </section>
      </SplitWorkspace>
    );
  }

  const emptyAction = page
    ? <button type="button" className={secondary} onClick={() => onNavigate(formUrl(code, 0, size))}>Về trang đầu</button>
    : code
      ? <button type="button" className={secondary} onClick={() => onNavigate(formUrl('', 0, size), true)}>Xóa bộ lọc</button>
      : undefined;

  return (
    <SplitWorkspace wide="full">
      <header className={styles.header}>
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
        emptyTitle={page ? 'Trang này không có phiên bản nào' : code ? 'Không tìm thấy mã biểu mẫu' : 'Chưa có biểu mẫu'}
        emptyMessage={code ? 'Kiểm tra lại mã hoặc xóa bộ lọc để xem tất cả biểu mẫu.' : undefined}
        emptyAction={emptyAction} />
      {data && data.items.length > 0 && (
        <div className={styles.results}>
          <DataTable ariaLabel="Các phiên bản biểu mẫu">
            <thead>
              <tr><th scope="col">Tên biểu mẫu</th><th scope="col">Mã biểu mẫu</th>
                <th scope="col">Phiên bản</th><th scope="col">Điểm tối đa</th></tr>
            </thead>
            <tbody>
              {data.items.map(item => {
                const url = formUrl(code, page, size, item.formVersionId);
                return (
                  <tr key={item.formVersionId} className={kit.tableRowInteractive}
                    onClick={event => {
                      if (!(event.target as Element).closest('a') && !window.getSelection()?.toString()) {
                        onNavigate(url);
                      }
                    }}>
                    <td data-label="Tên biểu mẫu">
                      <a id={'drl-form-' + item.formVersionId} href={url} className={kit.rowTriggerBtn}
                        aria-label={`Xem ${item.formCode} phiên bản ${item.formVersion} · ${item.title}`}
                        onClick={event => {
                          if (event.ctrlKey || event.metaKey || event.altKey || event.shiftKey || event.button !== 0) {
                            return;
                          }
                          event.preventDefault();
                          onNavigate(url);
                        }}>{item.title}</a>
                    </td>
                    <td data-label="Mã biểu mẫu"><span translate="no">{item.formCode}</span></td>
                    <td data-label="Phiên bản">{item.formVersion}</td>
                    <td data-label="Điểm tối đa">{formatScore(item.maxScore)}</td>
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
  const [restoreFocus, setRestoreFocus] = useState(false);
  const clearRestore = useCallback(() => setRestoreFocus(false), []);
  useEffect(() => {
    const previous = document.title;
    document.title = 'Biểu mẫu tiêu chí · Điểm rèn luyện';
    return () => { document.title = previous; };
  }, []);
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
        props.onNavigate(formUrl(receipt.formCode, 0, 20, receipt.formVersionId));
      }} />;
  }
  return <FormBrowser {...props} saved={saved} restoreFocus={restoreFocus} onFocusRestored={clearRestore}
    onEdit={base => {
      setSaved(undefined);
      setEditor({ base, url: props.currentUrl });
    }} />;
}
