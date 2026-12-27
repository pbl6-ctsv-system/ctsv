export function accountDisplayName(username,authName,fullName){
 for(const candidate of [fullName,authName]){
  if(typeof candidate==='string'&&candidate.trim()&&candidate.trim()!==username?.trim())return candidate.trim();
 }
 return 'Tài khoản';
}
