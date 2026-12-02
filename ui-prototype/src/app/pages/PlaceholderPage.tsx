import { Badge, Banner, Card, Icon, Tabs } from '../../shared/ui/index.tsx';
import type { RouteResult } from '../navigation/access.ts';
import { Link, navigate } from '../../shared/navigation/browserRoute.tsx';
const roleNames: Record<string, string> = { sinh_vien: 'Sinh viên', lop_truong: 'Lớp trưởng', gvcn: 'Giảng viên chủ nhiệm', khoa: 'Đại diện Khoa' };
export function PlaceholderPage({ route, url }: { route: RouteResult; url: string }) {
  const historyOnly = route.area?.mode === 'HISTORY_ONLY';
  const lifecycle = historyOnly || new URL(url, 'https://prototype.invalid').searchParams.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE';
  const placeholder = <Card className="placeholder-card"><span className="placeholder-icon"><Icon name="layers" /></span><h2>Khu vực đã sẵn sàng</h2><p>Nội dung tác nghiệp sẽ được bổ sung ở bước tiếp theo.</p><Link href="/" className="text-link"><Icon name="arrow-left" />Về không gian làm việc</Link></Card>;
  return <div className="page-stack">
    <nav className="breadcrumbs" aria-label="Đường dẫn"><Link href="/">Trang chủ</Link><Icon name="chevron-right" /><span>{route.title}</span></nav>
    <header className="page-heading"><div><p className="eyebrow">{route.area ? 'KHU VỰC ĐƯỢC PHÂN CÔNG' : 'CÔNG CỤ QUẢN LÝ'}</p><h1>{route.title}</h1><p>Không gian làm việc theo quyền truy cập hiện hành.</p></div><Badge tone={historyOnly ? 'history' : 'neutral'}>{historyOnly ? 'Lịch sử' : 'Đã cấp quyền'}</Badge></header>
    {route.area && <div className="role-badges" aria-label="Vai trò trong khu vực">{route.area.roleAccess.map(role => <Badge key={role.roleCode} tone={role.mode === 'HISTORY_ONLY' ? 'history' : 'neutral'}>{`${roleNames[role.roleCode] ?? role.roleCode}${role.mode === 'HISTORY_ONLY' ? ' · Lịch sử' : ' · Đang mở'}`}</Badge>)}</div>}
    {historyOnly && <Banner title="Chế độ lịch sử · Chỉ đọc" tone="history">Bạn có thể tra cứu các đợt đã hoàn tất trong phạm vi được phân công.</Banner>}
    {route.area ? <Tabs label="Vòng đời đợt" value={lifecycle} onChange={value => { const next = new URL(url, window.location.origin); next.searchParams.set('roundLifecycle', value); navigate(next.pathname + next.search); }}
      items={[...(!historyOnly ? [{ id: 'ACTIVE', label: 'Đang mở', content: placeholder }] : []), { id: 'HISTORY', label: 'Lịch sử', content: placeholder }]} /> : placeholder}
  </div>;
}
