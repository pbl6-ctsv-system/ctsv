import {policyContent} from '../model.mjs';
export const BASE='/api/ctsv/mghp/chinh-sach';
export const editable=value=>value?.canEdit===true;
export const deletable=value=>value?.canDelete===true;
export const rootContent=value=>({code:String(value.code??'').trim(),name:String(value.name??'').trim()});
function shift(raw,places){
 const value=String(raw??'').trim();if(!/^\d+(?:\.\d+)?$/.test(value))return value;
 const [whole,fraction='']=value.split('.');let digits=whole+fraction,point=whole.length+places;
 if(point<=0){digits='0'.repeat(1-point)+digits;point=1;}
 if(point>=digits.length)digits+='0'.repeat(point-digits.length);
 const left=(digits.slice(0,point)||'0').replace(/^0+(?=\d)/,'');const right=digits.slice(point).replace(/0+$/,'');
 return left+(right?'.'+right:'');
}
export const percentInput=value=>value==null?'':shift(value,2);
export const versionContent=form=>policyContent({...form,rate:shift(form.ratePercent,-2)});
export const versionPath=(root,version)=>BASE+'/'+encodeURIComponent(String(root))+'/phien-ban/'+encodeURIComponent(String(version));
export const availabilityLabel=value=>value?.active===false?'Ngừng sử dụng':value?.selectable===false?'Chưa đủ cấu hình áp dụng':'Đang sử dụng';
export const blankRoot=()=>({code:'',name:''});
