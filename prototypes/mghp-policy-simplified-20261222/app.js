'use strict';

const app = document.getElementById('app');
const modal = document.getElementById('modal');
const storageKey = 'ctsv.prototype.policy.simplified.20261222.v1';
const clone = value => JSON.parse(JSON.stringify(value));
const escapeHtml = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const documentTypes = [
  ['application', 'Đơn đề nghị miễn, giảm học phí', false],
  ['merit', 'Giấy xác nhận người có công hoặc thân nhân người có công', true],
  ['disability', 'Giấy xác nhận khuyết tật hoặc quyết định trợ cấp xã hội', true],
  ['orphan', 'Quyết định trợ cấp xã hội hoặc giấy xác nhận mồ côi', true],
  ['birth', 'Giấy khai sinh', true],
  ['household', 'Giấy xác nhận hộ nghèo hoặc hộ cận nghèo', true],
  ['residence', 'Giấy xác nhận thông tin về cư trú', false],
  ['area', 'Giấy xác nhận địa bàn thuộc diện hưởng chính sách', false],
  ['accident', 'Quyết định hưởng trợ cấp tai nạn lao động hoặc bệnh nghề nghiệp hằng tháng', true],
  ['employment', 'Đơn đề nghị giảm học phí có xác nhận cha/mẹ đang đương chức', false],
  ['retirement', 'Đơn đề nghị giảm học phí có xác nhận cha/mẹ đã nghỉ hưu', false],
];
function documentName(type,subject='student',certified=false) {
  let name=documentTypes.find(row=>row[0]===type)?.[1];
  if(!name)return 'Chưa chọn loại giấy';
  if(type==='residence')name+=' của '+(subject==='parent'?'cha/mẹ':'sinh viên');
  if(type==='accident')name+=' của cha/mẹ';
  if(certified)name='Bản sao chứng thực '+name[0].toLowerCase()+name.slice(1);
  return name;
}
const documentChoices=documentTypes.flatMap(([type,,certified])=>{
  const subjects=type==='residence'?['student','parent']:[['accident','employment','retirement'].includes(type)?'parent':'student'];
  return subjects.map(subject=>({value:type==='residence'?type+':'+subject:type,type,subject,name:documentName(type,subject,certified)}));
});
const policyInUse=policy=>policy.versions.some(version=>version.inUse===true);
const deletionReason='Có phiên bản đang được đợt xét sử dụng. Chưa thể xóa chính sách.';
const modeNames = {once:'Một lần, cập nhật khi thay đổi',semester:'Mỗi học kỳ',employment:'Theo đơn vị công tác của cha/mẹ'};
const steps = ['Thông tin chung','Điều kiện áp dụng','Giấy tờ minh chứng','Quy tắc áp dụng','Kiểm tra & lưu'];
const uid = () => crypto.randomUUID?.() ?? 'mock-' + Date.now() + '-' + Math.random().toString(36).slice(2);

function paper(type, subject = 'student', rules = {}) {
  return {id:uid(),type,certified:documentTypes.find(row => row[0] === type)?.[2] ?? false,hardCopy:true,subject,rules:{semester:false,year:false,expiry:false,change:false,...rules}};
}

function makeSampleData() {
  const names = [
    'Người có công với cách mạng hoặc thân nhân người có công',
    'Sinh viên khuyết tật',
    'Sinh viên mồ côi thuộc diện trợ cấp xã hội',
    'Sinh viên dân tộc thiểu số thuộc hộ nghèo, cận nghèo',
    'Sinh viên dân tộc thiểu số rất ít người tại vùng khó khăn',
    'Sinh viên dân tộc thiểu số tại vùng đặc biệt khó khăn',
    'Con người hưởng trợ cấp tai nạn lao động, bệnh nghề nghiệp',
    'Con cán bộ, viên chức đang công tác tại Đại học Đà Nẵng',
    'Con cán bộ, viên chức đã nghỉ hưu theo chế độ',
  ];
  const criteria = [
    ['Còn thuộc diện ưu đãi người có công hoặc thân nhân trong thời gian xét.','Giấy xác nhận đúng đối tượng; quan hệ với sinh viên khớp nhau.'],
    ['Có xác nhận khuyết tật hợp lệ, thuộc đúng sinh viên.','Tình trạng được xác nhận còn phù hợp trong thời gian xét.'],
    ['Thuộc độ tuổi 16–22 theo quy định áp dụng.','Đang học đại học văn bằng thứ nhất.','Còn thuộc diện trợ cấp xã hội phù hợp.'],
    ['Sinh viên là người dân tộc thiểu số.','Có giấy xác nhận hộ nghèo hoặc cận nghèo phù hợp kỳ xét.','Đã bổ sung giấy xác nhận đầu học kỳ đang xét.'],
    ['Thuộc nhóm dân tộc thiểu số rất ít người.','Đáp ứng điều kiện địa bàn theo chính sách đang áp dụng.'],
    ['Là người dân tộc thiểu số, không thuộc nhóm rất ít người.','Sinh viên và cha hoặc mẹ có thường trú đáp ứng quy định.','Căn cứ phân loại địa bàn còn áp dụng trong thời gian xét.'],
    ['Xác minh đúng quan hệ cha/mẹ với sinh viên.','Cha hoặc mẹ có quyết định hưởng trợ cấp hằng tháng phù hợp thời gian xét.'],
    ['Đúng quan hệ cha/mẹ – con.','Cha hoặc mẹ đáp ứng điều kiện công tác tại Đại học Đà Nẵng.','Đã thực hiện đúng chu kỳ nộp đơn theo đơn vị công tác.'],
    ['Đúng quan hệ cha/mẹ – con.','Có căn cứ nghỉ hưu theo chế độ phù hợp chính sách.'],
  ];
  const paperSets = [
    [paper('application'),paper('merit'),paper('birth')],
    [paper('application'),paper('disability')],
    [paper('application'),paper('orphan'),paper('birth')],
    [paper('application'),paper('household','student',{semester:true}),paper('birth')],
    [paper('application'),paper('residence'),paper('area'),paper('birth')],
    [paper('application'),paper('residence'),paper('residence','parent'),paper('area'),paper('birth')],
    [paper('application'),paper('accident','parent'),paper('birth')],
    [paper('employment','parent')],
    [paper('retirement','parent')],
  ];
  return names.map((name,index) => {
    const number=index+1, code='M'+number;
    const content={name,rate:number<=5?100:number===6?70:number===9?25:50,scope:'Học phí chương trình chính',from:'2026-09-01',until:'',basis:number>=8?'Chính sách hỗ trợ học phí dành cho con cán bộ, viên chức thuộc Đại học Đà Nẵng.':'Chính sách miễn, giảm học phí áp dụng cho sinh viên thuộc diện được nhà trường tiếp nhận.',documentNumber:'',article:'',updateMode:number===4?'semester':number===8?'employment':'once',firstDegree:number===3,criteria:criteria[index].map(text=>({id:uid(),name:text,required:true})),papers:paperSets[index],internal:{ruleVersion:'current-mock',priority:number,historyPreserved:true}};
    return {id:code,code,name,active:number!==9,versions:[{number:2,date:'18/12/2026',inUse:number===8,content:clone(content)},{number:1,date:'01/09/2026',inUse:false,content:{...clone(content),from:'2025-09-01',until:'2026-08-31'}}]};
  });
}

let policies;
try { policies=JSON.parse(localStorage.getItem(storageKey)) || makeSampleData(); } catch { policies=makeSampleData(); }
let draft=null, search='', statusFilter='all', toastTimer;
const getPolicy=id=>policies.find(row=>row.id===id);
const persist=()=>{try{localStorage.setItem(storageKey,JSON.stringify(policies));}catch{}};
const dirty=()=>draft?.editing && JSON.stringify(draft.content)!==draft.original;
function toast(message) {
  const element=document.getElementById('toast');
  clearTimeout(toastTimer);element.textContent=message;element.hidden=false;
  toastTimer=setTimeout(()=>element.hidden=true,4200);
}
function navigate(path, clearDraft=false) {
  if (!clearDraft && dirty() && !confirm('Bạn có thay đổi chưa lưu. Rời trang này?')) return;
  draft=null;location.hash=path;
}
function pageHeader(title,subtitle,actions='') {
  return `<header class="page-header"><div><h1>${escapeHtml(title)}</h1>${subtitle?`<p class="subline">${escapeHtml(subtitle)}</p>`:''}</div><div class="header-actions">${actions}</div></header>`;
}
function rootRows() {
  const term=search.trim().toLocaleLowerCase('vi');
  const rows=policies.filter(p=>(!term||(p.code+' '+p.name).toLocaleLowerCase('vi').includes(term))&&(statusFilter==='all'||p.active===(statusFilter==='active')));
  const html=rows.map(p=>{
    const inUse=policyInUse(p);
    return `<tr><td><span class="policy-code">${escapeHtml(p.code)}</span></td><td class="table-name">${escapeHtml(p.name)}</td><td><strong>${p.versions[0]?.content.rate??'—'}${p.versions.length?'%':''}</strong></td><td>${p.versions.length?'Bản '+p.versions[0].number:'Chưa có'}</td><td><span class="badge ${p.active?'green':'gray'}">${p.active?'Cho phép sử dụng':'Ngừng sử dụng'}</span><small class="usage-text">${inUse?'Đang dùng trong đợt xét':'Chưa được đợt xét sử dụng'}</small></td><td><div class="row-actions"><button class="table-action" data-action="versions" data-id="${p.id}">Xem phiên bản</button><button class="icon-button" data-action="edit-root" data-id="${p.id}" aria-label="Sửa chính sách ${escapeHtml(p.code)}" title="Sửa thông tin chính sách">✎</button><button class="table-action danger" data-action="delete-root" data-id="${p.id}" aria-label="Xóa chính sách ${escapeHtml(p.code)}" ${inUse?'disabled title="'+deletionReason+'"':''}>Xóa</button></div></td></tr>`;
  }).join('');
  return {count:rows.length,html:html||'<tr><td colspan="6" class="no-results">Không tìm thấy chính sách phù hợp. Thử đổi từ khóa hoặc bộ lọc.</td></tr>'};
}
function listPage() {
  const rows=rootRows();
  app.innerHTML=pageHeader('Chính sách MGHP',`${policies.length} chính sách`,`<button class="primary" data-action="create-root">＋ Thêm chính sách</button>`)+`<section class="panel"><div class="filters"><label class="search-field">Tìm chính sách<div class="search-control"><span>⌕</span><input id="policy-search" aria-label="Tìm chính sách" type="search" placeholder="Nhập mã hoặc tên chính sách" value="${escapeHtml(search)}"></div></label><label class="filter-status">Trạng thái<select id="status-filter" aria-label="Trạng thái"><option value="all">Tất cả trạng thái</option><option value="active" ${statusFilter==='active'?'selected':''}>Cho phép sử dụng</option><option value="inactive" ${statusFilter==='inactive'?'selected':''}>Ngừng sử dụng</option></select></label><span id="result-count" class="count">${rows.count} kết quả</span></div><table><thead><tr><th>Mã</th><th>Chính sách</th><th>Mức hưởng</th><th>Phiên bản mới nhất</th><th>Trạng thái</th><th>Thao tác</th></tr></thead><tbody id="policy-rows">${rows.html}</tbody></table><div class="table-foot"><span id="table-count">${rows.count} chính sách</span><span>Dữ liệu mẫu để xem giao diện</span></div></section>`;
}
function renderListRows(){const result=rootRows();document.getElementById('policy-rows').innerHTML=result.html;document.getElementById('result-count').textContent=result.count+' kết quả';document.getElementById('table-count').textContent=result.count+' chính sách';}
function versionsPage(id) {
  const policy=getPolicy(id);if(!policy)return notFound();
  const inUse=policyInUse(policy);
  const actions=`<button class="danger" data-action="delete-root" data-id="${id}" ${inUse?'disabled title="'+deletionReason+'"':''}>Xóa chính sách</button><button data-action="toggle-root" data-id="${id}">${policy.active?'Ngừng sử dụng':'Sử dụng lại'}</button><button class="primary" data-action="new-version" data-id="${id}">＋ Thêm phiên bản</button>`;
  const rows=policy.versions.map(v=>`<tr><td class="table-name">Bản ${v.number}<small>Cập nhật ${v.date}</small></td><td><strong>${v.content.rate}%</strong></td><td>${formatDate(v.content.from)}<small class="muted">${v.content.until?' → '+formatDate(v.content.until):' · Chưa đặt ngày kết thúc'}</small></td><td>${v.content.papers.length} yêu cầu</td><td><span class="badge ${v.inUse?'amber':'gray'}">${v.inUse?'Đang được sử dụng':'Chưa được sử dụng'}</span></td><td><div class="row-actions"><button class="table-action" data-action="view-version" data-id="${id}" data-version="${v.number}">Xem phiên bản</button><button class="table-action danger" data-action="delete-version" data-id="${id}" data-version="${v.number}" aria-label="Xóa bản ${v.number}" ${v.inUse?'disabled title="Phiên bản đang được đợt xét sử dụng."':''}>Xóa</button></div></td></tr>`).join('');
  app.innerHTML=`<a class="back" href="#/policies">← Danh sách chính sách</a>`+pageHeader(policy.name,`${policy.code} · ${policy.versions.length} phiên bản`,actions)+(inUse?'<div class="lock-note" role="note">'+deletionReason+'</div>':'')+`<section class="panel"><div class="panel-heading"><h2>Các phiên bản chính sách</h2><span class="badge ${policy.active?'green':'gray'}">${policy.active?'Cho phép sử dụng':'Ngừng sử dụng'}</span></div>${policy.versions.length?'<table><thead><tr><th>Phiên bản</th><th>Mức hưởng</th><th>Hiệu lực</th><th>Giấy cần nộp</th><th>Tình trạng</th><th>Thao tác</th></tr></thead><tbody>'+rows+'</tbody></table>':'<div class="empty"><strong>Chưa có phiên bản</strong>Thêm phiên bản để thiết lập điều kiện và giấy cần nộp.</div>'}</section>`;
}
function formatDate(value){return value?value.split('-').reverse().join('/'):'Chưa nhập';}
function initDraft(policy,number,isNew,editing,tab){
  const source=isNew?null:policy.versions.find(v=>v.number===number);
  if(!isNew&&!source)return false;
  const content=isNew?{name:policy.name,rate:'',scope:'Học phí chương trình chính',from:'',until:'',basis:'',documentNumber:'',article:'',updateMode:policy.versions[0]?.content.updateMode??'once',firstDegree:policy.id==='M3',criteria:[],papers:[],internal:clone(policy.versions[0]?.content.internal??{})}:clone(source.content);
  draft={key:`${policy.id}/${isNew?'new':number}`,policyId:policy.id,number,isNew,editing:editing&&!source?.inUse,blocked:source?.inUse??false,tab,content,original:JSON.stringify(content),errors:[],saving:false};return true;
}
function editorPage(id,number,isNew,editing,initialTab=0) {
  const policy=getPolicy(id);if(!policy)return notFound();
  const key=`${id}/${isNew?'new':number}`;
  if(!draft||draft.key!==key){if(!initDraft(policy,number,isNew,editing,initialTab))return notFound();}
  const d=draft,c=d.content, disabled=!d.editing||d.blocked;
  const versionLabel=isNew?'Thêm phiên bản':`${d.editing?'Chỉnh sửa':'Chi tiết'} bản ${number}`;
  app.innerHTML=`<a class="back" href="#/policy/${id}" data-discard="true">← Danh sách phiên bản</a>`+pageHeader(versionLabel,`${policy.code} · ${policy.name}`,!isNew&&!d.editing?`<button class="primary" data-action="start-edit" ${d.blocked?'disabled':''}>✎ Chỉnh sửa phiên bản</button>`:'')+(d.blocked?`<div class="lock-note" role="note"><span>▣</span><div>Phiên bản đang dùng trong một đợt chưa hoàn tất, hiện chỉ được xem. Bạn vẫn có thể tạo phiên bản mới từ danh sách.</div></div>`:'')+(d.errors.length?`<div id="form-error" class="error" role="alert" tabindex="-1">${d.errors.map(e=>escapeHtml(e.message)).join('<br>')}</div>`:'')+`<section class="panel ${disabled?'read-only':''}"><nav class="editor-tabs" aria-label="Nội dung phiên bản">${steps.map((step,index)=>`<button data-action="step" data-step="${index}" ${d.tab===index?'aria-current="step"':''}><span class="step">${index+1}</span>${step}</button>`).join('')}</nav><div class="editor-body"><fieldset ${disabled?'disabled':''}>${renderStep(policy,c,d.tab)}</fieldset></div><footer class="panel-footer"><span>${d.blocked?'Phiên bản chỉ đọc':d.editing?'Chỉ lưu trên bản xem thử này':'Thông tin phiên bản'}</span><div class="actions">${d.tab>0?'<button data-action="previous">← Phần trước</button>':''}${d.tab<4?'<button data-action="next">Tiếp theo →</button>':''}${d.editing?`<button class="primary" data-action="save-version" ${d.saving?'disabled':''}>${d.saving?'Đang lưu…':isNew?'Lưu phiên bản':'Lưu thay đổi'}</button>`:''}</div></footer></section>`;
}
function inputField(label,key,value,options={}) {
  return `<label class="${options.full?'full':''}">${label}<input data-field="${key}" type="${options.type??'text'}" value="${escapeHtml(value)}" ${options.type==='number'?'min="0" max="100" step="0.01"':''} ${options.maxlength?`maxlength="${options.maxlength}"`:''}></label>`;
}
function renderStep(policy,c,tab) {
  if(tab===0)return `<div class="section-title"><h2>Thông tin chung</h2><p class="required-caption"><span class="required">*</span> Thông tin bắt buộc</p></div><div class="form-grid">${inputField('Tên phiên bản <span class="required">*</span>','name',c.name,{full:true,maxlength:512})}${inputField('Mức miễn giảm (%) <span class="required">*</span>','rate',c.rate,{type:'number'})}<label>Phạm vi áp dụng<select data-field="scope" aria-label="Phạm vi áp dụng"><option>Học phí chương trình chính</option></select></label>${inputField('Hiệu lực từ ngày <span class="required">*</span>','from',c.from,{type:'date'})}${inputField('Hiệu lực đến ngày <span class="field-meta">Không bắt buộc</span>','until',c.until,{type:'date'})}<label class="full">Căn cứ và nội dung áp dụng <span class="required">*</span><textarea data-field="basis" rows="4">${escapeHtml(c.basis)}</textarea></label></div>`;
  if(tab===1)return `<div class="section-title"><h2>Điều kiện áp dụng <span class="count-pill">${c.criteria.length}</span></h2>${draft.editing?'<button data-action="add-condition">＋ Thêm điều kiện</button>':''}</div>${c.criteria.length?c.criteria.map((item,index)=>`<div class="condition"><span class="row-number">${index+1}</span><label>Nội dung điều kiện ${index+1}<input data-condition="${item.id}" value="${escapeHtml(item.name)}" placeholder="Nhập điều kiện chuyên viên cần kiểm tra"></label><label class="check"><input data-required="${item.id}" type="checkbox" ${item.required?'checked':''}> Bắt buộc</label>${draft.editing?`<button class="remove" data-action="remove-condition" data-row="${item.id}" aria-label="Bỏ điều kiện ${index+1}" title="Bỏ điều kiện">×</button>`:''}</div>`).join(''):'<div class="empty"><strong>Chưa có điều kiện áp dụng</strong>Thêm các điều kiện chuyên viên cần xác nhận khi xét hồ sơ.</div>'}`;
  if(tab===2)return `<div class="section-title"><div><h2>Giấy tờ cần nộp <span class="count-pill">${c.papers.length}</span></h2></div>${draft.editing?'<button data-action="add-paper">＋ Thêm giấy</button>':''}</div>${c.papers.length?c.papers.map((item,index)=>paperCard(item,index)).join(''):'<div class="empty"><strong>Chưa có giấy tờ cần nộp</strong>Bấm “Thêm giấy” rồi chọn loại giấy trong danh sách.</div>'}`;
  if(tab===3)return `<div class="section-title"><h2>Quy tắc áp dụng</h2></div><div class="rule-box"><label>Chu kỳ cập nhật minh chứng<select data-field="updateMode" aria-label="Chu kỳ cập nhật minh chứng">${Object.entries(modeNames).map(([value,name])=>`<option value="${value}" ${c.updateMode===value?'selected':''} ${c.updateMode!==value?'disabled':''}>${name}</option>`).join('')}</select></label>${policy.id==='M8'?'<p class="rule-current">Con CBVC DUT: nộp đầu khóa. Con CBVC trường thành viên khác: nộp đầu mỗi học kỳ.</p>':policy.id==='M4'?'<p class="rule-current">Tiếp tục rà soát giấy xác nhận hộ nghèo/cận nghèo theo học kỳ.</p>':''}<div class="form-grid">${inputField('Số văn bản áp dụng <span class="field-meta">Không bắt buộc</span>','documentNumber',c.documentNumber)}${inputField('Điều khoản <span class="field-meta">Không bắt buộc</span>','article',c.article)}</div></div><label class="check"><input type="checkbox" data-field="firstDegree" ${c.firstDegree?'checked':''}> Yêu cầu đại học văn bằng thứ nhất</label>`;
  return `<div class="section-title"><h2>Kiểm tra trước khi lưu</h2></div><dl class="summary-list"><div><dt>Chính sách</dt><dd>${escapeHtml(policy.code)} · ${escapeHtml(c.name)}</dd></div><div><dt>Mức hưởng</dt><dd>${c.rate!==''?escapeHtml(c.rate)+'%':'<span class="missing">Chưa nhập</span>'}</dd></div><div><dt>Hiệu lực</dt><dd>${formatDate(c.from)} → ${c.until?formatDate(c.until):'Chưa đặt ngày kết thúc'}</dd></div><div><dt>Điều kiện</dt><dd>${c.criteria.length?c.criteria.map((item,index)=>`${index+1}. ${escapeHtml(item.name||'Chưa nhập nội dung')} ${item.required?'':'(Không bắt buộc)'}`).join('<br>'):'<span class="missing">Chưa thêm điều kiện</span>'}</dd></div><div><dt>Giấy tờ cần nộp</dt><dd><ol class="summary-papers">${c.papers.map(item=>`<li>${escapeHtml(documentName(item.type,item.subject,item.certified))}</li>`).join('')}</ol>${c.papers.length?'':'<span class="missing">Chưa thêm giấy</span>'}</dd></div><div><dt>Chu kỳ cập nhật</dt><dd>${modeNames[c.updateMode]}</dd></div><div><dt>Căn cứ áp dụng</dt><dd>${escapeHtml(c.basis)||'<span class="missing">Chưa nhập</span>'}</dd></div></dl>`;
}
function subjectName(value){return {student:'Sinh viên',parent:'Cha hoặc mẹ',policy:'Theo chính sách'}[value];}
function paperCard(item,index) {
  const selectedValue=item.type==='residence'?item.type+':'+item.subject:item.type;
  const options=documentChoices.map(choice=>`<option value="${choice.value}" ${selectedValue===choice.value?'selected':''}>${escapeHtml(choice.name)}</option>`).join('');
  return `<section class="document-card" aria-label="Giấy tờ ${index+1}"><div class="document-top"><span class="row-number">${index+1}</span><label>Giấy cần nộp ${index+1}<select data-paper="${item.id}" aria-label="Giấy cần nộp ${index+1}"><option value="">Chọn loại giấy</option>${options}</select></label>${draft.editing?'<button class="remove" data-action="remove-paper" data-row="'+item.id+'" aria-label="Bỏ giấy '+(index+1)+'" title="Bỏ giấy">×</button>':''}</div></section>`;
}
function validate() {
  const c=draft.content,errors=[];
  for(const [key,name] of [['name','Tên phiên bản'],['from','Ngày bắt đầu hiệu lực'],['basis','Căn cứ và nội dung áp dụng']])if(!String(c[key]).trim())errors.push({tab:0,message:'Cần nhập '+name.toLowerCase()+'.'});
  if(c.rate===''||!Number.isFinite(Number(c.rate))||Number(c.rate)<0||Number(c.rate)>100)errors.push({tab:0,message:'Mức miễn giảm phải từ 0 đến 100%.'});
  if(c.from&&c.until&&c.from>c.until)errors.push({tab:0,message:'Ngày kết thúc hiệu lực phải bằng hoặc sau ngày bắt đầu.'});
  if(!c.criteria.length)errors.push({tab:1,message:'Cần có ít nhất một điều kiện áp dụng.'});
  if(c.criteria.some(row=>!row.name.trim()))errors.push({tab:1,message:'Cần nhập nội dung cho các điều kiện đã thêm.'});
  if(!c.papers.length)errors.push({tab:2,message:'Cần có ít nhất một giấy tờ cần nộp.'});
  if(c.papers.some(row=>!row.type))errors.push({tab:2,message:'Hãy chọn loại giấy cho từng dòng đã thêm.'});
  const keys=c.papers.filter(row=>row.type).map(row=>row.type+'/'+row.subject);
  if(new Set(keys).size!==keys.length)errors.push({tab:2,message:'Có giấy bị trùng cho cùng một chủ thể. Giữ lại một dòng phù hợp.'});
  return errors;
}
async function saveVersion(){
  if(!draft?.editing||draft.blocked||draft.saving)return;
  draft.errors=validate();
  if(draft.errors.length){draft.tab=draft.errors[0].tab;render();document.getElementById('form-error').focus();return;}
  draft.saving=true;render();await new Promise(resolve=>setTimeout(resolve,280));
  const policy=getPolicy(draft.policyId),content=clone(draft.content);content.rate=Number(content.rate);
  let number=draft.number;
  if(draft.isNew){number=Math.max(0,...policy.versions.map(v=>v.number))+1;policy.versions.unshift({number,date:'22/12/2026',inUse:false,content});}
  else {const record=policy.versions.find(v=>v.number===number);record.content=content;record.date='22/12/2026';}
  persist();const id=policy.id;draft=null;location.hash='#/policy/'+id;render();toast(`Đã lưu bản ${number} · Dữ liệu mẫu`);
}
function openRootModal(id){
  const policy=getPolicy(id),isNew=!policy;
  modal.innerHTML=`<form id="root-form" novalidate><div class="modal-head"><h2 id="modal-title">${isNew?'Thêm chính sách':'Sửa thông tin chính sách'}</h2><button type="button" class="remove" data-action="close-modal" aria-label="Đóng">×</button></div><div class="modal-body"><p id="modal-error" class="modal-error" role="alert" hidden></p><label>Mã chính sách<input name="code" maxlength="24" value="${escapeHtml(policy?.code??'')}" placeholder="Ví dụ: M2"></label><label>Tên chính sách<input name="name" maxlength="512" value="${escapeHtml(policy?.name??'')}" placeholder="Nhập tên chính sách"></label></div><div class="modal-foot"><button type="button" data-action="close-modal">Hủy</button><button type="submit" class="primary">${isNew?'Thêm chính sách':'Lưu thông tin'}</button></div></form>`;
  modal.dataset.policy=id??'';modal.showModal();
}
function confirmModal(title,message,label,action,id='',destructive=false){
  modal.innerHTML=`<div class="modal-head"><h2 id="modal-title">${escapeHtml(title)}</h2><button class="remove" data-action="close-modal" aria-label="Đóng">×</button></div><div class="modal-body"><p>${escapeHtml(message)}</p></div><div class="modal-foot"><button data-action="close-modal">Quay lại</button><button class="${destructive?'danger-fill':'primary'}" data-action="${action}" data-id="${escapeHtml(id)}">${escapeHtml(label)}</button></div>`;modal.showModal();
}
function requestRootDeletion(id) {
  const policy=getPolicy(id);
  if(!policy)return;
  if(policyInUse(policy)){toast(deletionReason);return;}
  confirmModal('Xóa chính sách '+policy.code+'?',
    `Sẽ xóa chính sách “${policy.name}” cùng toàn bộ ${policy.versions.length} phiên bản bên trong. Các chính sách khác được giữ nguyên.`,
    'Xóa chính sách','confirm-delete-root',id,true);
}
function requestVersionDeletion(id,number) {
  const policy=getPolicy(id),version=policy?.versions.find(item=>item.number===number);
  if(!version)return;
  if(version.inUse){toast('Phiên bản đang được đợt xét sử dụng, chưa thể xóa.');return;}
  confirmModal('Xóa bản '+number+'?',
    `Sẽ xóa riêng Bản ${number} của ${policy.code} · ${policy.name}. Chính sách và các phiên bản còn lại được giữ nguyên.`,
    'Xóa phiên bản','confirm-delete-version',id+'|'+number,true);
}
function notFound(){app.innerHTML=pageHeader('Không tìm thấy nội dung','')+'<a href="#/policies">Về danh sách chính sách</a>';}
function render(){
  const url=new URL((location.hash.slice(1)||'/policies'),'https://prototype.local');
  const parts=url.pathname.split('/').filter(Boolean);
  if(parts[0]==='policy')return versionsPage(parts[1]);
  if(['view','edit','new'].includes(parts[0]))return editorPage(parts[1],Number(parts[2]),parts[0]==='new',parts[0]!=='view',Math.min(4,Math.max(0,Number(url.searchParams.get('tab'))||0)));
  listPage();
}

document.addEventListener('input',event=>{
  const target=event.target;
  if(target.id==='policy-search'){search=target.value;renderListRows();return;}
  if(!draft||!draft.editing)return;
  if(target.dataset.field){draft.content[target.dataset.field]=target.type==='checkbox'?target.checked:target.value;}
  if(target.dataset.condition){draft.content.criteria.find(row=>row.id===target.dataset.condition).name=target.value;}
});
document.addEventListener('change',event=>{
  const target=event.target;
  if(target.id==='status-filter'){statusFilter=target.value;renderListRows();return;}
  if(!draft?.editing)return;
  if(target.dataset.field)draft.content[target.dataset.field]=target.type==='checkbox'?target.checked:target.value;
  if(target.dataset.required)draft.content.criteria.find(row=>row.id===target.dataset.required).required=target.checked;
  if(target.dataset.paper){
    const row=draft.content.papers.find(row=>row.id===target.dataset.paper);
    const choice=documentChoices.find(item=>item.value===target.value);
    if(choice){
      const rules={semester:draft.policyId==='M4'&&choice.type==='household'};
      Object.assign(row,paper(choice.type,choice.subject,rules),{id:row.id});
    }else row.type='';
    render();
  }
});
document.addEventListener('submit',event=>{
  if(event.target.id!=='root-form')return;
  event.preventDefault();const data=new FormData(event.target),code=String(data.get('code')).trim(),name=String(data.get('name')).trim(),id=modal.dataset.policy;
  const error=!code||!name?'Nhập đủ mã và tên chính sách.':policies.some(p=>p.id!==id&&p.code.toLowerCase()===code.toLowerCase())?'Mã chính sách đã tồn tại.':'';
  if(error){const element=document.getElementById('modal-error');element.textContent=error;element.hidden=false;return;}
  if(id){const policy=getPolicy(id);policy.code=code;policy.name=name;}
  else policies.push({id:uid(),code,name,active:true,versions:[]});
  persist();modal.close();render();toast('Đã lưu thông tin chính sách · Dữ liệu mẫu');
});
document.addEventListener('click',event=>{
  const discardLink=event.target.closest('a[href^="#/"]');
  if(discardLink&&dirty()&&!confirm('Bạn có thay đổi chưa lưu. Rời trang này?')){event.preventDefault();return;}
  if(discardLink)draft=null;
  const button=event.target.closest('[data-action]');if(!button||button.disabled)return;
  const {action,id,row}=button.dataset;
  if(action==='versions')navigate('#/policy/'+id);
  if(action==='view-version')navigate(`#/view/${id}/${button.dataset.version}`);
  if(action==='new-version')navigate('#/new/'+id);
  if(action==='create-root')openRootModal();
  if(action==='edit-root')openRootModal(id);
  if(action==='close-modal')modal.close();
  if(action==='start-edit'){draft.editing=true;draft.original=JSON.stringify(draft.content);render();}
  if(action==='step'){draft.tab=Number(button.dataset.step);render();}
  if(action==='next'){draft.tab=Math.min(4,draft.tab+1);render();}
  if(action==='previous'){draft.tab=Math.max(0,draft.tab-1);render();}
  if(action==='add-condition'){draft.content.criteria.push({id:uid(),name:'',required:true});render();const fields=app.querySelectorAll('[data-condition]');fields[fields.length-1]?.focus();}
  if(action==='remove-condition'){draft.content.criteria=draft.content.criteria.filter(item=>item.id!==row);render();}
  if(action==='add-paper'){draft.content.papers.push(paper(''));render();const fields=app.querySelectorAll('[data-paper]');fields[fields.length-1]?.focus();}
  if(action==='remove-paper'){draft.content.papers=draft.content.papers.filter(item=>item.id!==row);render();}
  if(action==='save-version')void saveVersion();
  if(action==='toggle-root'){
    const policy=getPolicy(id);
    if(policy.active&&policy.versions.some(v=>v.inUse)){toast('Chưa thể ngừng sử dụng: có phiên bản đang dùng trong đợt chưa hoàn tất.');return;}
    confirmModal(policy.active?'Ngừng sử dụng chính sách?':'Sử dụng lại chính sách?',`${policy.code} · ${policy.name}`,policy.active?'Ngừng sử dụng':'Sử dụng lại','confirm-toggle',id);
  }
  if(action==='confirm-toggle'){const policy=getPolicy(id);policy.active=!policy.active;persist();modal.close();render();toast('Đã cập nhật trạng thái · Dữ liệu mẫu');}
  if(action==='delete-root')requestRootDeletion(id);
  if(action==='delete-version')requestVersionDeletion(id,Number(button.dataset.version));
  if(action==='confirm-delete-root'){
    const policy=getPolicy(id);
    if(!policy){modal.close();return;}
    if(policyInUse(policy)){modal.close();toast(deletionReason);return;}
    const code=policy.code,versions=policy.versions.length;
    policies=policies.filter(item=>item.id!==id);
    persist();modal.close();navigate('#/policies',true);render();
    toast(`Đã xóa ${code} cùng ${versions} phiên bản · Dữ liệu mẫu`);
  }
  if(action==='confirm-delete-version'){
    const [policyId,rawNumber]=id.split('|'),number=Number(rawNumber);
    const policy=getPolicy(policyId),version=policy?.versions.find(item=>item.number===number);
    if(!version){modal.close();return;}
    if(version.inUse){modal.close();toast('Phiên bản đang được sử dụng, chưa thể xóa.');return;}
    policy.versions=policy.versions.filter(item=>item.number!==number);
    persist();modal.close();navigate('#/policy/'+policyId,true);render();
    toast(`Đã xóa Bản ${number}; giữ lại chính sách ${policy.code} · Dữ liệu mẫu`);
  }
  if(action==='reset')confirmModal('Khôi phục dữ liệu mẫu?','Các thay đổi trong prototype này sẽ được xóa. Ứng dụng CTSV thật không bị tác động.','Khôi phục','confirm-reset');
  if(action==='confirm-reset'){policies=makeSampleData();draft=null;search='';statusFilter='all';persist();modal.close();location.hash='#/policies';render();toast('Đã khôi phục dữ liệu mẫu.');}
});
window.addEventListener('hashchange',()=>{render();window.scrollTo(0,0);});
window.addEventListener('beforeunload',event=>{if(dirty()){event.preventDefault();event.returnValue='';}});
if(!location.hash)location.hash='#/policies';else render();
