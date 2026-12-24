import { useCallback, useEffect, useRef, useState } from 'react';
import { PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { listFacultyDossiers, type FacultyDossierRow } from '../api/faculty';
import { useDrlRead } from '../shared/useDrlRead';
import { useDocumentTitle } from '../shared/drlUi';
import { formatShortVnDateTime as date } from '../shared/format';
import drl from '../shared/DrlChrome.module.css';
import styles from './FacultyPage.module.css';
import { ProgressPanel } from '../results/ProgressPanel';
import { SigningPanel } from '../dossier/SigningPanel';

type Props = { client: AuthClient; currentUrl: string; onNavigate: (url: string) => void };
const sizeOf = (url: string) => { const value = Number(new URL(url, window.location.origin).searchParams.get('size')); return [20, 50, 100].includes(value) ? value : 20; };
const pageOf = (url: string) => { const value = Number(new URL(url, window.location.origin).searchParams.get('page')); return Number.isInteger(value) && value >= 0 ? value : 0; };
const classOf = (url: string) => new URL(url, window.location.origin).searchParams.get('classRoundId');
const listUrl = (page: number, size: number) => '/don-vi/drl?page=' + page + '&size=' + size;
const detailUrl = (row: FacultyDossierRow, page: number, size: number) => listUrl(page, size)
  + '&classRoundId=' + row.classRoundId + '&minutesDocumentId=' + row.minutesDocumentId + '&summaryDocumentId=' + row.summaryDocumentId;
function failure(error: unknown) {
  if (error instanceof ApiError && error.status === 403) return 'Bạn không có quyền đọc danh sách lớp đã gửi Khoa.';
  if (error instanceof ApiError && error.status === 404) return 'Không tìm thấy danh sách trong phạm vi được giao.';
  return 'Chưa đọc được danh sách lớp. Hãy thử lại.';
}
function Row({ item, onOpen }: { item: FacultyDossierRow; onOpen: () => void }) {
  return <tr><td>{item.classCode ?? item.classRoundId}<br />{item.className ?? 'Chưa có tên lớp'}</td><td>{item.roundCode}</td>
    <td>{date(item.submittedToFacultyAt)}</td><td>{item.facultySignedAt ? 'Đã ký · ' + date(item.facultySignedAt) : 'Chờ Khoa ký'}</td>
    <td><button type="button" className={kit.btn + ' ' + kit.btnPrimary} onClick={onOpen}>Xem hồ sơ</button></td></tr>;
}
function FacultyList({ client, currentUrl, onNavigate }: Props) {
  const page = pageOf(currentUrl), size = sizeOf(currentUrl), heading = useRef<HTMLHeadingElement>(null);
  const load = useCallback((signal: AbortSignal) => listFacultyDossiers(client, page, size, signal), [client, page, size]);
  const result = useDrlRead(load);
  useDocumentTitle('Lớp đã gửi Khoa · Điểm rèn luyện');
  useEffect(() => { if (document.activeElement === document.body) heading.current?.focus(); }, []);
  if (result.loading) return <StatePanel loading />;
  if (result.error) return <div role="alert"><p>{failure(result.error)}</p><button className={kit.btn} type="button" onClick={result.retry}>Đọc lại danh sách</button></div>;
  const data = result.data;
  if (!data) return null;
  return <section className={styles.page}><header className={styles.header}><h1 ref={heading} tabIndex={-1}>Hồ sơ lớp đã gửi Khoa</h1><p>Chỉ hiển thị lớp thuộc Khoa–đợt được giao và đã hoàn tất bàn giao.</p></header>
    {data.items.length === 0 ? <p className={styles.empty}>Chưa có lớp nào đến mốc Khoa.</p> : <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Danh sách lớp đã gửi Khoa" tabIndex={0}>
      <table className={styles.table}><thead><tr><th>Lớp</th><th>Đợt</th><th>Gửi Khoa</th><th>Trạng thái</th><th>Thao tác</th></tr></thead><tbody>{data.items.map(item => <Row key={item.classRoundId} item={item} onOpen={() => onNavigate(detailUrl(item, page, size))} />)}</tbody></table></div>}
    {data.page.totalPages > 1 && <PaginationBar page={data.page} pageSizeOptions={[20, 50, 100]} onPageChange={next => onNavigate(listUrl(next, size))} onPageSizeChange={next => onNavigate(listUrl(0, next))} />}</section>;
}
export function FacultyPage(props: Props) {
  const [revision, refresh] = useState(0);
  const classRoundId = classOf(props.currentUrl);
  if (!classRoundId) return <>
    <ProgressPanel client={props.client} onScopeLost={() => refresh(value => value + 1)} />
    <FacultyList key={revision} {...props} />
  </>;
  const params = new URL(props.currentUrl, window.location.origin).searchParams;
  const minutesDocumentId = params.get('minutesDocumentId'), summaryDocumentId = params.get('summaryDocumentId');
  if (!/^[1-9][0-9]{0,18}$/.test(classRoundId) || !minutesDocumentId || !summaryDocumentId
    || minutesDocumentId === summaryDocumentId
    || !/^[1-9][0-9]{0,18}$/.test(minutesDocumentId) || !/^[1-9][0-9]{0,18}$/.test(summaryDocumentId)) {
    return <StatePanel empty emptyTitle="Liên kết hồ sơ không hợp lệ" />;
  }
  return <SigningPanel key={classRoundId + ':' + minutesDocumentId + ':' + summaryDocumentId}
    client={props.client} classRoundId={classRoundId} documentType="BANG_TONG_HOP"
    documentId={summaryDocumentId} minutesDocumentId={minutesDocumentId}
    onBack={() => props.onNavigate(listUrl(pageOf(props.currentUrl), sizeOf(props.currentUrl)))} />;
}
