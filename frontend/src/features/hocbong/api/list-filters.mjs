const signingStates=new Set(['unprepared','waiting','queued','upload_intent','uploaded','sign_intent','receipt','unknown','completed','stopped']);
export function listFilterParams(filters={}){
 const params=new URLSearchParams(),{academicYear='',state='',q='',entryType=''}=filters;
 if(academicYear){const match=/^(\d{4})-(\d{4})$/.exec(academicYear);if(!match||Number(match[1])<1||Number(match[2])!==Number(match[1])+1)throw Error('Năm học không hợp lệ.');params.set('academicYear',academicYear);}
 if(state){if(!signingStates.has(state))throw Error('Trạng thái ký không hợp lệ.');params.set('state',state);}
 if(typeof q!=='string'||q.length>200)throw Error('Từ khóa tối đa 200 ký tự.');if(q.trim())params.set('q',q.trim());
 if(entryType){if(!['grant','adjustment'].includes(entryType))throw Error('Loại ghi sổ không hợp lệ.');params.set('entryType',entryType);}
 return params;
}
