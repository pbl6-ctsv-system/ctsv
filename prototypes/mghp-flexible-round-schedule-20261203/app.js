(() => {
  'use strict';
  const STORAGE_KEY = 'ctsv-prototype-flexible-schedule-20261203-v2';
  const INTAKE_ID = 'schedule-1';
  const INTAKE_LABEL = 'Tiếp nhận hồ sơ';
  const initialState = () => ({
    name: 'Miễn giảm học phí học kỳ II · Đợt 1', semester: '2026–2027 · Học kỳ II', code: 'MGHP-HK2-2026-01',
    intakeId: 'schedule-1', saved: null,
    entries: [
      {id:'schedule-1', label:'Tiếp nhận hồ sơ', kind:'range', start:'2027-02-01T08:00', end:'2027-02-12T17:00'},
      {id:'schedule-2', label:'Nhận giấy tờ bổ sung', kind:'range', start:'2027-02-15T08:00', end:'2027-02-19T17:00'},
      {id:'schedule-3', label:'Đối chiếu bản cứng', kind:'range', start:'2027-02-22T08:00', end:'2027-02-26T17:00'},
      {id:'schedule-4', label:'Họp Hội đồng', kind:'point', start:'2027-03-02T09:00', end:''},
      {id:'schedule-5', label:'Thông báo kết quả', kind:'range', start:'2027-03-05T08:00', end:'2027-03-05T17:00'}
    ]
  });
  let state = initialState();
  try { const cached = JSON.parse(localStorage.getItem(STORAGE_KEY)); if (cached && Array.isArray(cached.entries)) state = cached; } catch { /* Optional, isolated draft persistence. */ }
  state.intakeId = INTAKE_ID;
  const fixedIntake = state.entries.find(entry => entry.id === INTAKE_ID) || initialState().entries[0];
  fixedIntake.label = INTAKE_LABEL;
  fixedIntake.kind = 'range';
  state.entries = [fixedIntake, ...state.entries.filter(entry => entry.id !== INTAKE_ID)];
  let editingId = null, deletingId = null, undoEntry = null, toastTimer;
  const app = document.querySelector('#app');
  const editor = document.querySelector('#editor');
  const confirmation = document.querySelector('#confirmation');
  const $ = selector => document.querySelector(selector);
  const escapeHtml = value => String(value ?? '').replace(/[&<>"']/g, char => ({'&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;'}[char]));
  const date = value => new Intl.DateTimeFormat('vi-VN', {day:'2-digit',month:'2-digit',year:'numeric'}).format(new Date(value));
  const clock = value => new Intl.DateTimeFormat('vi-VN', {hour:'2-digit',minute:'2-digit',hour12:false}).format(new Date(value));
  const readable = value => `${clock(value)} · ${date(value)}`;
  function persist() { try { localStorage.setItem(STORAGE_KEY, JSON.stringify(state)); } catch { /* Still usable in memory. */ } }
  function toast(message, undo = false) {
    clearTimeout(toastTimer);
    $('#toast').innerHTML = `<span>${escapeHtml(message)}</span>${undo ? '<button data-action="undo">Hoàn tác</button>' : ''}<button data-action="dismiss-toast" aria-label="Đóng thông báo">×</button>`;
    $('#toast').hidden = false;
    toastTimer = setTimeout(() => { $('#toast').hidden = true; }, undo ? 15000 : 6000);
  }
  function intakeEntry() { return state.entries.find(entry => entry.id === state.intakeId && entry.kind === 'range'); }
  function timeHtml(entry) {
    const part = value => `<time datetime="${escapeHtml(value)}">${date(value)}<small>${clock(value)}</small></time>`;
    return `<div class="entry-time">${part(entry.start)}${entry.kind === 'range' ? `<span class="time-arrow" aria-hidden="true">→</span>${part(entry.end)}` : ''}</div>`;
  }
  function heading(title, extra = '') {
    return `<div class="page-heading"><div><h1>${title}</h1><div class="heading-meta"><span class="tag amber">Bản nháp</span><span>${escapeHtml(state.semester)}</span></div></div><div class="actions">${extra}</div></div>`;
  }
  function scheduleRow(entry) {
    const intake = entry.id === state.intakeId;
    return `<div class="schedule-row ${intake ? 'intake' : ''}" data-entry-id="${escapeHtml(entry.id)}">
      <div class="entry-title"><span class="entry-icon" aria-hidden="true">${entry.kind === 'point' ? '◷' : '▤'}</span><div><strong>${escapeHtml(entry.label)}</strong><div class="entry-meta">${intake ? '<span class="tag">Khung cố định</span>' : `<span>${entry.kind === 'range' ? 'Khoảng thời gian' : 'Một thời điểm'}</span>`}</div></div></div>
      ${timeHtml(entry)}
      <div class="row-actions">${intake ? '<button class="link-button" data-action="edit" data-id="schedule-1" aria-label="Sửa thời gian tiếp nhận hồ sơ">Sửa thời gian</button>' : `<button class="link-button" data-action="edit" data-id="${escapeHtml(entry.id)}" aria-label="Sửa ${escapeHtml(entry.label)}">Sửa</button><button class="link-button delete" data-action="delete" data-id="${escapeHtml(entry.id)}" aria-label="Xóa ${escapeHtml(entry.label)}">Xóa</button>`}</div>
    </div>`;
  }
  function createView() {
    const intake = intakeEntry();
    app.innerHTML = `${heading('Tạo đợt xét', '<a class="button quiet" href="#list">← Về danh sách</a><a class="button secondary" href="#preview">Xem trước</a><button class="button primary" data-action="save">Lưu nháp</button>')}
      <section class="card" aria-labelledby="general-title"><div class="card-head"><h2 id="general-title">Thông tin đợt</h2></div><div class="card-body"><div class="form-grid">
        <label class="field"><span>Tên đợt <span class="required">*</span></span><input data-field="name" id="round-name" value="${escapeHtml(state.name)}" maxlength="200"></label>
        <label class="field">Học kỳ<select data-field="semester" id="round-semester">${['2026–2027 · Học kỳ II','2027–2028 · Học kỳ I'].map(value => `<option ${value === state.semester ? 'selected' : ''}>${value}</option>`).join('')}</select></label>
        <label class="field">Mã đợt<input data-field="code" id="round-code" value="${escapeHtml(state.code)}" maxlength="60"></label>
      </div></div></section>
      <section class="card" aria-labelledby="schedule-title"><div class="card-head"><div><h2 id="schedule-title">Lịch của đợt <span class="count">${state.entries.length} khung</span></h2><p class="schedule-help">Khung tiếp nhận được giữ cố định. Các công việc khác do bạn tự thêm.</p></div><button class="button primary" data-action="add">＋ Thêm khung thời gian</button></div>
        <div class="schedule-header" aria-hidden="true"><span>Công việc</span><span>Thời gian</span><span style="text-align:right">Thao tác</span></div><div id="schedule-rows">${state.entries.map(scheduleRow).join('')}</div>
        ${state.entries.length === 1 ? '<div class="empty" style="padding:24px"><h3>Chưa có lịch công việc khác</h3><p>Dùng nút “Thêm khung thời gian” để bổ sung khi cần.</p></div>' : ''}
        <div class="schedule-bottom"><span class="subtext muted">Các khung tự thêm đều có thể đổi tên, sửa thời gian hoặc xóa.</span><button class="link-button" data-action="sort" ${state.entries.length < 3 ? 'disabled' : ''}>↑ Xếp theo thời gian</button></div>
      </section>
      ${intake ? `<div class="summary-strip"><span class="summary-label">Sinh viên được nộp hồ sơ:</span><strong>${readable(intake.start)} → ${readable(intake.end)}</strong></div>` : ''}
      <section class="card" style="margin-top:22px"><details class="policy-details"><summary>Diện xét áp dụng <span class="count">9 diện</span></summary><div class="policy-chips">${['M1','M2','M3','M4','M5','M6','M7','M8','M9'].map(code => `<span>${code}</span>`).join('')}</div><p class="subtext">Thông tin mẫu để minh họa form tạo đợt; không thay đổi cấu hình chính sách.</p></details></section>
      <div class="page-footer"><small>Thay đổi chỉ được lưu trong trình duyệt của prototype.</small><div class="actions"><a class="button secondary" href="#preview">Xem trước</a><button class="button primary" data-action="save">Lưu nháp</button></div></div>
      <div class="demo-reset"><button class="link-button" data-action="reset">Khôi phục ví dụ ban đầu</button></div>`;
  }
  function timelineHtml(entry) {
    return `<div class="timeline-item ${entry.id === state.intakeId ? 'intake' : ''}"><span class="timeline-dot" aria-hidden="true"></span><div><h3>${escapeHtml(entry.label)} ${entry.id === state.intakeId ? '<span class="tag">Nhận hồ sơ</span>' : ''}</h3><p>${readable(entry.start)}${entry.kind === 'range' ? ` → ${readable(entry.end)}` : ''}</p></div></div>`;
  }
  function previewView() {
    const intake = intakeEntry();
    app.innerHTML = `${heading('Xem trước lịch của đợt', '<a class="button secondary" href="#create">← Tiếp tục chỉnh sửa</a><button class="button primary" data-action="save">Lưu nháp</button>')}
      <div class="preview-grid"><section class="card"><div class="card-head"><div><h2>${escapeHtml(state.name || 'Đợt chưa đặt tên')}</h2><p class="schedule-help">${escapeHtml(state.code)} · ${state.entries.length} khung thời gian</p></div></div><div class="card-body"><div class="timeline">${state.entries.length ? [...state.entries].sort((a,b) => a.start.localeCompare(b.start)).map(timelineHtml).join('') : '<p>Chưa có lịch. Quay lại để thêm khung thời gian.</p>'}</div></div></section>
      <aside><section class="card"><div class="card-head"><h2>Thời gian nhận hồ sơ</h2></div><div class="card-body"><dl class="definition"><div><dt>Mở nhận từ</dt><dd>${readable(intake.start)}</dd></div><div><dt>Hạn nộp hồ sơ</dt><dd>${readable(intake.end)}</dd></div></dl></div></section><div class="notice info">Đây là bản xem trước. Lưu nháp chưa mở nhận hồ sơ hoặc gửi thông báo.</div></aside></div>`;
  }
  function listView() {
    const saved = state.saved;
    app.innerHTML = `<div class="page-heading"><div><h1>Đợt xét MGHP</h1><p class="subtext">Danh sách trong prototype</p></div><a class="button primary" href="#create">＋ Tạo đợt xét</a></div>
      ${saved ? `<div class="success-panel"><span class="success-icon">✓</span><div><strong>Đã lưu bản nháp</strong><p>Lịch đã lưu trên trình duyệt này. Chưa công khai đợt.</p></div></div><section class="card round-card"><div><span class="tag amber">Bản nháp</span><h2>${escapeHtml(saved.name)}</h2><p>${escapeHtml(saved.semester)} · ${escapeHtml(saved.code)}</p><p>${saved.entries.length} khung thời gian · Có lịch tiếp nhận hồ sơ cố định</p></div><div class="actions"><a class="button secondary" href="#preview">Xem lịch</a><a class="button primary" href="#create">Chỉnh sửa</a></div></section>` : '<section class="card empty"><div class="empty-icon" aria-hidden="true">▦</div><h2>Chưa lưu đợt nào trong prototype</h2><p>Form tạo đợt đã có lịch ví dụ để bạn thử chỉnh sửa.</p><a class="button primary" href="#create">Mở form tạo đợt</a></section>'}`;
  }
  function render() {
    const route = location.hash.slice(1) || 'create';
    document.querySelectorAll('[data-nav]').forEach(link => link.classList.toggle('active', link.dataset.nav === (route === 'preview' ? 'create' : route)));
    if (route === 'list') listView(); else if (route === 'preview') previewView(); else createView();
  }
  function updateEditorKind() {
    const fixed = editingId === INTAKE_ID;
    const kind = fixed ? 'range' : $('#entry-form').elements['entry-kind'].value;
    $('#end-field').hidden = kind === 'point';
    $('#entry-end').required = kind === 'range';
    $('#start-label').innerHTML = `${fixed ? 'Mở nhận từ' : kind === 'range' ? 'Bắt đầu' : 'Thời điểm'} <span class="required">*</span>`;
    $('#end-label').innerHTML = `${fixed ? 'Hạn nộp hồ sơ' : 'Kết thúc'} <span class="required">*</span>`;
  }
  function openEditor(id = null) {
    editingId = id;
    const entry = state.entries.find(item => item.id === id);
    $('#entry-form').reset();
    const fixed = id === INTAKE_ID;
    $('#editor-title').textContent = fixed ? 'Thời gian tiếp nhận hồ sơ' : entry ? 'Sửa khung thời gian' : 'Thêm khung thời gian';
    $('#entry-submit').textContent = entry ? 'Lưu thay đổi' : 'Thêm vào lịch';
    $('#entry-label-field').hidden = fixed;
    $('#entry-label').disabled = fixed;
    $('#entry-label').required = !fixed;
    $('#entry-type-field').hidden = fixed;
    $('#fixed-intake-note').hidden = !fixed;
    $('#entry-label').value = entry?.label || '';
    $('#entry-start').value = entry?.start || '';
    $('#entry-end').value = entry?.end || '';
    $('#entry-form').elements['entry-kind'].value = entry?.kind || 'range';
    $('#entry-error').hidden = true;
    updateEditorKind();
    editor.showModal();
    $(fixed ? '#entry-start' : '#entry-label').focus();
  }
  function saveEntry(event) {
    event.preventDefault();
    const fixed = editingId === INTAKE_ID;
    const label = fixed ? INTAKE_LABEL : $('#entry-label').value.trim();
    const kind = fixed ? 'range' : $('#entry-form').elements['entry-kind'].value;
    const start = $('#entry-start').value;
    const end = kind === 'range' ? $('#entry-end').value : '';
    let error = '';
    if (!label) error = 'Nhập tên công việc để chuyên viên nhận biết khung này.';
    else if (!start || (kind === 'range' && !end)) error = 'Chọn đầy đủ ngày và giờ cho khung thời gian.';
    else if (kind === 'range' && end < start) error = 'Thời gian kết thúc phải bằng hoặc sau thời gian bắt đầu.';
    if (error) { $('#entry-error').textContent = error; $('#entry-error').hidden = false; return; }
    const entry = {id:editingId || `schedule-${crypto.randomUUID ? crypto.randomUUID() : Date.now()}`,label,kind,start,end};
    if (editingId) state.entries = state.entries.map(item => item.id === editingId ? entry : item);
    else state.entries.push(entry);
    persist(); editor.close(); render();
    toast(editingId ? 'Đã cập nhật khung thời gian.' : 'Đã thêm khung thời gian.');
  }
  function askDelete(id) {
    if (id === INTAKE_ID) return;
    const entry = state.entries.find(item => item.id === id);
    if (!entry) return;
    deletingId = id;
    $('#confirmation-message').textContent = `Xóa “${entry.label}” khỏi lịch của đợt?`;
    confirmation.showModal();
  }
  function removeEntry() {
    if (deletingId === INTAKE_ID) return;
    const index = state.entries.findIndex(entry => entry.id === deletingId);
    if (index < 0) return;
    undoEntry = {entry:state.entries[index], index};
    state.entries.splice(index, 1);
    persist(); confirmation.close(); render(); toast('Đã xóa khung khỏi lịch.', true);
  }
  function saveDraft() {
    if (!state.name.trim()) { toast('Nhập tên đợt trước khi lưu nháp.'); location.hash = 'create'; $('#round-name')?.focus(); return; }
    state.saved = {name:state.name, code:state.code, semester:state.semester, entries:structuredClone(state.entries), intakeId:state.intakeId};
    persist(); location.hash = 'list'; render(); toast('Đã lưu bản nháp trong prototype.');
  }
  document.addEventListener('click', event => {
    const button = event.target.closest('[data-action]');
    if (!button) return;
    switch (button.dataset.action) {
      case 'add': openEditor(); break;
      case 'edit': openEditor(button.dataset.id); break;
      case 'delete': askDelete(button.dataset.id); break;
      case 'close-editor': editor.close(); break;
      case 'close-confirmation': confirmation.close(); break;
      case 'sort': state.entries.sort((a,b) => a.id === INTAKE_ID ? -1 : b.id === INTAKE_ID ? 1 : a.start.localeCompare(b.start)); persist(); render(); toast('Đã xếp các công việc theo thời gian. Khung tiếp nhận giữ ở đầu danh sách.'); break;
      case 'save': saveDraft(); break;
      case 'reset': state = initialState(); undoEntry = null; persist(); render(); toast('Đã khôi phục lịch ví dụ trong prototype.'); break;
      case 'dismiss-toast': $('#toast').hidden = true; break;
      case 'undo':
        if (undoEntry) {
          state.entries.splice(undoEntry.index, 0, undoEntry.entry);
          undoEntry = null; persist(); render(); toast('Đã khôi phục khung thời gian.');
        }
        break;
    }
  });
  document.addEventListener('input', event => {
    if (event.target.dataset.field) { state[event.target.dataset.field] = event.target.value; persist(); }
  });
  $('#entry-form').addEventListener('change', event => {
    if (event.target.name === 'entry-kind') updateEditorKind();
  });
  $('#entry-form').addEventListener('submit', saveEntry);
  $('#confirm-delete').addEventListener('click', removeEntry);
  window.addEventListener('hashchange', () => { render(); window.scrollTo(0,0); });
  render();
})();
