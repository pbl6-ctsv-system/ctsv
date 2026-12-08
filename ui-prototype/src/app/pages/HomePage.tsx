import type { Capabilities } from '../../shared/authz/types.ts';
import { MODULES, navigation } from '../navigation/access.ts';
import { Badge, Banner, Button, Card, Icon, StateView, Table } from '../../shared/ui/index.tsx';
import { Link } from '../../shared/navigation/browserRoute.tsx';
export function HomePage({ snapshot, name, onRetry }: { snapshot: Capabilities; name: string; onRetry: () => void }) {
  const rows = navigation(snapshot).filter(item => item.id !== 'home');
  return <div className="page-stack">
    <header className="page-heading"><div><p className="eyebrow">CỔNG CÔNG TÁC SINH VIÊN</p><h1>Không gian làm việc</h1><p>Xin chào, <strong>{name}</strong>. Chọn khu vực để bắt đầu công việc của bạn.</p></div><Badge tone="success">Đã kết nối</Badge></header>
    {snapshot.degradedModules?.map(code => <Banner key={code} title={`${MODULES[code].label} tạm thời gián đoạn`} tone="warning" action={<Button size="sm" icon="refresh-cw" onClick={onRetry}>Thử lại</Button>}>Các khu vực khác vẫn hoạt động bình thường.</Banner>)}
    <Card title="Truy cập nhanh" description="Các khu vực hiện được cấp quyền cho tài khoản của bạn." action={<span className="section-meta">{rows.length} khu vực</span>}>
      {rows.length ? <Table caption="Điều hướng theo khu vực được cấp quyền" rows={rows} rowKey={row => row.id} columns={[
        { key: 'area', label: 'Khu vực', render: row => <div className="area-name"><span className="area-icon"><Icon name={row.icon} /></span><strong>{row.label}</strong></div> },
        { key: 'scope', label: 'Nội dung được cấp', render: row => row.degraded ? <span className="muted">Đang chờ kết nối lại</span> : row.id.startsWith('management-') ? <span className="muted">{row.children?.length ?? 1} mục quản lý</span> : row.children ? <div className="area-links">{row.children.map(child => <Link key={child.id} href={child.href}>{child.label}{child.mode === 'HISTORY_ONLY' && <Badge tone="history">Lịch sử</Badge>}</Link>)}</div> : <span className="muted">Công cụ nền tảng</span> },
        { key: 'status', label: 'Trạng thái', render: row => row.degraded ? <Badge tone="warning">Gián đoạn</Badge> : <Badge tone="success">Có quyền truy cập</Badge> },
        { key: 'open', label: 'Điều hướng', render: row => <Link className="text-link" href={row.href}>{row.degraded ? 'Xem trạng thái' : 'Mở khu vực'}<Icon name="arrow-right" /></Link> },
      ]} /> : <StateView state="empty" title="Chưa có khu vực được cấp" detail="Quyền truy cập sẽ được cập nhật tại đây khi bạn được phân công." />}
    </Card>
    <div className="home-note"><Icon name="info" /><p>Quyền truy cập được cập nhật theo phân công hiện hành. Bạn có thể mở nhiều khu vực cùng lúc bằng các tab trình duyệt.</p></div>
    <details className="snapshot-panel"><summary><Icon name="hash" />Đối soát snapshot kỹ thuật<span>Chỉ dùng khi kiểm thử</span></summary><pre>{JSON.stringify(snapshot, null, 2)}</pre></details>
  </div>;
}
