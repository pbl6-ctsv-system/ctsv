import { BackArrow } from '../shared/BackArrow';
import { FacultyGroup } from '../shared/FacultyGroup';
import hierarchy from '../shared/FacultyGroup.module.css';
import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { NoticeBanner, SearchBox, StatePanel } from '../../../shared/ui/kit';
import type { AssignmentFaculty, AssignmentClassroom, AssignmentPosition } from '../api/assignments';
import type { AssignmentRole } from '../api/roster';
import { RosterFilters } from '../roster/CandidateTables';
import { changeFilter, emptyFilters } from '../roster/selection';
import { foldVietnamese } from '../shared/drlUi';
import { AssignmentEditor, roleNames, type EditTarget } from './AssignmentEditor';
import type { AssignmentProps } from './AssignmentsTab';
import { canAssign, countAssignmentIssues, facultyName, replaceScope } from './assignmentView';
import { blockedReasonLabel } from '../shared/assignmentErrors';
import { assignmentList, nextKey, roles, type Mode, type IssueFilter } from './assignmentList';
import styles from './Assignments.module.css';
import css from './AssignmentWorkspace.module.css';

const conditions = {
  '': 'Tất cả tình trạng', MISSING: 'Chưa phân công', INVALID: 'Không hợp lệ',
  SCOPE_CHANGED: 'Thay đổi phạm vi', valid: 'Đã hợp lệ',
};
const openConditions = {
  ...conditions, INVALID: 'Không còn hợp lệ', reassign: 'Có thể thay người',
  SIGNED: 'Đã khóa', SIGNING_UNVERIFIED: 'Chờ xác minh ký số',
};
const modes = ['issues', 'all', ...roles] as const;
const labels = { issues: 'Cần xử lý', all: 'Tất cả', ...roleNames };

function targetFor(role: AssignmentRole, faculty: AssignmentFaculty, row?: AssignmentClassroom): EditTarget {
  const scopeId = row?.classRoundId ?? faculty.facultyRoundId;
  const position = row ? role === 'LEADER' ? row.leader : row.advisor : faculty.representative;
  return { role, scopeId, key: role + ':' + scopeId, before: position.assigned, status: (row ?? faculty).status,
    advisorConfirmed: row?.advisorConfirmed,
    department: row ? facultyName(faculty) : '',
    scopeName: row ? 'Lớp ' + (row.name || 'chưa có tên') : facultyName(faculty) };
}

export function AssignmentWorkspace({ readOnly, client, overview, active, overlay, focusIssues, focusClass, onClassFocused, onDirtyChange,
  onBusyChange, onInspectorOpenChange, onUpdated, onReload, onForbidden }: AssignmentProps) {
  const open = overview.status === 'OPEN';
  const draft = overview.status === 'DRAFT';
  const statuses = open ? openConditions : conditions;
  const count = open || draft ? countAssignmentIssues(overview) : 0;
  const [mode, setMode] = useState<Mode>(count ? 'issues' : 'all');
  const [query, setQuery] = useState('');
  const [filters, setFilters] = useState(emptyFilters);
  const faculties = useMemo(() => [...filters[1]], [filters]);
  const classes = filters[4];
  const options = useMemo(() => {
    const result: [string, string][][] = [[], [], [], [], []];
    for (const faculty of overview.facultyScopes)
      result[1].push([faculty.facultyRoundId, faculty.name || 'Khoa chưa có tên']);
    for (const row of overview.classScopes) {
      if (!filters[1].size || filters[1].has(row.facultyRoundId))
        result[4].push([row.classRoundId, row.name || 'Lớp chưa có tên']);
    }
    return result;
  }, [overview, filters]);
  const [issue, setIssue] = useState<IssueFilter>('');
  const [manual, setManual] = useState(new Map<string, boolean>());
  const [target, setTarget] = useState<EditTarget>();
  const [previous, setPrevious] = useState('');
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [warn, setWarn] = useState(false);
  const main = useRef<HTMLDivElement>(null);
  const term = foldVietnamese(query.trim());
  const searching = !!term;
  function highlight(value: string) {
    return searching && foldVietnamese(value).includes(term) ? <mark className={css.match}>{value}</mark> : value;
  }
  const view = useMemo(() => assignmentList(overview, mode, query, faculties, issue, classes),
    [overview, mode, query, faculties, issue, classes]);
  const { groups, counts, totals, queue } = view;
  const next = draft && target && nextKey(queue, target.key);
  const filtered = !!(faculties.length || classes.size || issue);
  const context = searching ? 'search:' + query : [mode, ...faculties, issue, ...classes].join('/');
  const classCount = groups.reduce((sum, g) => sum + g.classes.length, 0);
  const first = groups.find(g => g.classes.length);
  const expanded = (g: typeof groups[number]) => !!g.classes.length && (manual.get(context + ':' + g.faculty.facultyRoundId)
    ?? (searching || classes.size > 0 || (mode !== 'all' || filtered) && (classCount <= 10 || groups.length === 1 || g === first)));
  const collapsible = groups.filter(expanded).length > 1;
  const lastCount = useRef(count);
  const lastFocus = useRef(0);
  const returnPosition = useRef(0);

  function reset() {
    setFilters(emptyFilters());
    setIssue('');
  }
  function changeMode(value: Mode) {
    setMode(value);
    if (value !== 'all' && issue === 'valid') setIssue('');
  }
  useLayoutEffect(() => {
    if (!active) return;
    onInspectorOpenChange(!!target);
    return () => onInspectorOpenChange(false);
  }, [active, target, onInspectorOpenChange]);
  useEffect(() => {
    const focus = focusIssues !== lastFocus.current;
    const complete = !!lastCount.current && !count;
    lastFocus.current = focusIssues;
    lastCount.current = count;
    if (active && focusClass && open) {
      onClassFocused();
      if (dirty) { setWarn(true); return; }
      setTarget(undefined);
      const selected = emptyFilters();
      selected[4] = new Set([focusClass]);
      setFilters(selected);
      setMode('all');
      setIssue('');
      setManual(new Map());
      setQuery('');
      return;
    }
    if (complete && open) {
      setMode('all');
      return;
    }
    if (focus || complete) {
      reset();
      setMode(count ? 'issues' : 'all');
      setManual(new Map());
      setQuery('');
      const root = main.current?.closest('section');
      if (active && root) root.scrollTop = 0;
    } else if (mode !== 'all' && mode !== 'issues' && !totals[mode]) setMode('issues');
  }, [count, focusIssues, mode, totals, active, focusClass, open, dirty, onClassFocused]);

  function search(value: string) {
    const root = main.current?.closest('section');
    if (!searching && root) returnPosition.current = root.scrollTop;
    if (!searching && root && value.trim()) root.scrollTop = 0;
    setQuery(value);
    if (!value.trim() && root) requestAnimationFrame(() => { root.scrollTop = returnPosition.current; });
  }
  function close() {
    setTarget(undefined);
    setPrevious('');
    setWarn(false);
    setDirty(false);
    onDirtyChange(false);
  }
  function choose(item: EditTarget) {
    if (dirty) { setWarn(true); return; }
    setPrevious('');
    setTarget(target?.key === item.key ? undefined : item);
  }
  function position(item: EditTarget, p: AssignmentPosition) {
    const name = item.before?.name || item.before?.code || 'Chưa có tên';
    const canEdit = !readOnly && item.status === overview.status && canAssign(item.status, p);
    const label = item.before ? name : canEdit ? 'Chọn ' + roleNames[item.role].replace('Lớp','lớp').replace('Đại','đại') : 'Chưa phân công';
    const invalid = p.issue === 'INVALID';
    const code = item.before?.code;
    const locked = p.blockedBy;
    const explanation = locked === 'SIGNING_UNVERIFIED'
      ? 'Cần xác minh kết quả ký số trước khi thay người.'
      : item.role === 'REPRESENTATIVE' ? 'Khoa đã ký hồ sơ hoặc bàn giao cho CTSV trong đợt này.'
      : item.role === 'ADVISOR' && item.advisorConfirmed ? 'GVCN đã xác nhận hồ sơ của lớp.'
      : 'Không thể thay ' + roleNames[item.role] + ' do trạng thái xác nhận, ký hoặc bàn giao hồ sơ.';

    return <div className={styles.cell}>
      {canEdit ? <button type="button" aria-expanded={target?.key === item.key} disabled={busy}
        data-selected={target?.key === item.key}
        className={styles.person + (p.issue || !item.before ? ' ' + styles.required : '')}
        aria-label={roleNames[item.role] + ' · ' + item.scopeName + ' · ' + label + (invalid ? ' · Chọn lại' : '')}
        onClick={() => choose(item)}>
        {!item.before && <Icon name="plus" size={14}/>}
        <span title={label}>{item.before ? highlight(label) : label}{invalid && ' · Chọn lại'}</span>
        {item.before && <Icon name="pencil" size={14}/>}
      </button> : <span className={styles.person}>{highlight(label)}</span>}
      {invalid && <small className={styles.error}>Không còn hợp lệ</small>}
      {p.issue === 'SCOPE_CHANGED' && <small className={styles.error}>Phạm vi quản lý đã thay đổi</small>}
      {(draft || open) && locked && <details className={css.lock}>
        <summary title={explanation} aria-label={roleNames[item.role] + ' · ' + blockedReasonLabel(locked)}>
          <Icon name="lock" size={14}/>{locked === 'SIGNING_UNVERIFIED' && blockedReasonLabel(locked)}
        </summary>
        <small>{explanation}</small>
      </details>}
      {searching && code && code !== name && foldVietnamese(code).includes(term) && <small>{highlight(code)}</small>}
    </div>;
  }
  function toggle(id: string, value: boolean) {
    setManual(prev => new Map(prev).set(context + ':' + id, value));
  }
  function advance(saved: AssignmentClassroom | AssignmentFaculty, current: string) {
    const fresh = assignmentList(replaceScope(overview, saved), mode, query, faculties, issue, classes);
    const remaining = new Set(fresh.queue);
    const key = nextKey(queue.filter(k => k === current || remaining.has(k)), current);
    if (!key) return;
    for (const { faculty, classes } of fresh.groups) {
      const row = classes.find(c => key === 'LEADER:' + c.classRoundId || key === 'ADVISOR:' + c.classRoundId);
      if (!row && key !== 'REPRESENTATIVE:' + faculty.facultyRoundId) continue;
      const role = roles.find(r => key.startsWith(r + ':'))!;
      setPrevious(target?.scopeName ?? '');
      setTarget(targetFor(role, faculty, row));
      if (row) toggle(faculty.facultyRoundId, true);
      requestAnimationFrame(() => main.current?.querySelector('[data-selected="true"]')?.scrollIntoView({ block: 'nearest' }));
      return;
    }
  }

  return <div className={styles.workspace} onKeyDownCapture={event => {
    // Escape that opens the discard dialog must not also cancel it.
    if (dirty && event.key === 'Escape' && !document.querySelector('dialog[open]')) event.preventDefault();
  }}>
    <div ref={main} className={styles.main} inert={busy || (!!target && overlay)}>
      {searching ? <div className={styles.toolbar}>
        <strong>{classCount} lớp · {groups.length} Khoa phù hợp trong toàn đợt</strong>
        <button type="button" className={css.link} onClick={() => search('')}><BackArrow /> Danh sách</button>
      </div> : (draft || open) && count > 0 && <div className={css.modes} role="group" aria-label="Tình trạng phân công">
        {modes.map(value => {
          const isRole = value !== 'all' && value !== 'issues';
          if (isRole && !totals[value]) return <span key={value}><Icon name="check" size={15}/>{labels[value]}</span>;
          return <button type="button" key={value} aria-pressed={mode === value}
            onClick={() => changeMode(mode === value && isRole ? 'issues' : value)}>
            {labels[value]}{isRole && <> <small>{counts[value]}</small></>}
          </button>;
        })}
      </div>}
      {draft && !count && !searching && <span className={styles.complete}><Icon name="check" size={16}/>Đã phân công đầy đủ</span>}
      <div className={css.tools} onKeyDown={e => {
        if (e.key === 'Escape' && searching) { e.preventDefault(); e.stopPropagation(); search(''); }
      }}>
        <SearchBox label="Tìm lớp, Khoa, người phụ trách" placeholder="Tìm lớp, Khoa, người phụ trách..."
          className={css.search} value={query} onChange={search} maxLength={200}/>
        {!searching && <>
          <RosterFilters className={css.scope} columns={[1, 4]} filters={filters} options={options}
            onSelect={(index, value) => setFilters(changeFilter(filters, index, value))}/>
          {(open || draft) && <select aria-label="Tình trạng" value={issue} onChange={e => setIssue(e.target.value as IssueFilter)}>
            {Object.entries(statuses).map(([id, name]) => id === 'valid' && (open || mode !== 'all') ? null : <option key={id} value={id}>{name}</option>)}
          </select>}
        </>}
      </div>
      {searching ? <small>Bộ lọc tạm giữ · {labels[mode]}{options[1].filter(([id]) => filters[1].has(id)).map(([, name]) => ' · ' + name)}
        {classes.size > 0 && ' · ' + classes.size + ' lớp'}{issue && ' · ' + openConditions[issue]}</small>
        : <div className={css.filters}>
          {filtered && <button type="button" className={css.link} onClick={reset}>Xóa bộ lọc</button>}
          {collapsible && <button className={css.link} onClick={() => {
            const closed = new Map(manual);
            for (const g of groups) closed.set(context + ':' + g.faculty.facultyRoundId, false);
            setManual(closed);
          }}>Thu gọn tất cả</button>}
        </div>}
      {warn && <NoticeBanner tone="warn">Hãy lưu hoặc hủy thay đổi trước khi chuyển vị trí.</NoticeBanner>}
      {!groups.length && <StatePanel empty emptyTitle={searching ? 'Không tìm thấy lớp, Khoa hoặc người phụ trách phù hợp'
        : mode === 'all' ? 'Không có phân công phù hợp với bộ lọc' : 'Không còn vị trí cần xử lý trong phạm vi lọc'} />}
      <div>{groups.map(group => {
        const { faculty, total, classes, issues } = group;
        const id = faculty.facultyRoundId;
        const show = expanded(group);
        return <FacultyGroup key={id} disabled={!classes.length} expanded={show} toggle={() => toggle(id,!show)}
          title={<>{highlight(facultyName(faculty))} <small>· {total} lớp</small>
            {issues > 0 && <small className={css.warning}>{issues} cần xử lý</small>}</>}
          action={<div className={css.rep}>
            {faculty.representative.assigned && <small>Đại diện</small>}
            {position(targetFor('REPRESENTATIVE', faculty), faculty.representative)}
          </div>}
          columns={<div className={hierarchy.columns}><span>Lớp đánh giá</span><span>Lớp trưởng</span><span>GVCN</span></div>}>
          {classes.map(row => <div key={row.classRoundId} className={hierarchy.entry}>
            <strong>{highlight(row.name ?? '')}{row.hasCombinedStudents && <small> · Ghép</small>}</strong>
            {draft && row.leader.issue === 'SCOPE_CHANGED' && row.advisor.issue === 'SCOPE_CHANGED'
              ? <span className={css.problem}>Phạm vi quản lý lớp đã thay đổi. Kiểm tra lại danh sách xét và thông tin lớp.</span>
              : <>{position(targetFor('LEADER', faculty, row), row.leader)}
                {position(targetFor('ADVISOR', faculty, row), row.advisor)}</>}
          </div>)}
        </FacultyGroup>;
      })}</div>
    </div>
    {target && <AssignmentEditor key={target.key} client={client} target={target} roundId={overview.roundId}
      active={active} facultyClasses={target.role === 'REPRESENTATIVE'
        ? overview.classScopes.filter(c => c.facultyRoundId === target.scopeId).length : undefined}
      onClose={close} onForbidden={onForbidden} onReload={() => { close(); onReload(); }}
      canAdvance={!!next} previousScope={previous}
      onBusyChange={value => { setBusy(value); onBusyChange(value); }}
      onDirtyChange={value => { setDirty(value); onDirtyChange(value); if (!value) setWarn(false); }}
      onUpdated={(saved, proceed) => {
        close();
        onUpdated(saved, open ? 'Đã thay ' + roleNames[target.role] + ' · ' + target.scopeName + '.' : undefined);
        if (proceed && next) advance(saved, target.key);
      }} />}
  </div>;
}
