import { useCallback, useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  FilterBar, FilterChips, FilterExtras, SearchBox, kitStyles as k, type FilterChip,
} from '../../../shared/ui/kit';
import { lookup, type Lookup } from './userAdminApi';
import { idFilters, states, statuses, tabFields, tabSelect, type Directory, type Query, type Row, type Status } from './userAdminModel';
import s from './UserDirectoryFilters.module.css';

const secondary = k.btn + ' ' + k.btnSecondary;
const rowLabels: Record<string, keyof Pick<Row, 'className' | 'facultyName' | 'cohortName' | 'unitName'>> = {
  classId: 'className', facultyId: 'facultyName', cohortId: 'cohortName', unitId: 'unitName',
};
const lookupLabel = (item: Lookup) => [...new Set([item.code, item.name].filter(Boolean))].join(' · ');
const lookupFailure = (error: unknown) => error instanceof ApiError && error.status === 403 ? 'forbidden' : 'failed';

interface LookupProps {
  client: AuthClient;
  field: string;
  facultyId?: string;
}

function LookupFilter({ client, field, facultyId, onSelect }: LookupProps & { onSelect: (item: Lookup) => void }) {
  const [term, setTerm] = useState('');
  const [page, setPage] = useState(0);
  const [tick, setTick] = useState(0);
  const [response, setResponse] = useState<{
    key: string; items: Lookup[]; hasNext: boolean; error?: ReturnType<typeof lookupFailure>;
  }>();
  const key = JSON.stringify([field, facultyId, term, page, tick]);
  const current = response?.key === key ? response : undefined;
  const label = idFilters[field];
  const lower = label.toLocaleLowerCase('vi-VN');

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    const timer = window.setTimeout(() => {
      void lookup(client, field, term, page, signal, undefined, facultyId).then((data) => {
        if (!signal.aborted) setResponse({ key, items: data.items, hasNext: data.page.hasNext });
      }).catch((error: unknown) => {
        if (!signal.aborted) setResponse({ key, items: [], hasNext: false, error: lookupFailure(error) });
      });
    }, term ? 300 : 0);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [client, field, facultyId, term, page, key]);

  return (
    <div className={s.lookup} aria-busy={!current}>
      <SearchBox label={'Tìm ' + lower} maxLength={512} value={term} placeholder={'Tìm ' + lower + '…'}
        disabled={current?.error === 'forbidden'}
        onChange={(next) => { setPage(0); setTerm(next); }} />
      <select className={k.filterSelect} aria-label={label} value="" disabled={!current?.items.length}
        onChange={(event) => {
          const item = current?.items.find((option) => option.id === event.currentTarget.value);
          if (item) onSelect(item);
        }}>
        <option value="">{current ? 'Chọn ' + lower : 'Đang tải…'}</option>
        {current?.items.map((item) => (
          <option key={item.id} value={item.id} translate="no">{lookupLabel(item) || 'Chưa có tên'}</option>
        ))}
      </select>
      {current?.error === 'forbidden' ? (
        <div className={s.feedback} role="alert">Không đủ quyền tra cứu {lower}.</div>
      ) : current?.error ? (
        <div className={s.feedback} role="alert">
          Không tải được danh sách {lower}.
          <button type="button" className={secondary} onClick={() => setTick((n) => n + 1)}>Thử tải lại {lower}</button>
        </div>
      ) : current && !current.items.length && <span role="status">Không tìm thấy {lower} phù hợp.</span>}
      {current && !current.error && (page > 0 || current.hasNext) && (
        <div className={s.feedback}>
          <button type="button" className={secondary} disabled={!page} onClick={() => setPage(page - 1)}>Trước</button>
          <span>Trang {(page + 1).toLocaleString('vi-VN')}</span>
          <button type="button" className={secondary} disabled={!current.hasNext} onClick={() => setPage(page + 1)}>Sau</button>
        </div>
      )}
    </div>
  );
}

function LookupChoices({ client, query, onSelect, children }: {
  client: AuthClient;
  query: Query;
  onSelect: (field: string, item: Lookup) => void;
  children: ReactNode;
}) {
  const [field, setField] = useState('');
  const id = useId();
  const opener = useRef<HTMLButtonElement | null>(null);
  const facultyId = field === 'classId' ? query.filters.facultyId : undefined;
  const student = query.tab === 'student';
  const quick = student ? ['facultyId', 'classId'] : ['unitId'];
  const extra = field === 'extra' || field === 'cohortId';
  const count = Number(Boolean(query.filters[tabSelect[query.tab].key])) + Number(Boolean(query.filters.cohortId));

  function close() {
    setField(field === 'cohortId' ? 'extra' : '');
    opener.current?.focus();
  }
  function trigger(name: string) {
    const selected = field === name || !!query.filters[name];
    return (
      <button key={name} type="button" className={selected ? secondary + ' ' + k.filterTriggerActive : secondary}
        aria-expanded={field === name} aria-controls={field === name ? id : undefined}
        onClick={(event) => {
          opener.current = event.currentTarget;
          if (field === name) close();
          else setField(name);
        }}>
        {idFilters[name]} <Icon name="chevron-down" size={15} />
      </button>
    );
  }
  const picker = field && field !== 'extra' && (
    <div className={s.picker} id={id} role="group" aria-label={'Chọn ' + idFilters[field].toLocaleLowerCase('vi-VN')}
      onKeyDown={(event) => {
        if (event.key === 'Escape') {
          event.stopPropagation();
          close();
        }
      }}>
      <LookupFilter key={field + '/' + (facultyId ?? '')} client={client} field={field} facultyId={facultyId}
        onSelect={(item) => {
          onSelect(field, item);
          close();
        }} />
    </div>
  );
  return (
    <>
      <div className={s.choices} onKeyDown={(event) => {
        if (event.key === 'Escape' && field && !extra) close();
      }}>
        {quick.map(trigger)}
        <FilterExtras count={count} open={extra} onOpenChange={(open) => setField(open ? 'extra' : '')}>
          {children}
          {student && trigger('cohortId')}
          {extra && picker}
        </FilterExtras>
      </div>
      {!extra && picker}
    </>
  );
}

type LookupLabels = Record<string, { id: string; label: string; facultyId?: string }>;
// Keep at most one chosen label per field across directory changes.
const chosenLabels = new WeakMap<AuthClient, { session: number; labels: LookupLabels }>();

function useChosenLabels(client: AuthClient) {
  const session = client.sessionGeneration();
  const [entry, setEntry] = useState(() => chosenLabels.get(client));
  const remember = useCallback((field: string, item: Lookup, facultyId?: string) => {
    if (client.sessionGeneration() !== session) return;
    const previous = chosenLabels.get(client);
    const choice = { id: item.id, label: lookupLabel(item) || 'Chưa có tên', facultyId };
    const labels = { ...(previous?.session === session ? previous.labels : {}), [field]: choice };
    const next = { session, labels };
    chosenLabels.set(client, next);
    setEntry(next);
  }, [client, session]);
  const known = entry?.session === session && chosenLabels.get(client) === entry ? entry.labels : {};
  return { known, remember };
}

export function UserDirectoryFilters({ client, query, keyword, onKeywordChange, onApply, onClear, firstRow, counts, end }: {
  client: AuthClient;
  query: Query;
  keyword: string;
  onKeywordChange: (value: string) => void;
  onApply: (changes: Record<string, string>) => void;
  onClear: () => void;
  firstRow?: Row;
  counts?: Directory['counts'];
  end?: ReactNode;
}) {
  const { tab, filters } = query;
  const select = tabSelect[tab];
  const activeFields = tabFields[tab].filter((field) => filters[field]);
  const [lookupReset, setLookupReset] = useState(0);
  const { known, remember } = useChosenLabels(client);
  const [failure, setFailure] = useState<{ key: string; reason: 'missing' | ReturnType<typeof lookupFailure> }>();
  const [tick, setTick] = useState(0);
  const faculty = (field: string) => field === 'classId' ? filters.facultyId : undefined;
  const knownLabel = (field: string) => known[field]?.id === filters[field] && known[field]?.facultyId === faculty(field)
    ? known[field]?.label : undefined;

  // A direct URL may contain several IDs. Validate the most specific one in a single extra read.
  const field = activeFields[0];
  const id = filters[field];
  const facultyId = faculty(field);
  const key = JSON.stringify([field, id, facultyId, tick]);
  const restore = !!field && !knownLabel(field);
  useEffect(() => {
    if (!restore) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void lookup(client, field, '', 0, signal, id, facultyId).then((data) => {
        if (signal.aborted) return;
        const item = data.items.find((option) => option.id === id);
        if (!item) setFailure({ key, reason: 'missing' });
        else remember(field, item, facultyId);
      }).catch((error: unknown) => {
        if (!signal.aborted) setFailure({ key, reason: lookupFailure(error) });
      });
    });
    return () => controller.abort();
  }, [client, field, id, facultyId, key, restore, remember]);

  function apply(field: string, value: string) {
    const changes = { [field]: value };
    if (field === 'facultyId' && value !== filters.facultyId) changes.classId = '';
    onApply(changes);
  }
  const chips: FilterChip[] = [];
  const optionLabel = (value: string) => value === 'system' ? 'Tài khoản độc lập' : states[value];
  function addChip(key: string, label: string) {
    chips.push({ key, label, onRemove: () => apply(key, '') });
  }
  if (filters.keyword) addChip('keyword', filters.keyword);
  if (tab === 'accounts' && filters.status) addChip('status', statuses[filters.status as Status]);
  if (filters[select.key]) addChip(select.key, optionLabel(filters[select.key]));
  for (const key of activeFields) {
    const name = knownLabel(key) || firstRow?.[rowLabels[key]];
    addChip(key, name ? idFilters[key] + ' · ' + name : idFilters[key]);
  }

  const stateSelect = (
    <select aria-label={select.label} value={filters[select.key] ?? ''}
      className={filters[select.key] ? k.filterSelect + ' ' + k.filterSelectActive : k.filterSelect}
      onChange={(event) => apply(select.key, event.currentTarget.value)}>
      <option value="">{tab === 'accounts' ? 'Tất cả loại hồ sơ' : select.label}</option>
      {select.values.map((value) => <option key={value} value={value}>{optionLabel(value)}</option>)}
    </select>
  );
  return (
    <>
      <div className={end ? s.profileToolbar : undefined}>
        <FilterBar end={end}>
          <SearchBox label="Tìm người dùng" value={keyword} autoComplete="off" spellCheck={false}
            maxLength={512} className={s.search} onChange={onKeywordChange}
            placeholder={tab === 'accounts' ? 'Tên đăng nhập, họ tên hoặc mã hồ sơ…' : 'Mã hoặc họ tên…'} />
          {tab === 'accounts' ? (
            <>
              {stateSelect}
              <select aria-label="Trạng thái tài khoản" className={k.filterSelect} value={filters.status ?? ''}
                onChange={(event) => apply('status', event.currentTarget.value)}>
                <option value="">Tất cả trạng thái{counts ? ' (' +
                  (counts.ACTIVE + counts.INCOMPLETE + counts.LOCKED).toLocaleString('vi-VN') + ')' : ''}</option>
                {(['ACTIVE', 'INCOMPLETE', 'LOCKED'] as const).map((status) =>
                  <option key={status} value={status}>{statuses[status]}{counts ? ' (' +
                    counts[status].toLocaleString('vi-VN') + ')' : ''}</option>)}
              </select>
            </>
          ) : (
            <LookupChoices key={tab + lookupReset} client={client} query={query} onSelect={(field, item) => {
              remember(field, item, faculty(field));
              apply(field, item.id);
            }}>
              {stateSelect}
            </LookupChoices>
          )}
        </FilterBar>
      </div>
      <FilterChips chips={chips} onClear={() => {
        setLookupReset((value) => value + 1);
        onClear();
      }} />
      {restore && failure?.key === key && (
        <div className={s.feedback} role="alert">
          {failure.reason === 'forbidden' ? 'Không đủ quyền tra cứu ' + idFilters[field].toLocaleLowerCase('vi-VN') + '.'
            : (failure.reason === 'missing' ? 'Không tìm thấy ' : 'Chưa xác minh được ')
              + idFilters[field].toLocaleLowerCase('vi-VN') + ' đã chọn.'}
          {failure.reason === 'failed' && <button type="button" className={secondary} onClick={() => setTick((value) => value + 1)}>
            Thử tải lại {idFilters[field].toLocaleLowerCase('vi-VN')}
          </button>}
        </div>
      )}
    </>
  );
}
