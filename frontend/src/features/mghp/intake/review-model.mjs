export function currentCheck(paper,kind){return paper.checks.filter(c=>c.kind===kind).at(-1);}
// Explicit PDF approval resolves earlier paper-level objections, preserving their lineage.
// Each write keeps the existing CAS guard; a failed check stops without retrying.
export async function acceptPdfReview(client,applicationId,paper,expectedTag){
 if(!expectedTag)throw new Error('Chưa đọc được phiên bản hồ sơ. Hãy đọc lại hồ sơ.');
 const kinds=['form','validity','subject'].filter(kind=>['fail','needs_verification'].includes(currentCheck(paper,kind)?.result));
 kinds.push('content');
 let tag=expectedTag;
 for(let index=0;index<kinds.length;index++){
  const kind=kinds[index];
  await client.request('/api/ctsv/mghp/giay-to-da-nop/'+paper.id+'/kiem-tra',{
   method:'POST',headers:{'Content-Type':'application/json','If-Match':tag},
   body:JSON.stringify({kind,result:'pass',note:null,replacesCheckId:currentCheck(paper,kind)?.id??null}),
  });
  if(index<kinds.length-1){
   const root=await client.request('/api/ctsv/mghp/ho-so/'+applicationId);
   tag=root.headers.get('ETag');
   if(!tag)throw new Error('Chưa đọc được phiên bản hồ sơ sau khi lưu. Hãy đọc lại hồ sơ.');
   const response=await client.request('/api/ctsv/mghp/ho-so/'+applicationId+'/ngu-canh-xet-duyet');
   const context=await response.json();
   const freshPaper=context.documents.find(document=>document.id===paper.id);
   const changed=!freshPaper||kinds.slice(index+1).some(nextKind=>(currentCheck(freshPaper,nextKind)?.id??null)!==(currentCheck(paper,nextKind)?.id??null));
   if(changed)throw Object.assign(new Error('Kết quả kiểm giấy đã thay đổi. Hãy đọc lại hồ sơ trước khi đồng ý PDF.'),{status:412});
  }
 }
}
export function pdfAccepted(paper){return currentCheck(paper,'content')?.result==='pass';}
export function approvalBlockers(papers,supplements){
 return {pendingPdfIds:papers.filter(p=>!pdfAccepted(p)).map(p=>p.id),otherCheckIds:papers.filter(p=>[...new Set(p.checks.map(c=>c.kind))].filter(kind=>!['content','hard_copy'].includes(kind)).some(kind=>['fail','needs_verification'].includes(currentCheck(p,kind)?.result))).map(p=>p.id),supplementIds:supplements.filter(s=>['open','expired'].includes(s.status)||(s.status==='responded'&&s.general===false)).map(s=>s.id)};
}
export function nextPendingPaper(papers,currentId){
 const start=papers.findIndex(p=>p.id===currentId);
 for(let offset=1;offset<papers.length;offset++){
  const paper=papers[(start+offset+papers.length)%papers.length];
  if(paper.id!==currentId&&!pdfAccepted(paper))return paper.id;
 }
 return null;
}
