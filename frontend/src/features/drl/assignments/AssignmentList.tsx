import { useRef, useState } from 'react';
import { PaginationBar, StatePanel, StatusTag } from '../../../shared/ui/kit';
import type { AssignmentOverview, AssignmentPosition } from '../api/assignments';
import { secondary } from '../rounds/RoundEditorFields';
import { formatCount } from '../shared/format';
import { displayVietnamTime } from '../shared/roundTime';
import { positionNote, scopeKey, scopeName, type Scope } from './assignmentLabels';
import { assignmentView, initialFilters, plainText, type AssignmentFilters } from './assignmentView';
import styles from './Assignments.module.css';

const count = { format: formatCount };

function Person({ position }: { position: AssignmentPosition }) {
  const person = position.assigned ?? position.suggested;
  const note = positionNote(position);
  return (
    <div className={styles.person}>
      {person && <span>{person.name || (!person.code && 'Mã số ')}
        <span className={styles.code} translate="no"> {person.code || (!person.name && person.id)}</span>
      </span>}
      {position.suggested && <span className={styles.warning}>Gợi ý · Chưa lưu</span>}
      {note && <span className={position.issue ? styles.warning : styles.muted}>{note}</span>}
      {!person && !note && <span className={styles.muted}>Chưa có thông tin</span>}
    </div>
  );
}

export function CurrentAssignment({ row }: { row: Scope }) {
  if ('representative' in row) return <Person position={row.representative} />;
  return <>
    <span>Lớp trưởng</span><Person position={row.leader} />
    <span>Giáo viên chủ nhiệm</span><Person position={row.advisor} />
  </>;
}

interface Props {
  overview: AssignmentOverview;
  selected?: string;
  filters: AssignmentFilters;
  onFilter: (next: AssignmentFilters) => void;
  dirty: string[];
  disabled: boolean;
  onEdit: (row: Scope) => void;
}

export function AssignmentList({ overview, selected, dirty, disabled, onEdit, filters, onFilter }: Props) {
  const { facultyScopes, classScopes, ballotCount, status } = overview;
  const [facultySearch, setFacultySearch] = useState('');
  const anchor = useRef<HTMLDivElement>(null);
  if (!facultyScopes.length) {
    return <StatePanel empty emptyTitle="Chưa có sinh viên trong danh sách xét"
      emptyMessage={status === 'DRAFT' ? 'Thêm sinh viên vào đợt để phân công theo Khoa và lớp.' : undefined} />;
  }
  const { faculties, groups, remaining, students, facultyCount, page } = assignmentView(overview, dirty, filters);
  const positions = facultyScopes.length + 2 * classScopes.length;
  const historical = status === 'PUBLISHED';
  const filtered = !!(filters.status || filters.faculty || filters.keyword);
  const facultyMatches = faculties.filter(({ faculty }) => plainText(scopeName(faculty)).includes(plainText(facultySearch)));
  const selectedFaculty = faculties.find(({ faculty }) => faculty.facultyRoundId === filters.faculty);
  const change = (next: Partial<AssignmentFilters>) => onFilter({ ...filters, page: 0, ...next });
  const reset = () => { setFacultySearch(''); onFilter(initialFilters); };

  function action(row: Scope) {
    const key = scopeKey(row);
    const unsaved = dirty.includes(key);
    const verb = unsaved ? 'Xem bản nhập' : status === 'DRAFT' ? 'Phân công' : 'Thay người';
    const name = 'classRoundId' in row ? 'lớp ' + (row.name || row.evaluationClassId) : scopeName(row);
    if (!unsaved && !row.allowedActions.includes(status === 'DRAFT' ? 'update' : 'reassign')) return null;
    return (
      <div className={styles.action}>
        {unsaved && <span className={styles.warning}>Chưa lưu</span>}
        <button type="button" className={secondary} aria-label={verb + ' ' + name}
          data-scope-trigger={key}
          disabled={disabled} aria-expanded={key === selected} onClick={() => onEdit(row)}>
          {verb}
        </button>
      </div>
    );
  }

  return <>
    <div className={styles.summary}>
      <span>Toàn đợt · {count.format(facultyScopes.length)} Khoa · {count.format(classScopes.length)} lớp · {count.format(ballotCount)} sinh viên</span>
      {!historical && <div className={styles.progress}>
        <span>{count.format(positions - remaining)}/{count.format(positions)} vị trí hợp lệ</span>
        <progress aria-label="Vị trí hợp lệ trên toàn đợt" value={positions - remaining} max={positions} />
        <StatusTag tone={remaining ? 'warn' : 'ok'}
          label={remaining ? 'Cần kiểm tra ' + count.format(remaining) + ' vị trí' : 'Đã phân công đủ'} />
      </div>}
    </div>
    <div className={styles.board}>
      <aside className={styles.rail} aria-label="Tiến độ theo Khoa">
        <strong>Khoa quản lý</strong>
        <input type="search" aria-label="Tìm Khoa" placeholder="Tìm Khoa" value={facultySearch}
          onChange={event => setFacultySearch(event.target.value)} />
        <span className={styles.muted}>{historical ? 'Số lớp trong đợt' : 'Lớp đủ người / Tổng lớp'}</span>
        <button type="button" aria-pressed={!filters.faculty} onClick={() => {
          setFacultySearch(''); change({ faculty: '' });
        }}>Tất cả Khoa <span>{count.format(classScopes.length)} lớp</span></button>
        <div className={styles.units}>
          {facultyMatches.map(({ faculty, ready, total }) => (
            <button type="button" key={faculty.facultyRoundId} aria-pressed={filters.faculty === faculty.facultyRoundId}
              onClick={() => change({ faculty: faculty.facultyRoundId })}>
              {scopeName(faculty)} <span>{!historical && ready + ' / '}{total}</span>
            </button>
          ))}
          {!facultyMatches.length && <span className={styles.muted}>Không tìm thấy Khoa.</span>}
        </div>
      </aside>
      <div className={styles.results} ref={anchor}>
        <div className={styles.filters}>
          <label className={styles.facultySelect}>Khoa quản lý
            <select value={filters.faculty} onChange={event => change({ faculty: event.target.value })}>
              <option value="">Tất cả Khoa</option>
              {faculties.map(({ faculty, ready, total }) => (
                <option key={faculty.facultyRoundId} value={faculty.facultyRoundId}>
                  {scopeName(faculty)} · {historical ? total + ' lớp' : ready + '/' + total + ' lớp đủ người'}
                </option>
              ))}
            </select>
          </label>
          {!historical && <label>Trạng thái phân công
            <select value={filters.status} onChange={event => change({ status: event.target.value })}>
              <option value="">Mọi trạng thái</option>
              <option value="pending">Cần xử lý</option>
              <option value="ready">Đã đủ người</option>
              <option value="draft">Có bản nhập chưa lưu</option>
            </select>
          </label>}
          <label>Tìm lớp hoặc người phụ trách
            <input type="search" placeholder="Tên lớp, họ tên hoặc mã"
              value={filters.keyword} onChange={event => change({ keyword: event.target.value })} />
          </label>
          {filtered && <button type="button" className={styles.link} onClick={reset}>Xóa lọc</button>}
        </div>
        <div className={styles.scope}>
          <span role="status">{selectedFaculty ? scopeName(selectedFaculty.faculty) + ' · ' : ''}
            {filtered && <>{facultyCount} Khoa · {page.totalElements} lớp · {count.format(students)} sinh viên</>}
            {!filtered && page.totalPages > 1 && <>Trang {page.number + 1} / {page.totalPages} · {page.size} lớp mỗi trang</>}
          </span>
          {remaining > 0 && !historical && filters.status !== 'pending' &&
            <button type="button" className={styles.link} onClick={() => change({ status: 'pending' })}>Chỉ xem lớp cần xử lý</button>}
        </div>
        {!groups.length && <StatePanel empty emptyTitle="Không có lớp phù hợp"
          emptyAction={<button type="button" className={secondary} onClick={reset}>Xem tất cả lớp</button>} />}
        {groups.map(({ faculty, classes, ready, total }) => (
          <section className={styles.group} key={faculty.facultyRoundId} aria-label={scopeName(faculty)}>
            <div className={styles.faculty} data-selected={selected === scopeKey(faculty)}>
              <div><h2>{scopeName(faculty)}</h2>
                {!historical && <span className={styles.muted}>{ready}/{total} lớp đủ người trong Khoa</span>}
              </div>
              <div><span className={styles.label}>Đại diện Khoa</span><Person position={faculty.representative} /></div>
              {action(faculty)}
            </div>
            <div className={styles.headings} aria-hidden="true">
              <span>Lớp đánh giá</span><span>Lớp trưởng</span><span>Giáo viên chủ nhiệm</span><span>Thao tác</span>
            </div>
            <ul className={styles.classes}>
              {classes.map(row => (
                <li key={row.classRoundId} className={styles.row} data-selected={selected === scopeKey(row)}>
                  <div className={styles.identity}>
                    <strong translate="no">{row.name || scopeName(row)}</strong>
                    <span className={styles.muted}>{count.format(row.ballotCount)} sinh viên</span>
                  </div>
                  <div><span className={styles.mobileLabel}>Lớp trưởng</span><Person position={row.leader} /></div>
                  <div>
                    <span className={styles.mobileLabel}>Giáo viên chủ nhiệm</span>
                    <Person position={row.advisor} />
                    {row.advisorConfirmed && <span className={styles.muted}>Đã xác nhận
                      {row.advisorConfirmedAt && ' · ' + displayVietnamTime(row.advisorConfirmedAt)}</span>}
                  </div>
                  {action(row)}
                </li>
              ))}
            </ul>
          </section>
        ))}
        {page.totalPages > 1 && <PaginationBar page={page} onPageChange={n => {
          change({ page: n });
          anchor.current?.scrollIntoView({ block: 'start' });
        }} />}
      </div>
    </div>
  </>;
}
