export const semester1={id:'21',code:'2510',name:'2025/2026 - Học kỳ 1',academicYear:'2025-2026',order:1};
export const semester2={id:'22',code:'2520',name:'2025/2026 - Học kỳ 2',academicYear:'2025-2026',order:2};
export const groupA={id:'31',name:'Nhóm Công nghệ Thông tin',cohortId:'41',cohortCode:'K23',facultyId:'51',facultyName:'K. Công nghệ Thông tin',programmes:[{id:'61',code:'P1',name:'Công nghệ phần mềm'},{id:'62',code:'P2',name:'Kỹ thuật máy tính'}]};
export const groupB={...groupA,id:'32',name:'Nhóm Điện tử',programmes:[{id:'63',code:'P3',name:'Điện tử'}]};
export const round1={id:'11',semester:semester1,number:1,name:'2025/2026 - Học kỳ 1 - Đợt 1',assessed:true,confirmed:true,published:true,groups:[groupA]};
export const round2={...round1,id:'12',semester:semester2,name:'2025/2026 - Học kỳ 2 - Đợt 1',published:false};
export const round3={...round2,id:'13',number:2,name:'2025/2026 - Học kỳ 2 - Đợt 2',confirmed:false,groups:[groupB]};
export const catalogue={academicYears:['2025-2026'],academicYear:'2025-2026',rounds:[round1,round2,round3]};
export const filters={academicYear:'2025-2026',semesterId:null,roundId:null,cohortId:null,facultyId:null,groupId:null,programmeId:null};
const zero=()=>({studentCount:0,assessmentCount:0,eligibleCount:0,failedCount:0,notAssessedCount:0,recipientCount:0,awardCount:0,notGrantedCount:0,levelA:0,levelB:0,levelC:0,finalAmount:'0'});
const facts=[{round:round1,opening:100n,paid:1000n,generated:80n,people:[['101','61','DAT','A','CAP',30n],['102','62','DAT','B','KHONG_CAP',0n],['103','61','KHONG_DAT',null,null,0n],['104','62','KHONG_XET',null,null,0n]]},
 {round:round2,opening:150n,paid:2000n,generated:160n,people:[['101','61','DAT','B','CAP',50n],['105','62','KHONG_XET',null,null,0n]]}];
function count(people){const c=zero(),students=new Set(),recipients=new Set();let amount=0n;for(const p of people){students.add(p[0]);c.assessmentCount++;c[p[2]==='DAT'?'eligibleCount':p[2]==='KHONG_DAT'?'failedCount':'notAssessedCount']++;if(p[4]==='CAP'){c.awardCount++;recipients.add(p[0]);c['level'+p[3]]++;amount+=p[5];}if(p[4]==='KHONG_CAP')c.notGrantedCount++;}return{...c,studentCount:students.size,recipientCount:recipients.size,finalAmount:String(amount)};}
function fund(f){const granted=f.people.reduce((n,p)=>n+(p[4]==='CAP'?p[5]:0n),0n),budget=f.opening+f.generated;return {openingBalance:String(f.opening),tuitionPaid:String(f.paid),generatedFund:String(f.generated),budget:String(budget),grantedAmount:String(granted),remaining:String(budget-granted)};}
export function statsReport(q=filters){
 const match=g=>(!q.cohortId||q.cohortId===g.cohortId)&&(!q.facultyId||q.facultyId===g.facultyId)&&(!q.groupId||q.groupId===g.id)&&(!q.programmeId||g.programmes.some(p=>p.id===q.programmeId));
 const selected=catalogue.rounds.filter(r=>r.semester.academicYear===q.academicYear&&(!q.semesterId||r.semester.id===q.semesterId)&&(!q.roundId||r.id===q.roundId)&&r.groups.some(match));
 const official=facts.filter(f=>selected.some(r=>r.id===f.round.id)),peopleOf=f=>f.people.filter(p=>!q.programmeId||p[1]===q.programmeId);
 const groups=official.map(f=>({semester:f.round.semester,roundId:f.round.id,group:groupA,counts:count(peopleOf(f)),funds:fund(f)}));
 const semesters=groups.map(g=>({semester:g.semester,counts:g.counts,funds:g.funds}));
 return {filters:{...q},progress:{roundCount:selected.length,assessedRoundCount:selected.filter(r=>r.assessed).length,confirmedRoundCount:selected.filter(r=>r.confirmed).length,publishedRoundCount:selected.filter(r=>r.published).length,groupCount:new Set(selected.flatMap(r=>r.groups.filter(match).map(g=>g.id))).size,programmeCount:new Set(selected.flatMap(r=>r.groups.filter(match).flatMap(g=>g.programmes.filter(p=>!q.programmeId||p.id===q.programmeId).map(p=>p.id)))).size},totals:count(official.flatMap(peopleOf)),funds:semesters.length===1&&new Set(selected.map(r=>r.semester.id)).size===1?semesters[0].funds:null,fundScope:'WHOLE_GROUP',semesters,rounds:selected.map(round=>{const g=groups.find(g=>g.roundId===round.id);return{round,counts:g?.counts??null,funds:g?.funds??null};}),groups};
}
