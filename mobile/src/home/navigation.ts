import type {Destination} from './model';

export type Route = 'home' | 'profile' | Destination;
export function visibleRoute(route:Route, items:readonly {id:Destination}[], checkingSchedule=false):Route {
  if(route==='shcn'&&checkingSchedule)return route;
  return route==='profile' || items.some(item=>item.id===route) ? route : 'home';
}
export function backTarget(route:Route) {
  return route==='home' ? null : 'home' as const;
}
export type AuthAction = 'login' | 'restore' | 'logout';
export function authMessage(error:unknown, action:AuthAction) {
  const e = error as {code?:string;status?:number}|null;
  if(e?.code==='DEMO_ACCESS_REQUIRED') return 'Kiểm tra mật khẩu chung hoặc thử lại sau một phút.';
  if (action==='logout') return e?.code==='SESSION_STORAGE_ERROR'
    ? 'Không lưu được trạng thái đăng xuất. Phiên có thể mở lại. Hãy kiểm tra bộ nhớ và thử lại.'
    : 'Đã thoát trên thiết bị này. Chưa xác minh đăng xuất trên máy chủ.';
  if (e?.code==='SESSION_STORAGE_ERROR') return 'Không lưu được trạng thái phiên. Hãy kiểm tra bộ nhớ.';
  if (e?.status===0) return 'Không thể kết nối với hệ thống. Hãy kiểm tra mạng và thử lại.';
  if (e?.status===401) return action==='login' ? 'Tài khoản hoặc mật khẩu chưa đúng.' : 'Phiên đã hết hạn. Vui lòng đăng nhập lại.';
  return 'Chưa thể đăng nhập. Vui lòng thử lại sau.';
}
