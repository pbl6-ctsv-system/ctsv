/** Presentation of persisted milestones only; the viewed tab is never an input. */
export function workflowProgress({available,published,awardsSigned,minutesSigned,confirmed,frozen}){
 if(!available)return null;
 if(published)return {id:'cong-bo',label:'Đã công bố kết quả',completed:6};
 if(awardsSigned)return {id:'cong-bo',label:'Danh sách đã đủ chữ ký',completed:5};
 if(minutesSigned)return {id:'danh-sach-nhan',label:'Biên bản đã đủ chữ ký',completed:4};
 if(confirmed)return {id:'ky-bien-ban',label:'Kết quả Hội đồng đã xác nhận',completed:3};
 if(frozen)return {id:'ket-qua-hoi-dong',label:'Đã chốt danh sách trình Hội đồng',completed:2};
 return {id:'ho-so',label:'Đang tiếp nhận và xử lý hồ sơ',completed:0};
}
