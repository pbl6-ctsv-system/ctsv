const spec=(slug,view,label,requiredPermissions)=>({id:'mghp-'+slug,slug,view,label,description:label,requiredPermissions});
export const mghpManagementMenus=Object.freeze([
 spec('chinh-sach','policies','Chính sách MGHP',['mghp.config.read']),
 spec('dot-xet','rounds','Đợt xét MGHP',['mghp.round.read','mghp.record.read','mghp.decision.read','mghp.signing.read']),
 {...spec('tiep-nhan-ho-so','staff-applications','Tiếp nhận & bổ sung hồ sơ',['mghp.record.read']),hideFromNavigation:true},
 {...spec('danh-gia','evaluations','Đối chiếu bản cứng',['mghp.record.read']),hideFromNavigation:true},
 {...spec('quyen-huong','benefits','Rà soát quyền hưởng',['mghp.benefit.read']),hideFromNavigation:true},
 spec('minh-chung','evidence','Quản lý minh chứng & bổ sung',['mghp.record.read']),
 {...spec('hoi-dong-quyet-dinh','decisions','Hội đồng & quyết định',['mghp.decision.read']),hideFromNavigation:true},
 {...spec('ky-so','signing','Tài liệu ký số MGHP',['mghp.signing.read']),hideFromNavigation:true},
 {...spec('cong-bo','publication','Công bố quyết định',['mghp.decision.read']),hideFromNavigation:true},
 spec('truy-linh','backpay','Truy lĩnh học phí',['mghp.backpay.read']),
 spec('thong-ke','statistics','Thống kê & theo dõi',['mghp.report.read','mghp.report.summary','mghp.report.export']),
 spec('thong-bao','inbox','Thông báo MGHP',['mghp.notification.read']),
]);
export const mghpPersonalMenus=Object.freeze([
 spec('ho-so','applications','Hồ sơ của tôi',['mghp.self.read']),
 spec('dot-xet','public-rounds','Đợt tiếp nhận',['mghp.self.read']),
 spec('quyen-huong','own-benefits','Quyền hưởng',['mghp.self.read']),
 spec('minh-chung','own-evidence','Bổ sung giấy tờ',['mghp.self.read']),
 spec('ket-qua','own-results','Kết quả MGHP',['mghp.self.read']),
 spec('thong-bao','inbox','Thông báo',['mghp.self.read']),
]);
export function mghpLegacyTarget(raw,snapshot){
 const at=raw.indexOf('?'),pathname=at<0?raw:raw.slice(0,at),query=at<0?'':raw.slice(at);
 const permissions=new Set(snapshot?.managementPermissions?.MGHP??[]);
 if(pathname==='/quan-tri/phan-quyen-mghp')return '/quan-tri/phan-quyen'+query;
 if(pathname==='/thong-bao')return (permissions.has('mghp.notification.read')?'/quan-ly':'/ca-nhan')+'/mghp/thong-bao'+query;
 if(pathname!=='/mghp'&&!pathname.startsWith('/mghp/'))return null;
 const part=pathname.slice('/mghp/'.length).split('/')[0];
 if(part==='ho-so')return '/ca-nhan/mghp/ho-so'+query;
 if(part==='ket-qua-cua-toi')return '/ca-nhan/mghp/ket-qua'+query;
 if(part==='bao-cao-ket-qua')return '/quan-ly/mghp/thong-ke'+query;
 const menu=mghpManagementMenus.find(m=>m.slug===part);
 if(menu){const management=menu.requiredPermissions.some(p=>permissions.has(p));const personal=mghpPersonalMenus.some(m=>m.slug===part);return (management||!personal?'/quan-ly':'/ca-nhan')+'/mghp/'+part+query;}
 return (permissions.size?'/quan-ly/mghp':'/ca-nhan/mghp')+query;
}
