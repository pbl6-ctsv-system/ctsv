export function pageWindow(page,total,size){
 if(!Number.isSafeInteger(page)||page<0||page>5000||!Number.isSafeInteger(total)||total<0||!Number.isSafeInteger(size)||size<1)throw new Error('Phân trang không hợp lệ.');
 const count=Math.max(1,Math.ceil(total/size)),reachable=Math.min(count,5001),start=Math.min(Math.max(page-1,0),Math.max(0,reachable-3));
 const pages=Array.from({length:Math.min(3,reachable)},(_,i)=>start+i+1);
 return{pages,hasBefore:pages[0]>1,hasAfter:pages.at(-1)<count,lastPage:count-1,limited:count>reachable};
}
