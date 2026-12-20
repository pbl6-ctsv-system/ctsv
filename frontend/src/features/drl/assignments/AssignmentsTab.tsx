import { useEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { NoticeBanner, SegmentedControl, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import type { AssignmentClassroom, AssignmentFaculty, AssignmentOverview, AssignmentPosition } from '../api/assignments';
import type { AssignmentRole } from '../api/roster';
import { blockedReasonLabel, blockedReasonSentence, issueLabel } from '../shared/assignmentErrors';
import { AssignmentEditor, roleNames, type EditTarget } from './AssignmentEditor';
import { canAssign, countAssignmentIssues, groupAssignments } from './assignmentView';
import drl from '../shared/DrlChrome.module.css';
import styles from './Assignments.module.css';

interface Props {
  client: AuthClient;
  overview: AssignmentOverview;
  active: boolean;
  focusIssues: number;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onInspectorOpenChange: (open: boolean) => void;
  onUpdated: (saved: AssignmentClassroom | AssignmentFaculty) => void;
  onForbidden: (error: Error) => void;
  onReload: () => void;
}

function facultyName(row: AssignmentFaculty) {
  const label = row.name?.trim();
  return !label ? 'Khoa chưa có tên' : /^khoa\s/i.test(label) ? label : 'Khoa ' + label;
}

export function AssignmentsTab({
  client, overview, active, focusIssues, onDirtyChange, onBusyChange, onInspectorOpenChange, onUpdated, onForbidden, onReload,
}: Props) {
  const count = countAssignmentIssues(overview);
  const [exceptions, setExceptions] = useState(overview.status === 'DRAFT' && Boolean(count));
  const onlyIssues = exceptions && count > 0;
  const [faculty, setFaculty] = useState('');
  const [classroom, setClassroom] = useState('');
  const [toggled, setToggled] = useState(new Set<string>());
  const [target, setTarget] = useState<EditTarget>();
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [switchWarning, setSwitchWarning] = useState(false);
  const grid = useRef<HTMLDivElement>(null);
  const [overlay, setOverlay] = useState(() => window.matchMedia('(max-width: 1439px)').matches);
  const visible = active && !!target;
  const groups = useMemo(() => groupAssignments(overview, onlyIssues, faculty, classroom),
    [overview, onlyIssues, faculty, classroom]);
  const options = useMemo(() => overview.classScopes.filter(c => !faculty || c.facultyRoundId === faculty),
    [overview.classScopes, faculty]);

  useEffect(() => {
    const media = window.matchMedia('(max-width: 1439px)');
    const resize = () => setOverlay(media.matches);
    media.addEventListener('change', resize);
    return () => media.removeEventListener('change', resize);
  }, []);
  useEffect(() => {
    onInspectorOpenChange(visible);
    return () => onInspectorOpenChange(false);
  }, [visible, onInspectorOpenChange]);
  useEffect(() => {
    if (!active && !dirty) setTarget(undefined);
  }, [active, dirty]);
  useEffect(() => {
    if (focusIssues) {
      setExceptions(true);
      clear();
    }
  }, [focusIssues]);
  useEffect(() => {
    if (!count && exceptions) {
      setExceptions(false);
      clear();
    }
  }, [count, exceptions]);

  function clear(nextFaculty = '', nextClass = '') {
    setFaculty(nextFaculty);
    setClassroom(nextClass);
    setToggled(new Set());
    if (grid.current) grid.current.scrollTop = 0;
  }

  function close() {
    if (busy) return;
    setTarget(undefined);
    setSwitchWarning(false);
    setDirty(false);
    onDirtyChange(false);
  }
  function choose(next: EditTarget) {
    if (busy) return;
    if (dirty) {
      setSwitchWarning(target?.key !== next.key);
      return;
    }
    setTarget(target?.key === next.key ? undefined : next);
  }
  function cell(role: AssignmentRole, scope: AssignmentFaculty | AssignmentClassroom,
    position: AssignmentPosition, department: string) {
    const isClass = 'classRoundId' in scope;
    const key = role + ':' + (isClass ? scope.classRoundId : scope.facultyRoundId);
    const scopeName = isClass ? 'Lớp ' + (scope.name || 'chưa có tên') : department;
    const canEdit = overview.status === scope.status && canAssign(scope.status, position);
    const selected = target?.key === key;
    const name = position.assigned
      ? position.assigned.name || position.assigned.code || 'Chưa có tên'
      : canEdit ? 'Chọn ' + (role === 'LEADER' ? 'LT' : roleNames[role]) : 'Chưa phân công';
    return (
      <td className={styles.cell} data-label={roleNames[role]}>
        {canEdit ? (
          <button type="button" aria-label={`${roleNames[role]} · ${scopeName} · ${name}`}
            aria-expanded={selected} disabled={busy}
            className={`${styles.person} ${position.issue || !position.assigned ? styles.required : ''}`}
            onClick={() => choose({
              key, role, scopeId: isClass ? scope.classRoundId : scope.facultyRoundId, scopeName,
              department: isClass ? department : '', before: position.assigned, status: scope.status,
            })}>
            {!position.assigned && <Icon name="plus" size={14} />}
            <span>{name}</span>
            {position.assigned && <Icon name="pencil" size={14} />}
          </button>
        ) : <span className={styles.person}>{name}</span>}
        {position.issue && position.issue !== 'MISSING' && (
          <small className={styles.error}>{issueLabel(position.issue)}</small>
        )}
        {position.blockedBy && (
          <small className={styles.lock} title={blockedReasonSentence(position.blockedBy, roleNames[role])}>
            <Icon name="lock" size={13} />{blockedReasonLabel(position.blockedBy)}
          </small>
        )}
      </td>
    );
  }

  return (
    <div className={styles.workspace}>
      <div className={styles.main} inert={visible && overlay}>
        <div className={`${styles.toolbar} ${drl.segmentedFilters}`}>
          {count ? (
            <SegmentedControl ariaLabel="Tình trạng phân công" value={onlyIssues ? 'issues' : 'all'}
              options={[{ value: 'issues', label: `Cần xử lý (${count})` }, { value: 'all', label: 'Tất cả' }]}
              onChange={next => { setExceptions(next === 'issues'); clear(); }} />
          ) : (
            <span className={styles.complete}>
              <Icon name="check" size={17} />Đã phân công đủ · {overview.classScopes.length} lớp · {overview.facultyScopes.length} Khoa
            </span>
          )}
          <div className={styles.filters}>
            <select aria-label="Lọc phân công theo Khoa" value={faculty} className={faculty ? drl.selectActive : undefined}
              onChange={event => clear(event.target.value)}>
              <option value="">Tất cả Khoa</option>
              {overview.facultyScopes.map(f => <option key={f.facultyRoundId} value={f.facultyRoundId}>{facultyName(f)}</option>)}
            </select>
            <select aria-label="Lọc phân công theo lớp" value={classroom} className={classroom ? drl.selectActive : undefined}
              onChange={event => clear(faculty, event.target.value)}>
              <option value="">Tất cả lớp</option>
              {options.map(c => <option key={c.classRoundId} value={c.classRoundId}>{c.name || 'Chưa có tên'}</option>)}
            </select>
            {(faculty || classroom) && <button type="button" className={kit.btn} onClick={() => clear()}>Xóa lọc</button>}
          </div>
        </div>
        {switchWarning && <NoticeBanner tone="warn">Hãy lưu hoặc hủy thay đổi trước khi chuyển vị trí.</NoticeBanner>}
        {!groups.length ? (
          <StatePanel empty emptyTitle="Không có vị trí phù hợp với bộ lọc"
            emptyAction={<button type="button" className={kit.btn} onClick={() => clear()}>Xóa bộ lọc</button>} />
        ) : (
          <div ref={grid} className={`${drl.tableFrame} ${styles.board}`}>
            <table className={styles.table} aria-label="Phân công">
              <thead><tr>
                <th scope="col">Khoa / Lớp đánh giá</th><th scope="col">Lớp trưởng</th>
                <th scope="col">GVCN</th><th scope="col">Đại diện Khoa</th>
              </tr></thead>
              {groups.map(({ faculty: group, classes }) => {
                const key = group.facultyRoundId;
                const name = facultyName(group);
                const expanded = !toggled.has(key);
                return (
                  <tbody key={key}>
                    <tr className={styles.group}>
                      <th colSpan={3} scope="rowgroup">
                        {classes.length ? (
                          <button type="button" className={styles.toggle} aria-expanded={expanded} onClick={() => {
                            const next = new Set(toggled);
                            if (!next.delete(key)) next.add(key);
                            setToggled(next);
                          }}>
                            <Icon name={expanded ? 'chevron-down' : 'chevron'} size={16} />
                            <span>{name} <small>· {classes.length} lớp</small></span>
                          </button>
                        ) : name}
                      </th>
                      {cell('REPRESENTATIVE', group, group.representative, name)}
                    </tr>
                    {expanded && classes.map(c => (
                      <tr key={c.classRoundId}>
                        <th scope="row" className={styles.className}>{c.name || 'Lớp chưa có tên'}{c.hasCombinedStudents && <small> Ghép</small>}</th>
                        {cell('LEADER', c, c.leader, name)}
                        {cell('ADVISOR', c, c.advisor, name)}
                        <td aria-hidden="true" />
                      </tr>
                    ))}
                  </tbody>
                );
              })}
            </table>
          </div>
        )}
      </div>
      {target && <AssignmentEditor key={target.key} client={client} target={target} roundId={overview.roundId}
        active={active} onClose={close} onForbidden={onForbidden} onReload={() => { close(); onReload(); }}
        onBusyChange={value => { setBusy(value); onBusyChange(value); }}
        onDirtyChange={value => { setDirty(value); onDirtyChange(value); }}
        onUpdated={saved => {
          setTarget(undefined);
          setDirty(false);
          setSwitchWarning(false);
          onDirtyChange(false);
          onUpdated(saved);
        }} />}
    </div>
  );
}
